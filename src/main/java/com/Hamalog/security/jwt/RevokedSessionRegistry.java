package com.Hamalog.security.jwt;

import com.Hamalog.repository.security.LoginHistoryRepository;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * 종료된 로그인 세션(sid) 목록 — access token 을 즉시 막는 데 쓴다.
 *
 * <p>설계: "살아 있는 세션 목록"을 캐시하지 않고 "종료된 세션"만 TTL 을 붙여 기록한다 (deny list).
 * <ul>
 *   <li>TTL = access token 수명 + 서명 검증 허용 오차(60초). 그 뒤에는 그 sid 로 발급된 access token 이 모두 만료됐고,
 *       refresh token 은 DB 에서 이미 폐기돼 새 access token 을 만들 수 없으므로 목록에서 지워도 안전하다.</li>
 *   <li>요청마다 하는 일은 Redis EXISTS 1번 (기존 토큰 블랙리스트 검사와 같은 비용), DB 조회 없음.
 *       목록 크기는 "최근 30분 안에 종료된 세션 수" 로 작다.</li>
 *   <li>같은 인스턴스에서 종료한 세션은 메모리에도 남겨 Redis 를 거치지 않고 바로 막는다.</li>
 *   <li>Redis 읽기 오류 시에는 DB(login_history.is_active)로 판단한다 (종료된 세션을 통과시키지 않는 쪽으로 실패).</li>
 *   <li><b>Redis 쓰기만 실패할 때</b>(운영 Redis 는 {@code maxmemory-policy noeviction} 이라 메모리가 차면 쓰기가 OOM 오류,
 *       읽기는 된다): 종료 기록이 Redis 에 없으므로 "Redis 에 없음 = 살아 있음" 을 믿을 수 없다. 쓰기가 실패한 뒤
 *       TTL(access token 수명) 동안은 Redis 에 없는 sid 도 DB 로 한 번 더 본다. 기동할 때도 쓰기를 한 번 시험해
 *       실패하면 같은 모드로 시작한다 (재시작으로 메모리 기록을 잃어도 막히는 쪽으로).</li>
 * </ul>
 * 세션 종료가 롤백되면 막지 않도록 기록은 트랜잭션 커밋 후에 한다.
 */
@Slf4j
@Component
public class RevokedSessionRegistry {

    private static final String KEY_PREFIX = "session_revoked:";
    /** JwtTokenProvider 의 clockSkewSeconds 와 같게 둔다 */
    private static final long CLOCK_SKEW_SECONDS = 60;
    private static final long REDIS_WARN_INTERVAL_MS = 60_000;

    private final RedisTemplate<String, Object> redisTemplate;
    private final LoginHistoryRepository loginHistoryRepository;
    private final long ttlSeconds;
    private final Map<String, Long> localRevokedUntil = new ConcurrentHashMap<>();
    private final AtomicLong lastRedisWarnAt = new AtomicLong();
    /** 이 시각(ms)까지는 Redis 에 없는 sid 도 DB 로 확인한다 (Redis 쓰기 실패 뒤 TTL 동안) */
    private final AtomicLong verifyWithDbUntil = new AtomicLong();

    public RevokedSessionRegistry(
            @Autowired(required = false) RedisTemplate<String, Object> redisTemplate,
            LoginHistoryRepository loginHistoryRepository,
            @Value("${jwt.expiry:3600000}") long accessTokenValidityMs) {
        this.redisTemplate = redisTemplate;
        this.loginHistoryRepository = loginHistoryRepository;
        this.ttlSeconds = accessTokenValidityMs / 1000 + CLOCK_SKEW_SECONDS;
    }

    /**
     * 세션을 종료 목록에 올린다. 트랜잭션 안이면 커밋 후에, 밖이면 바로.
     */
    public void revokeAfterCommit(Collection<String> sessionIds) {
        List<String> targets = sessionIds.stream().filter(sid -> sid != null && !sid.isBlank()).toList();
        if (targets.isEmpty()) {
            return;
        }
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    revokeNow(targets);
                }
            });
        } else {
            revokeNow(targets);
        }
    }

    void revokeNow(Collection<String> sessionIds) {
        long until = System.currentTimeMillis() + TimeUnit.SECONDS.toMillis(ttlSeconds);
        for (String sid : sessionIds) {
            localRevokedUntil.put(sid, until);
            if (redisTemplate != null) {
                try {
                    redisTemplate.opsForValue().set(KEY_PREFIX + sid, "1", ttlSeconds, TimeUnit.SECONDS);
                } catch (Exception e) {
                    // 이 인스턴스는 메모리로 막고, Redis 에 없는 sid 는 당분간 DB 로도 본다 (noeviction OOM 등)
                    onWriteFailure(e);
                }
            }
        }
    }

    /**
     * 종료된 세션인지. JwtAuthenticationFilter 가 요청마다 부른다.
     */
    public boolean isRevoked(String sessionId) {
        if (sessionId == null || sessionId.isBlank()) {
            return false;
        }
        Long until = localRevokedUntil.get(sessionId);
        if (until != null) {
            if (until > System.currentTimeMillis()) {
                return true;
            }
            localRevokedUntil.remove(sessionId);
        }
        if (redisTemplate == null) {
            return false;
        }
        try {
            if (Boolean.TRUE.equals(redisTemplate.hasKey(KEY_PREFIX + sessionId))) {
                return true;
            }
        } catch (Exception e) {
            warnRedisFailure("read", e);
            return !loginHistoryRepository.existsBySessionIdAndIsActiveTrue(sessionId);
        }
        if (System.currentTimeMillis() < verifyWithDbUntil.get()) {
            // 최근 Redis 쓰기가 실패했다 → 종료 기록이 빠졌을 수 있으니 DB 로 확인
            return !loginHistoryRepository.existsBySessionIdAndIsActiveTrue(sessionId);
        }
        return false;
    }

    /**
     * 기동하면 Redis 쓰기를 한 번 시험한다. 실패하면(메모리가 찬 noeviction Redis 등) TTL 동안 DB 확인 모드로 시작한다 —
     * 재시작 전에 메모리로만 막던 종료 세션을 다시 통과시키지 않게.
     */
    @EventListener(ApplicationReadyEvent.class)
    public void probeRedisWrite() {
        if (redisTemplate == null) {
            return;
        }
        try {
            redisTemplate.opsForValue().set(KEY_PREFIX + "__write_probe__", "1", 5, TimeUnit.SECONDS);
        } catch (Exception e) {
            onWriteFailure(e);
        }
    }

    /** 지금 Redis 에 없는 sid 도 DB 로 확인하는 중인지 (Redis 쓰기 실패 뒤 TTL 동안) */
    public boolean isVerifyingWithDb() {
        return System.currentTimeMillis() < verifyWithDbUntil.get();
    }

    private void onWriteFailure(Exception e) {
        verifyWithDbUntil.set(System.currentTimeMillis() + TimeUnit.SECONDS.toMillis(ttlSeconds));
        warnRedisFailure("write", e);
    }

    /** 만료된 메모리 항목 정리 (10분마다) */
    @Scheduled(fixedRate = 10 * 60 * 1000)
    public void cleanupExpired() {
        long now = System.currentTimeMillis();
        localRevokedUntil.entrySet().removeIf(entry -> entry.getValue() <= now);
    }

    private void warnRedisFailure(String operation, Exception e) {
        long now = System.currentTimeMillis();
        long last = lastRedisWarnAt.get();
        if (now - last > REDIS_WARN_INTERVAL_MS && lastRedisWarnAt.compareAndSet(last, now)) {
            log.warn("[SESSION] Redis {} 실패 — 메모리/DB 로 세션 종료 여부를 판단합니다: {}", operation, e.getMessage());
        } else {
            log.debug("[SESSION] Redis {} 실패: {}", operation, e.getMessage());
        }
    }
}

package com.Hamalog.security.jwt;

import com.Hamalog.repository.security.LoginHistoryRepository;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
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
 *   <li>Redis 읽기 오류 시에는 DB(login_history.is_active)로 판단하고, 아래 DB 확인 모드로 바꾼다 — 다시 붙은 Redis 가 비어 있어도
 *       다음 표식 확인 전부터 막히게 (종료된 세션을 통과시키지 않는 쪽으로 실패).</li>
 *   <li><b>DB 확인 모드</b>: "Redis 에 없음 = 살아 있음" 을 믿을 수 없는 동안(아래 두 경우) TTL(access token 수명 + 60초) 동안은
 *       Redis 에 없는 sid 도 DB 로 한 번 더 본다. 그 뒤에는 잃은 기록의 access token 이 모두 만료됐다.
 *     <ul>
 *       <li><b>Redis 쓰기만 실패할 때</b>(운영 Redis 는 {@code maxmemory-policy noeviction} 이라 메모리가 차면 쓰기가 OOM 오류,
 *           읽기는 된다): 쓰기가 실패한 뒤. 기동할 때도 쓰기를 한 번 시험해 실패하면 이 모드로 시작한다
 *           (재시작으로 메모리 기록을 잃어도 막히는 쪽으로).</li>
 *       <li><b>Redis 가 데이터를 잃었을 때</b>(서버 재구성으로 빈 볼륨, 영속성 없이 재시작, FLUSHDB·키 삭제): TTL 없는 표식 키
 *           {@value #MARKER_KEY} 를 두고, 기동할 때(요청을 받기 전)와 {@value #MARKER_CHECK_INTERVAL_MS}ms 마다 확인한다.
 *           표식 값은 다시 만든 쪽이 정한 "만든 시각 + 무작위 값(UUID)" 이고, 인스턴스마다 마지막으로 본 값을 기억한다.
 *           <ul>
 *             <li>없어졌으면 종료 기록도 같이 사라진 것으로 보고 이 모드로 바꾸고(WARN 한 번) 새 값으로 다시 만든다.</li>
 *             <li><b>값이 바뀌었으면</b>(다른 인스턴스가 먼저 빈 것을 보고 다시 만들었다) 이 인스턴스도 이 모드로 바꾼다 — 예전에는
 *                 먼저 알아챈 인스턴스만 이 모드가 되고, 다른 인스턴스는 다시 생긴 표식을 보고 Redis 만 믿었다.</li>
 *             <li>처음 보는 표식(기동)이 TTL 안에 만든 것이면 만든 시각 + TTL 까지 이 모드 — 다른 인스턴스가 다시 만든 직후에 뜬 인스턴스.</li>
 *           </ul>
 *           이 버전의 첫 기동도 표식이 없어 한 번 이 모드로 시작한다 (무해). 표식을 읽지 못해도(Redis 재시작·연결 끊김) 이 모드로 둔다 —
 *           다시 붙은 Redis 가 비어 있을 수 있으므로. 표식은 요청 경로에서 보지 않으므로 평소 요청 비용은 그대로다.
 *           떠 있는 Redis 를 비우면(FLUSHDB·키 삭제) 다음 확인까지(최대 {@value #MARKER_CHECK_INTERVAL_MS}ms)는 다른 인스턴스·재시작
 *           전에 끝낸 세션이 통할 수 있다.</li>
 *     </ul>
 *   </li>
 *   <li>토큰 차단 목록({@code jwt_blacklist:*}, {@link TokenBlacklistService})도 Redis 와 같이 사라지지만, 로그아웃·탈퇴는 항상
 *       DB 의 세션도 끝내고(sid 없는 토큰은 받지 않는다) DB 확인 모드가 그 세션을 막는다.</li>
 * </ul>
 * 세션 종료가 롤백되면 막지 않도록 기록은 트랜잭션 커밋 후에 한다.
 */
@Slf4j
@Component
public class RevokedSessionRegistry implements SmartInitializingSingleton {

    private static final String KEY_PREFIX = "session_revoked:";
    /**
     * Redis 가 데이터를 잃었는지 알아보는 표식 (TTL 없음, 값은 "만든 시각(ISO-8601) UUID"). 종료 기록과 같은 접두사라
     * {@code session_revoked:*} 를 지우면 표식도 같이 지워져 알아챈다.
     */
    static final String MARKER_KEY = KEY_PREFIX + "__marker__";
    static final long MARKER_CHECK_INTERVAL_MS = 15_000;
    /** JwtTokenProvider 의 clockSkewSeconds 와 같게 둔다 */
    private static final long CLOCK_SKEW_SECONDS = 60;
    private static final long REDIS_WARN_INTERVAL_MS = 60_000;

    private final RedisTemplate<String, Object> redisTemplate;
    private final LoginHistoryRepository loginHistoryRepository;
    private final long ttlSeconds;
    private final Map<String, Long> localRevokedUntil = new ConcurrentHashMap<>();
    private final AtomicLong lastRedisWarnAt = new AtomicLong();
    /** 이 시각(ms)까지는 Redis 에 없는 sid 도 DB 로 확인한다 (Redis 쓰기 실패·데이터 유실 뒤 TTL 동안) */
    private final AtomicLong verifyWithDbUntil = new AtomicLong();
    /** 표식이 없어진 것을 이미 알렸는지 (다시 보이면 false) - 유실 한 번에 WARN 한 번 */
    private final AtomicBoolean markerMissing = new AtomicBoolean();
    /** 이 인스턴스가 마지막으로 본 표식 값 (아직 못 봤으면 null). 바뀌면 다른 인스턴스가 빈 Redis 에 다시 만든 것 */
    private final AtomicReference<String> lastSeenMarker = new AtomicReference<>();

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
                    redisTemplate.opsForValue().set(KEY_PREFIX + sid, "1", Duration.ofSeconds(ttlSeconds));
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
            // 끊긴 동안은 DB 로 보고, 다시 붙은 Redis 가 비어 있을 수 있으니 다음 표식 확인을 기다리지 않고 DB 확인 모드로
            verifyWithDbForTtl();
            warnRedisFailure("read", e);
            return !loginHistoryRepository.existsBySessionIdAndIsActiveTrue(sessionId);
        }
        if (System.currentTimeMillis() < verifyWithDbUntil.get()) {
            // 최근 Redis 쓰기가 실패했거나 Redis 가 데이터를 잃었다 → 종료 기록이 빠졌을 수 있으니 DB 로 확인
            return !loginHistoryRepository.existsBySessionIdAndIsActiveTrue(sessionId);
        }
        return false;
    }

    /**
     * 기동할 때(웹 서버가 요청을 받기 전) Redis 쓰기를 시험하고 표식을 확인한다.
     */
    @Override
    public void afterSingletonsInstantiated() {
        probeRedisWrite();
        checkRedisMarker();
    }

    /**
     * Redis 쓰기를 한 번 시험한다. 실패하면(메모리가 찬 noeviction Redis 등) TTL 동안 DB 확인 모드로 시작한다 —
     * 재시작 전에 메모리로만 막던 종료 세션을 다시 통과시키지 않게.
     */
    public void probeRedisWrite() {
        if (redisTemplate == null) {
            return;
        }
        try {
            redisTemplate.opsForValue().set(KEY_PREFIX + "__write_probe__", "1", Duration.ofSeconds(5));
        } catch (Exception e) {
            onWriteFailure(e);
        }
    }

    /**
     * Redis 가 데이터를 잃었는지 표식으로 확인한다 (기동 때와 {@value #MARKER_CHECK_INTERVAL_MS}ms 마다).
     * 표식이 없거나, 이 인스턴스가 마지막으로 본 값과 다르면(다른 인스턴스가 빈 Redis 에 다시 만듦) 종료 기록도 사라졌을 수 있으므로
     * TTL 동안 DB 확인 모드로 바꾼다. 없으면 새 값으로 다시 만든다. 처음 보는 표식이 TTL 안에 만든 것이면 만든 시각 + TTL 까지.
     * 읽지 못해도(Redis 재시작·연결 끊김) 같은 모드로 둔다 — 끊긴 동안은 {@link #isRevoked} 가 어차피 DB 로 보고,
     * 다시 붙은 Redis 가 비어 있으면 다음 확인 전에도 막히게.
     */
    @Scheduled(fixedDelay = MARKER_CHECK_INTERVAL_MS, initialDelay = MARKER_CHECK_INTERVAL_MS)
    public void checkRedisMarker() {
        if (redisTemplate == null) {
            return;
        }
        Object value;
        try {
            value = redisTemplate.opsForValue().get(MARKER_KEY);
        } catch (Exception e) {
            verifyWithDbForTtl();
            warnRedisFailure("marker read", e);
            return;
        }
        if (value == null) {
            onMarkerMissing();
            return;
        }
        markerMissing.set(false);
        String marker = value.toString();
        String previous = lastSeenMarker.getAndSet(marker);
        if (previous == null) {
            long createdAt = markerCreatedAtMillis(marker);
            long until = createdAt + TimeUnit.SECONDS.toMillis(ttlSeconds);
            if (createdAt > 0 && until > System.currentTimeMillis()) {
                // 다른 인스턴스가 빈 Redis 에 표식을 다시 만든 직후에 떴다 - 그 전의 종료 기록은 이 인스턴스도 모른다
                verifyWithDbUntil.accumulateAndGet(until, Math::max);
                log.warn("[SESSION] Redis 표식({})을 {} 에 다시 만든 지 {}초가 안 됐습니다 - 그 전에 Redis 가 비었으므로 그때부터 {}초 동안 "
                        + "Redis 에 없는 세션도 DB 로 확인합니다", MARKER_KEY, Instant.ofEpochMilli(createdAt), ttlSeconds, ttlSeconds);
            }
        } else if (!previous.equals(marker)) {
            verifyWithDbForTtl();
            log.warn("[SESSION] Redis 표식({})이 바뀌었습니다 - 다른 인스턴스가 Redis 가 빈 것을 보고 다시 만들었습니다. 종료된 세션 기록을 "
                    + "잃었을 수 있어 {}초 동안 Redis 에 없는 세션도 DB 로 확인합니다", MARKER_KEY, ttlSeconds);
        }
    }

    /** 표식이 없다 = Redis 가 비었다. DB 확인 모드로 바꾸고 새 값으로 다시 만든다 */
    private void onMarkerMissing() {
        verifyWithDbForTtl();
        if (markerMissing.compareAndSet(false, true)) {
            log.warn("[SESSION] Redis 에 표식({})이 없습니다 - Redis 데이터가 비었습니다 (서버 재구성·영속성 없는 재시작·FLUSHDB, "
                            + "또는 이 버전의 첫 기동). 종료된 세션 기록을 잃었을 수 있어 {}초 동안 Redis 에 없는 세션도 DB 로 확인합니다",
                    MARKER_KEY, ttlSeconds);
        }
        String marker = Instant.now() + " " + UUID.randomUUID();
        try {
            if (Boolean.TRUE.equals(redisTemplate.opsForValue().setIfAbsent(MARKER_KEY, marker))) {
                lastSeenMarker.set(marker);
            } else {
                // 다른 인스턴스가 먼저 다시 만들었다 - 그 값을 기억한다 (이미 DB 확인 모드라 다음 확인에서 '바뀜' 으로 또 알리지 않게)
                Object created = redisTemplate.opsForValue().get(MARKER_KEY);
                if (created != null) {
                    lastSeenMarker.set(created.toString());
                }
            }
        } catch (Exception e) {
            // 다시 못 만들면 다음 확인에서도 없음 → DB 확인 모드가 이어진다
            onWriteFailure(e);
        }
    }

    /** 표식 값의 만든 시각 (ms). 모르는 형식이면 0 */
    private static long markerCreatedAtMillis(String marker) {
        try {
            return Instant.parse(marker.split(" ", 2)[0]).toEpochMilli();
        } catch (DateTimeParseException e) {
            return 0;
        }
    }

    /** 지금 Redis 에 없는 sid 도 DB 로 확인하는 중인지 (Redis 쓰기 실패·데이터 유실 뒤 TTL 동안) */
    public boolean isVerifyingWithDb() {
        return System.currentTimeMillis() < verifyWithDbUntil.get();
    }

    private void onWriteFailure(Exception e) {
        verifyWithDbForTtl();
        warnRedisFailure("write", e);
    }

    private void verifyWithDbForTtl() {
        long until = System.currentTimeMillis() + TimeUnit.SECONDS.toMillis(ttlSeconds);
        verifyWithDbUntil.accumulateAndGet(until, Math::max);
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

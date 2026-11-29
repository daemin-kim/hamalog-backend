package com.Hamalog.service.auth;

import com.Hamalog.security.TokenDigests;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 탈퇴 취소용 1회용 복구 토큰 (restoreToken) 저장소
 *
 * <ul>
 *   <li>무작위 256비트 (base64url 43자). 원문은 응답에만 싣고, 저장은 SHA-256 해시 → 회원 ID 로만 한다.</li>
 *   <li>5분 뒤 만료, 한 번 쓰면 사라진다 (Redis GETDEL, 메모리 대체 저장소는 remove — 둘 다 원자적).</li>
 *   <li>Redis 에 먼저 쓰고, Redis 오류 시 이 인스턴스 메모리에 둔다 (단일 인스턴스 운영. 다른 인스턴스로 가면 만료처럼
 *       401 → 앱은 다시 로그인).</li>
 * </ul>
 * DB 에 두지 않는 이유: 로그인 트랜잭션이 403 으로 롤백돼도 토큰은 남아야 하는데, 별도 트랜잭션(REQUIRES_NEW)을 열면
 * 로그인 요청마다 커넥션을 둘 잡는다.
 */
@Slf4j
@Component
public class AccountRestoreTokenStore {

    public static final Duration TTL = Duration.ofMinutes(5);
    private static final String KEY_PREFIX = "account_restore:";
    private static final int TOKEN_BYTES = 32;
    private static final int MAX_TOKEN_LENGTH = 200;
    private static final long REDIS_WARN_INTERVAL_MS = 60_000;

    private final RedisTemplate<String, Object> redisTemplate;
    private final SecureRandom secureRandom = new SecureRandom();
    private final Map<String, LocalEntry> localTokens = new ConcurrentHashMap<>();
    private final AtomicLong lastRedisWarnAt = new AtomicLong();
    private final LongSupplier clock;

    private record LocalEntry(Long memberId, long expiresAtMillis) {}

    @Autowired
    public AccountRestoreTokenStore(@Autowired(required = false) RedisTemplate<String, Object> redisTemplate) {
        this(redisTemplate, System::currentTimeMillis);
    }

    AccountRestoreTokenStore(RedisTemplate<String, Object> redisTemplate, LongSupplier clock) {
        this.redisTemplate = redisTemplate;
        this.clock = clock;
    }

    /**
     * 회원에 묶인 새 복구 토큰을 발급한다.
     *
     * @return 토큰 원문 (응답에만 싣는다)
     */
    public String issue(Long memberId) {
        byte[] bytes = new byte[TOKEN_BYTES];
        secureRandom.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        String hash = sha256Hex(token);
        if (!storeInRedis(hash, memberId)) {
            localTokens.put(hash, new LocalEntry(memberId, clock.getAsLong() + TTL.toMillis()));
        }
        return token;
    }

    /**
     * 토큰을 쓰고 없앤다 (1회용).
     *
     * @return 토큰이 묶인 회원 ID. 없는·만료된·이미 쓴·위조된 토큰이면 empty
     */
    public Optional<Long> consume(String token) {
        if (token == null || token.isBlank() || token.length() > MAX_TOKEN_LENGTH) {
            return Optional.empty();
        }
        String hash = sha256Hex(token);
        LocalEntry local = localTokens.remove(hash);
        if (local != null) {
            // Redis 쓰기가 실제로는 됐는데 타임아웃으로 메모리에도 저장된 경우가 있어 Redis 쪽도 지운다 (1회용)
            deleteFromRedisQuietly(hash);
            return local.expiresAtMillis() > clock.getAsLong() ? Optional.of(local.memberId()) : Optional.empty();
        }
        if (redisTemplate == null) {
            return Optional.empty();
        }
        try {
            Object memberId = redisTemplate.opsForValue().getAndDelete(KEY_PREFIX + hash);
            return memberId == null ? Optional.empty() : Optional.of(Long.valueOf(memberId.toString()));
        } catch (Exception e) {
            warnRedisFailure("read", e);
            return Optional.empty();
        }
    }

    /** 만료된 메모리 항목 정리 (10분마다) */
    @Scheduled(fixedRate = 10 * 60 * 1000)
    public void cleanupExpired() {
        long now = clock.getAsLong();
        localTokens.entrySet().removeIf(entry -> entry.getValue().expiresAtMillis() <= now);
    }

    private void deleteFromRedisQuietly(String hash) {
        if (redisTemplate == null) {
            return;
        }
        try {
            redisTemplate.delete(KEY_PREFIX + hash);
        } catch (Exception e) {
            warnRedisFailure("delete", e);
        }
    }

    private boolean storeInRedis(String hash, Long memberId) {
        if (redisTemplate == null) {
            return false;
        }
        try {
            redisTemplate.opsForValue().set(KEY_PREFIX + hash, String.valueOf(memberId), TTL);
            return true;
        } catch (Exception e) {
            warnRedisFailure("write", e);
            return false;
        }
    }

    private void warnRedisFailure(String operation, Exception e) {
        long now = System.currentTimeMillis();
        long last = lastRedisWarnAt.get();
        if (now - last > REDIS_WARN_INTERVAL_MS && lastRedisWarnAt.compareAndSet(last, now)) {
            log.warn("[ACCOUNT_RESTORE] Redis {} 실패 — 이 인스턴스 메모리로 대신합니다: {}", operation, e.getMessage());
        }
    }

    static String sha256Hex(String value) {
        return TokenDigests.sha256Hex(value);
    }
}

package com.Hamalog.service.security;

import com.Hamalog.exception.ErrorCode;
import com.Hamalog.exception.StatusCustomException;
import com.Hamalog.security.LoginIds;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.data.redis.serializer.GenericToStringSerializer;
import org.springframework.data.redis.serializer.StringRedisSerializer;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * 계정(로그인 ID)별 로그인 실패 횟수와 임시 잠금 — IP 와 무관하게 한 계정에 대한 비밀번호 대입을 막는다.
 *
 * <ul>
 *   <li>{@code window} 안에 {@code max-failures} 번 틀리면 {@code lock} 동안 그 로그인 ID 로는 비밀번호를 확인하지 않고
 *       429 LOGIN_TEMPORARILY_LOCKED (details.retryAfterMinutes + Retry-After 헤더). 잠그는 그 실패부터 429.</li>
 *   <li><b>없는 이메일도 똑같이 센다</b> (키는 회원이 아니라 로그인 ID 정규형의 해시) → 응답으로 계정 존재를 알 수 없다.
 *       정규형({@link LoginIds#canonical})이라 대소문자·악센트만 바꿔 새 카운터를 얻지 못한다.</li>
 *   <li>비밀번호가 맞으면(탈퇴 유예 계정 포함) 실패 횟수를 지운다. 잠금은 시간이 지나야 풀린다.</li>
 *   <li>Redis 는 Lua 한 번으로 원자적으로 센다. Redis 오류 시 이 인스턴스 메모리로 센다 (fail-open 하지 않음).</li>
 * </ul>
 * 잠금은 누구나 남의 계정에 걸 수 있다 (비밀번호 대입 방어의 일반적인 비용). 그래서 잠금 시간은 짧게 둔다.
 */
@Slf4j
@Service
public class LoginAttemptService {

    private static final String FAIL_PREFIX = "login_fail:";
    private static final String LOCK_PREFIX = "login_lock:";
    private static final long REDIS_WARN_INTERVAL_MS = 60_000;

    /**
     * KEYS[1]=실패 카운터, KEYS[2]=잠금 / ARGV[1]=창(ms), ARGV[2]=최대 실패, ARGV[3]=잠금(ms)
     * 반환: 남은 잠금(ms), 잠기지 않았으면 0
     */
    private static final RedisScript<Long> RECORD_FAILURE = new DefaultRedisScript<>("""
            local locked = redis.call('PTTL', KEYS[2])
            if locked > 0 then return locked end
            local count = redis.call('INCR', KEYS[1])
            if count == 1 then redis.call('PEXPIRE', KEYS[1], ARGV[1]) end
            if count >= tonumber(ARGV[2]) then
              redis.call('SET', KEYS[2], '1', 'PX', ARGV[3])
              redis.call('DEL', KEYS[1])
              return tonumber(ARGV[3])
            end
            return 0
            """, Long.class);

    private final RedisTemplate<String, Object> redisTemplate;
    private final int maxFailures;
    private final Duration window;
    private final Duration lockDuration;
    private final LongSupplier clock;
    private final Map<String, LocalCounter> localCounters = new ConcurrentHashMap<>();
    private final Map<String, Long> localLocks = new ConcurrentHashMap<>();
    private final AtomicLong lastRedisWarnAt = new AtomicLong();

    private record LocalCounter(int count, long expiresAtMillis) {}

    @Autowired
    public LoginAttemptService(
            @Autowired(required = false) RedisTemplate<String, Object> redisTemplate,
            @Value("${hamalog.security.login-lockout.max-failures:10}") int maxFailures,
            @Value("${hamalog.security.login-lockout.window-minutes:15}") long windowMinutes,
            @Value("${hamalog.security.login-lockout.lock-minutes:15}") long lockMinutes) {
        this(redisTemplate, maxFailures, Duration.ofMinutes(windowMinutes), Duration.ofMinutes(lockMinutes),
                System::currentTimeMillis);
    }

    LoginAttemptService(RedisTemplate<String, Object> redisTemplate, int maxFailures, Duration window,
                        Duration lockDuration, LongSupplier clock) {
        this.redisTemplate = redisTemplate;
        this.maxFailures = Math.max(1, maxFailures);
        this.window = window;
        this.lockDuration = lockDuration;
        this.clock = clock;
    }

    /**
     * 잠긴 로그인 ID 면 비밀번호를 확인하지 않고 429.
     *
     * @throws StatusCustomException 429 LOGIN_TEMPORARILY_LOCKED
     */
    public void assertNotLocked(String loginId) {
        long remainingMs = remainingLockMillis(LoginIds.canonicalHash(loginId));
        if (remainingMs > 0) {
            throw locked(remainingMs);
        }
    }

    /**
     * 비밀번호가 틀림(또는 없는 이메일). 이번 실패로 잠기면 429 를 던진다.
     *
     * @throws StatusCustomException 429 LOGIN_TEMPORARILY_LOCKED (이번 실패로 한도에 닿았거나 이미 잠김)
     */
    public void recordFailure(String loginId) {
        String key = LoginIds.canonicalHash(loginId);
        long remainingMs = recordFailureInRedis(key);
        if (remainingMs < 0) {
            remainingMs = recordFailureLocally(key);
        }
        if (remainingMs > 0) {
            log.warn("[SECURITY] 로그인 실패 {}회 → 계정 임시 잠금 {}분", maxFailures, lockDuration.toMinutes());
            throw locked(remainingMs);
        }
    }

    /** 비밀번호가 맞았다 → 실패 횟수 초기화 */
    public void recordSuccess(String loginId) {
        String key = LoginIds.canonicalHash(loginId);
        localCounters.remove(key);
        if (redisTemplate != null) {
            try {
                redisTemplate.delete(FAIL_PREFIX + key);
            } catch (Exception e) {
                warnRedisFailure("delete", e);
            }
        }
    }

    /** 만료된 메모리 항목 정리 (10분마다) */
    @Scheduled(fixedRate = 10 * 60 * 1000)
    public void cleanupExpired() {
        long now = clock.getAsLong();
        localCounters.entrySet().removeIf(entry -> entry.getValue().expiresAtMillis() <= now);
        localLocks.entrySet().removeIf(entry -> entry.getValue() <= now);
    }

    private long remainingLockMillis(String key) {
        long now = clock.getAsLong();
        Long localUntil = localLocks.get(key);
        long local = localUntil == null ? 0 : Math.max(0, localUntil - now);
        if (redisTemplate == null) {
            return local;
        }
        try {
            Long ttl = redisTemplate.getExpire(LOCK_PREFIX + key, TimeUnit.MILLISECONDS);
            return Math.max(local, ttl == null ? 0 : ttl);
        } catch (Exception e) {
            warnRedisFailure("read", e);
            return local;
        }
    }

    /** @return 남은 잠금(ms), 0 = 잠기지 않음, -1 = Redis 를 쓸 수 없음 */
    private long recordFailureInRedis(String key) {
        if (redisTemplate == null) {
            return -1;
        }
        try {
            Long result = redisTemplate.execute(RECORD_FAILURE, new StringRedisSerializer(),
                    new GenericToStringSerializer<>(Long.class),
                    List.of(FAIL_PREFIX + key, LOCK_PREFIX + key),
                    String.valueOf(window.toMillis()), String.valueOf(maxFailures),
                    String.valueOf(lockDuration.toMillis()));
            return result == null ? -1 : result;
        } catch (Exception e) {
            warnRedisFailure("write", e);
            return -1;
        }
    }

    private long recordFailureLocally(String key) {
        long now = clock.getAsLong();
        Long lockedUntil = localLocks.get(key);
        if (lockedUntil != null && lockedUntil > now) {
            return lockedUntil - now;
        }
        LocalCounter counter = localCounters.compute(key, (k, current) ->
                current == null || current.expiresAtMillis() <= now
                        ? new LocalCounter(1, now + window.toMillis())
                        : new LocalCounter(current.count() + 1, current.expiresAtMillis()));
        if (counter.count() >= maxFailures) {
            localCounters.remove(key);
            localLocks.put(key, now + lockDuration.toMillis());
            return lockDuration.toMillis();
        }
        return 0;
    }

    private static StatusCustomException locked(long remainingMs) {
        long retryAfterSeconds = Math.max(1, (remainingMs + 999) / 1000);
        long retryAfterMinutes = Math.max(1, (retryAfterSeconds + 59) / 60);
        return new StatusCustomException(ErrorCode.LOGIN_TEMPORARILY_LOCKED, HttpStatus.TOO_MANY_REQUESTS,
                Map.of("retryAfterMinutes", retryAfterMinutes),
                Map.of("Retry-After", String.valueOf(retryAfterSeconds)));
    }

    private void warnRedisFailure(String operation, Exception e) {
        long now = System.currentTimeMillis();
        long last = lastRedisWarnAt.get();
        if (now - last > REDIS_WARN_INTERVAL_MS && lastRedisWarnAt.compareAndSet(last, now)) {
            log.warn("[LOGIN_LOCKOUT] Redis {} 실패 — 이 인스턴스 메모리로 셉니다: {}", operation, e.getMessage());
        }
    }
}

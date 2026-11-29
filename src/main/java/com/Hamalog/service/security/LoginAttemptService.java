package com.Hamalog.service.security;

import com.Hamalog.exception.ErrorCode;
import com.Hamalog.exception.StatusCustomException;
import com.Hamalog.security.LoginIds;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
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
 * 계정(로그인 ID)별 로그인 시도 횟수와 임시 잠금 — IP 와 무관하게 한 계정에 대한 비밀번호 대입을 막는다.
 *
 * <ul>
 *   <li><b>비밀번호를 확인하기 전에 시도 1회를 원자적으로 예약한다</b> ({@link #reserveAttempt}). 창({@code window}) 안의
 *       예약이 {@code max-failures} 를 넘으면 비밀번호를 확인하지 않고 429. 확인 후에 세면 동시에 처리 중인 요청이
 *       모두 비밀번호 확인을 받아 분산 대입에서 한도가 무의미해진다.</li>
 *   <li>{@code max-failures} 번째 시도가 틀리면 그 응답부터 429, {@code lock} 동안 잠긴다
 *       (details.retryAfterMinutes + Retry-After 헤더).</li>
 *   <li><b>없는 이메일도 똑같이 센다</b> (키는 회원이 아니라 로그인 ID 정규형의 해시) → 응답으로 계정 존재를 알 수 없다.
 *       정규형({@link LoginIds#canonical})이라 대소문자·악센트만 바꿔 새 카운터를 얻지 못한다.</li>
 *   <li>비밀번호가 맞으면(탈퇴 유예 계정 포함) 횟수를 지운다. 잠금은 시간이 지나야 풀린다.</li>
 *   <li>Redis 는 Lua 로 원자적으로 센다. Redis 오류 시 이 인스턴스 메모리로 센다 (fail-open 하지 않음).</li>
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
     * 시도 예약. KEYS[1]=시도 카운터, KEYS[2]=잠금 / ARGV[1]=창(ms), ARGV[2]=최대 시도, ARGV[3]=잠금(ms)
     * 반환: 이번 시도 번호(양수), 잠겼거나 한도를 넘었으면 -(남은 잠금 ms)
     */
    private static final RedisScript<Long> RESERVE = new DefaultRedisScript<>("""
            local locked = redis.call('PTTL', KEYS[2])
            if locked > 0 then return -locked end
            local count = redis.call('INCR', KEYS[1])
            if count == 1 then redis.call('PEXPIRE', KEYS[1], ARGV[1]) end
            if count > tonumber(ARGV[2]) then
              redis.call('SET', KEYS[2], '1', 'PX', ARGV[3])
              redis.call('DEL', KEYS[1])
              return -tonumber(ARGV[3])
            end
            return count
            """, Long.class);

    /** 잠금. KEYS[1]=시도 카운터, KEYS[2]=잠금 / ARGV[1]=잠금(ms) */
    private static final RedisScript<Long> LOCK = new DefaultRedisScript<>("""
            redis.call('SET', KEYS[2], '1', 'PX', ARGV[1])
            redis.call('DEL', KEYS[1])
            return tonumber(ARGV[1])
            """, Long.class);

    private final RedisTemplate<String, Object> redisTemplate;
    private final int maxFailures;
    private final Duration window;
    private final Duration lockDuration;
    private final LongSupplier clock;
    private final Map<String, LocalCounter> localCounters = new ConcurrentHashMap<>();
    private final Map<String, Long> localLocks = new ConcurrentHashMap<>();
    private final AtomicLong lastRedisWarnAt = new AtomicLong();

    private record LocalCounter(long count, long expiresAtMillis) {}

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
     * 비밀번호를 확인하기 전에 시도 1회를 예약한다.
     *
     * @return 이번 시도 번호 (창 안에서 1부터)
     * @throws StatusCustomException 429 LOGIN_TEMPORARILY_LOCKED (잠김, 또는 동시에 들어온 시도가 한도를 넘음)
     */
    public long reserveAttempt(String loginId) {
        String key = LoginIds.canonicalHash(loginId);
        Long result = runScript(RESERVE, key, String.valueOf(window.toMillis()), String.valueOf(maxFailures),
                String.valueOf(lockDuration.toMillis()));
        long attempt = result != null ? result : reserveLocally(key);
        if (attempt < 0) {
            throw locked(-attempt);
        }
        return attempt;
    }

    /**
     * 예약한 시도의 비밀번호가 틀림(또는 없는 이메일). 한도에 닿은 시도였으면 잠그고 429 를 던진다.
     *
     * @param attempt {@link #reserveAttempt} 가 돌려준 시도 번호
     * @throws StatusCustomException 429 LOGIN_TEMPORARILY_LOCKED (이번 실패로 한도에 닿음)
     */
    public void recordFailure(String loginId, long attempt) {
        if (attempt < maxFailures) {
            return;
        }
        String key = LoginIds.canonicalHash(loginId);
        if (runScript(LOCK, key, String.valueOf(lockDuration.toMillis())) == null) {
            localCounters.remove(key);
            localLocks.put(key, clock.getAsLong() + lockDuration.toMillis());
        }
        log.warn("[SECURITY] 로그인 실패 {}회 → 계정 임시 잠금 {}분", maxFailures, lockDuration.toMinutes());
        throw locked(lockDuration.toMillis());
    }

    /** 비밀번호가 맞았다 → 시도 횟수 초기화 */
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

    /** @return 스크립트 결과, Redis 를 쓸 수 없으면 null */
    private Long runScript(RedisScript<Long> script, String key, String... args) {
        if (redisTemplate == null) {
            return null;
        }
        try {
            return redisTemplate.execute(script, StringRedisSerializer.UTF_8, new GenericToStringSerializer<>(Long.class),
                    List.of(FAIL_PREFIX + key, LOCK_PREFIX + key), (Object[]) args);
        } catch (Exception e) {
            warnRedisFailure("script", e);
            return null;
        }
    }

    /** RESERVE 스크립트와 같은 규칙의 메모리 버전 */
    private long reserveLocally(String key) {
        long now = clock.getAsLong();
        Long lockedUntil = localLocks.get(key);
        if (lockedUntil != null && lockedUntil > now) {
            return -(lockedUntil - now);
        }
        LocalCounter counter = localCounters.compute(key, (k, current) ->
                current == null || current.expiresAtMillis() <= now
                        ? new LocalCounter(1, now + window.toMillis())
                        : new LocalCounter(current.count() + 1, current.expiresAtMillis()));
        if (counter.count() > maxFailures) {
            localCounters.remove(key);
            localLocks.put(key, now + lockDuration.toMillis());
            return -lockDuration.toMillis();
        }
        return counter.count();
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

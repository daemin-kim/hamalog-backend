package com.Hamalog.service.security;

import com.Hamalog.exception.DetailedCustomException;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.security.LoginIds;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.data.redis.serializer.GenericToStringSerializer;
import org.springframework.data.redis.serializer.StringRedisSerializer;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * 계정별 비밀번호 시도 횟수와 임시 잠금 — IP 와 무관하게 한 계정에 대한 비밀번호 대입을 막는다.
 *
 * <ul>
 *   <li>두 가지 한도({@link Policy}): 이메일 로그인({@code hamalog.security.login-lockout.*}, 기본 15분 10회 → 15분 잠금)과
 *       비밀번호 변경의 현재 비밀번호 확인({@code hamalog.security.password-change-lockout.*}, 기본 15분 5회 → 15분 잠금).</li>
 *   <li><b>비밀번호를 확인하기 전에 시도 1회를 원자적으로 예약한다</b> ({@link #reserveAttempt}). 창({@code window}) 안의
 *       예약이 {@code max-failures} 를 넘으면 비밀번호를 확인하지 않고 429. 확인 후에 세면 동시에 처리 중인 요청이
 *       모두 비밀번호 확인을 받아 분산 대입에서 한도가 무의미해진다.</li>
 *   <li>{@code max-failures} 번째 시도가 틀리면 그 응답부터 429, {@code lock} 동안 잠긴다
 *       (details.retryAfterMinutes + Retry-After 헤더).</li>
 *   <li><b>키는 DB 가 찾은 회원</b>({@link AttemptKey#loginForMember}, {@code login_fail:m:<memberId>}). MySQL
 *       {@code utf8mb4_unicode_ci} 가 같다고 보는 변형 ID(무시 문자·{@code ß}·다른 문자 체계의 숫자 등)도 같은 회원 행을
 *       찾으므로 같은 횟수를 쓴다. 예전에는 로그인 ID 정규형의 해시가 키라 그런 변형마다 새 횟수를 받았다 (2026-11 보안 점검).</li>
 *   <li><b>없는 이메일도 똑같이 센다</b> ({@link AttemptKey#loginForUnknownId}, 로그인 ID 정규형의 해시) → 응답으로 계정
 *       존재를 알 수 없다. 대소문자·악센트만 바꿔 새 횟수를 얻지 못한다.</li>
 *   <li>비밀번호가 맞으면(탈퇴 유예 계정 포함) 횟수를 지운다. 잠금은 시간이 지나야 풀린다.</li>
 *   <li>Redis 는 Lua 로 원자적으로 센다. Redis 오류 시 이 인스턴스 메모리로 센다 (fail-open 하지 않음).
 *       쓰기만 막힌 Redis(운영은 {@code noeviction} 이라 메모리가 차면 쓰기 스크립트가 OOM 오류)에서는 읽을 수 있는
 *       Redis 의 잠금(PTTL)과 실패 횟수(GET)를 이어받아, 이미 잠긴 계정이 메모리 카운터로 새 기회를 얻지 않게 한다.</li>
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
    private final Map<Policy, Limit> limits;
    private final LongSupplier clock;
    private final Map<String, LocalCounter> localCounters = new ConcurrentHashMap<>();
    private final Map<String, Long> localLocks = new ConcurrentHashMap<>();
    private final AtomicLong lastRedisWarnAt = new AtomicLong();

    private record LocalCounter(long count, long expiresAtMillis) {}

    /** 시도 한도의 종류 — 한도 값과 잠겼을 때의 에러 코드가 다르다 */
    public enum Policy {
        /** 이메일 로그인 → 429 LOGIN_TEMPORARILY_LOCKED */
        LOGIN(ErrorCode.LOGIN_TEMPORARILY_LOCKED),
        /** 비밀번호 변경의 현재 비밀번호 확인 → 429 PASSWORD_CHANGE_TEMPORARILY_LOCKED */
        PASSWORD_CHANGE(ErrorCode.PASSWORD_CHANGE_TEMPORARILY_LOCKED);

        private final ErrorCode lockedError;

        Policy(ErrorCode lockedError) {
            this.lockedError = lockedError;
        }
    }

    /** 한도 값 (창 안 최대 시도, 창, 잠금 시간) */
    public record Limit(int maxFailures, Duration window, Duration lock) {
        public Limit {
            maxFailures = Math.max(1, maxFailures);
        }
    }

    /**
     * 횟수를 세는 단위. Redis 키는 {@code login_fail:<value>} / {@code login_lock:<value>}.
     *
     * @param policy 어느 한도로 셀지
     * @param value  키 (회원 {@code m:<memberId>}, 없는 이메일 = 정규형 해시, 비밀번호 변경 {@code pwchange:<memberId>})
     */
    public record AttemptKey(Policy policy, String value) {

        /** 이메일 로그인 — DB 가 로그인 ID 로 찾은 회원 */
        public static AttemptKey loginForMember(long memberId) {
            return new AttemptKey(Policy.LOGIN, "m:" + memberId);
        }

        /** 이메일 로그인 — 가입되지 않은 로그인 ID (정규형 해시, 회원 키와 같은 응답·같은 한도) */
        public static AttemptKey loginForUnknownId(String loginId) {
            return new AttemptKey(Policy.LOGIN, LoginIds.canonicalHash(loginId));
        }

        /** 비밀번호 변경의 현재 비밀번호 확인 */
        public static AttemptKey passwordChange(long memberId) {
            return new AttemptKey(Policy.PASSWORD_CHANGE, "pwchange:" + memberId);
        }
    }

    @Autowired
    public LoginAttemptService(
            @Autowired(required = false) RedisTemplate<String, Object> redisTemplate,
            @Value("${hamalog.security.login-lockout.max-failures:10}") int maxFailures,
            @Value("${hamalog.security.login-lockout.window-minutes:15}") long windowMinutes,
            @Value("${hamalog.security.login-lockout.lock-minutes:15}") long lockMinutes,
            @Value("${hamalog.security.password-change-lockout.max-failures:5}") int passwordChangeMaxFailures,
            @Value("${hamalog.security.password-change-lockout.window-minutes:15}") long passwordChangeWindowMinutes,
            @Value("${hamalog.security.password-change-lockout.lock-minutes:15}") long passwordChangeLockMinutes) {
        this(redisTemplate, Map.of(
                Policy.LOGIN, new Limit(maxFailures, Duration.ofMinutes(windowMinutes), Duration.ofMinutes(lockMinutes)),
                Policy.PASSWORD_CHANGE, new Limit(passwordChangeMaxFailures,
                        Duration.ofMinutes(passwordChangeWindowMinutes), Duration.ofMinutes(passwordChangeLockMinutes))),
                System::currentTimeMillis);
    }

    LoginAttemptService(RedisTemplate<String, Object> redisTemplate, Map<Policy, Limit> limits, LongSupplier clock) {
        this.redisTemplate = redisTemplate;
        this.limits = Map.copyOf(limits);
        this.clock = clock;
    }

    /**
     * 비밀번호를 확인하기 전에 시도 1회를 예약한다.
     *
     * @return 이번 시도 번호 (창 안에서 1부터)
     * @throws DetailedCustomException 429 (잠김, 또는 동시에 들어온 시도가 한도를 넘음) — 코드는 {@link Policy} 마다
     */
    public long reserveAttempt(AttemptKey key) {
        Limit limit = limitOf(key);
        Long result = runScript(RESERVE, key.value(), String.valueOf(limit.window().toMillis()),
                String.valueOf(limit.maxFailures()), String.valueOf(limit.lock().toMillis()));
        long attempt = result != null ? result : reserveLocally(key.value(), limit);
        if (attempt < 0) {
            throw locked(key.policy(), -attempt);
        }
        return attempt;
    }

    /**
     * 예약한 시도의 비밀번호가 틀림(또는 없는 이메일). 한도에 닿은 시도였으면 잠그고 429 를 던진다.
     *
     * @param attempt {@link #reserveAttempt} 가 돌려준 시도 번호
     * @throws DetailedCustomException 429 (이번 실패로 한도에 닿음)
     */
    public void recordFailure(AttemptKey key, long attempt) {
        Limit limit = limitOf(key);
        if (attempt < limit.maxFailures()) {
            return;
        }
        if (runScript(LOCK, key.value(), String.valueOf(limit.lock().toMillis())) == null) {
            localCounters.remove(key.value());
            localLocks.put(key.value(), clock.getAsLong() + limit.lock().toMillis());
        }
        log.warn("[SECURITY] {} 실패 {}회 → 임시 잠금 {}분", key.policy(), limit.maxFailures(), limit.lock().toMinutes());
        throw locked(key.policy(), limit.lock().toMillis());
    }

    /** 비밀번호가 맞았다 → 시도 횟수 초기화 */
    public void recordSuccess(AttemptKey key) {
        localCounters.remove(key.value());
        if (redisTemplate != null) {
            try {
                redisTemplate.delete(FAIL_PREFIX + key.value());
            } catch (Exception e) {
                warnRedisFailure("delete", e);
            }
        }
    }

    private Limit limitOf(AttemptKey key) {
        Limit limit = limits.get(key.policy());
        if (limit == null) {
            throw new IllegalStateException("시도 한도가 설정되지 않음: " + key.policy());
        }
        return limit;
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

    /**
     * RESERVE 스크립트와 같은 규칙의 메모리 버전. Redis 를 읽을 수 있으면 그쪽 잠금·실패 횟수를 이어받는다
     * (쓰기만 막힌 noeviction OOM 상태에서 이미 잠긴 계정·쌓인 횟수를 잃지 않게).
     */
    private long reserveLocally(String key, Limit limit) {
        long now = clock.getAsLong();
        Long lockedUntil = localLocks.get(key);
        if (lockedUntil != null && lockedUntil > now) {
            return -(lockedUntil - now);
        }
        long redisLockMs = readRedisLockMillis(key);
        if (redisLockMs > 0) {
            return -redisLockMs;
        }
        LocalCounter counter = localCounters.compute(key, (k, current) ->
                current == null || current.expiresAtMillis() <= now
                        ? new LocalCounter(1 + readRedisFailureCount(key), now + limit.window().toMillis())
                        : new LocalCounter(current.count() + 1, current.expiresAtMillis()));
        if (counter.count() > limit.maxFailures()) {
            localCounters.remove(key);
            localLocks.put(key, now + limit.lock().toMillis());
            return -limit.lock().toMillis();
        }
        return counter.count();
    }

    /** Redis 잠금의 남은 시간(ms, 읽기 전용 PTTL). 없거나 읽을 수 없으면 0 */
    private long readRedisLockMillis(String key) {
        if (redisTemplate == null) {
            return 0;
        }
        try {
            byte[] rawKey = StringRedisSerializer.UTF_8.serialize(LOCK_PREFIX + key);
            Long ttl = redisTemplate.execute((RedisCallback<Long>) connection -> connection.keyCommands().pTtl(rawKey));
            return ttl != null && ttl > 0 ? ttl : 0;
        } catch (Exception e) {
            return 0;
        }
    }

    /** Redis 에 쌓인 실패 횟수(읽기 전용 GET). 없거나 읽을 수 없으면 0 */
    private long readRedisFailureCount(String key) {
        if (redisTemplate == null) {
            return 0;
        }
        try {
            byte[] rawKey = StringRedisSerializer.UTF_8.serialize(FAIL_PREFIX + key);
            byte[] value = redisTemplate.execute((RedisCallback<byte[]>) connection ->
                    connection.stringCommands().get(rawKey));
            return value == null ? 0 : Math.max(0, Long.parseLong(new String(value, StandardCharsets.UTF_8).trim()));
        } catch (Exception e) {
            return 0;
        }
    }

    private static DetailedCustomException locked(Policy policy, long remainingMs) {
        long retryAfterSeconds = Math.max(1, (remainingMs + 999) / 1000);
        long retryAfterMinutes = Math.max(1, (retryAfterSeconds + 59) / 60);
        return new DetailedCustomException(policy.lockedError,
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

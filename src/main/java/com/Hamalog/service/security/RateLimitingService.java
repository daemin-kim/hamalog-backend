package com.Hamalog.service.security;

import com.Hamalog.config.RateLimitProperties;
import com.Hamalog.security.LoginIds;
import com.Hamalog.security.filter.TrustedProxyService;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.data.redis.serializer.RedisSerializer;
import org.springframework.data.redis.serializer.StringRedisSerializer;
import org.springframework.stereotype.Service;

/**
 * Redis 슬라이딩 윈도(분·시간) 레이트 리밋.
 *
 * <p>키 (CGNAT·공유 IP 에서 여러 사용자가 한 한도를 나눠 쓰지 않게):
 * <ul>
 *   <li>인증 API: <b>IP + 로그인 ID</b> 버킷(분 5·시간 20)과, 로그인 ID 를 바꿔 가며 두드리는 것을 막는 <b>IP</b> 버킷
 *       (분 30·시간 300, {@code hamalog.rate-limit.auth-ip.*}). 로그인 ID 가 없는 요청(카카오·Apple 토큰 교환, 로그아웃,
 *       탈퇴 취소)은 IP 버킷만 쓴다. 로그인 ID 는 정규형 해시로 키를 만든다 — 형식({@link LoginIds#PATTERN})을 통과해
 *       DB 까지 가는 값(소문자 ASCII 이메일)에서는 정규형이 곧 DB 의 같음이다.</li>
 *   <li>인증이 필요한 API ({@link ApiCategory}): access token 의 <b>회원 ID</b> (서명이 맞는 토큰일 때만), 그 밖에는 IP.
 *       모든 경로가 회원 기본 버킷(분 120·시간 3000, {@code member.*})을 쓰고, 건강 기록 쓰기(분 60·시간 1000, {@code api.*})와
 *       무거운 조회(분 30·시간 300, {@code heavy.*})는 자기 버킷을 함께 쓴다. 예전에는 건강 기록 4개 경로만 셌다.</li>
 *   <li>IP 키의 IPv6 주소는 /64 로 묶는다 ({@link TrustedProxyService#rateLimitBucket}).</li>
 * </ul>
 * 한 요청이 쓰는 모든 버킷을 Lua 한 번으로 확인·기록한다 (원자적: 한도 확인과 기록 사이에 다른 요청이 끼지 못한다).
 * 한 버킷이라도 넘으면 어느 버킷에도 기록하지 않는다. 같은 밀리초의 요청도 따로 세도록 ZSET 멤버는 매번 고유하다
 * (예전에는 시각 문자열을 멤버로 써서 같은 ms 요청이 하나로 합쳐져 덜 셌다).
 * Redis 장애 시에는 정해진 시간 동안 제한 없이 통과시킨다 (fail-open, 로그인 잠금은 {@link LoginAttemptService} 가 따로 지킨다).
 */
@Slf4j
@Service
@ConditionalOnProperty(name = "spring.data.redis.host")
public class RateLimitingService {

    private static final long MIN_DEGRADED_LOG_INTERVAL_MS = Duration.ofSeconds(30).toMillis();
    private static final String KEY_PREFIX = "rate_limit:";

    /**
     * KEYS: 버킷마다 (분 ZSET, 시간 ZSET) / ARGV[1]=now(ms), ARGV[2]=고유 멤버, ARGV[1+2i]=분 한도, ARGV[2+2i]=시간 한도
     * 반환: {허용 1/0, 이번 분 남은 횟수(가장 적은 버킷), 다시 시도까지 ms}
     */
    private static final RedisScript<List> CONSUME = new DefaultRedisScript<>("""
            local now = tonumber(ARGV[1])
            local member = ARGV[2]
            local minuteMs = 60000
            local hourMs = 3600000
            local buckets = #KEYS / 2
            local remaining = -1
            local retryAfter = 0
            for i = 1, buckets do
              local minuteKey = KEYS[2 * i - 1]
              local hourKey = KEYS[2 * i]
              local minuteMax = tonumber(ARGV[1 + 2 * i])
              local hourMax = tonumber(ARGV[2 + 2 * i])
              redis.call('ZREMRANGEBYSCORE', minuteKey, '-inf', now - minuteMs)
              redis.call('ZREMRANGEBYSCORE', hourKey, '-inf', now - hourMs)
              local minuteCount = redis.call('ZCARD', minuteKey)
              local hourCount = redis.call('ZCARD', hourKey)
              if minuteCount >= minuteMax then
                local oldest = redis.call('ZRANGE', minuteKey, 0, 0, 'WITHSCORES')
                local wait = minuteMs - (now - tonumber(oldest[2]))
                if wait > retryAfter then retryAfter = wait end
              end
              if hourCount >= hourMax then
                local oldest = redis.call('ZRANGE', hourKey, 0, 0, 'WITHSCORES')
                local wait = hourMs - (now - tonumber(oldest[2]))
                if wait > retryAfter then retryAfter = wait end
              end
              local left = minuteMax - minuteCount - 1
              if remaining < 0 or left < remaining then remaining = left end
            end
            if retryAfter > 0 then
              return {0, 0, retryAfter}
            end
            for i = 1, buckets do
              redis.call('ZADD', KEYS[2 * i - 1], now, member)
              redis.call('PEXPIRE', KEYS[2 * i - 1], minuteMs + 1000)
              redis.call('ZADD', KEYS[2 * i], now, member)
              redis.call('PEXPIRE', KEYS[2 * i], hourMs + 1000)
            end
            return {1, remaining, 0}
            """, List.class);

    /** 스크립트 결과의 정수 원소는 그대로 Long 으로 오고, 문자열 원소만 이 직렬화기로 읽는다 */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static final RedisSerializer<List> LIST_RESULT = (RedisSerializer) StringRedisSerializer.UTF_8;

    private final RedisTemplate<String, Object> redisTemplate;
    private final RateLimitProperties properties;
    private final MeterRegistry meterRegistry;
    private final LongSupplier clock;

    private final AtomicLong degradedUntilEpochMs = new AtomicLong(0);
    private final AtomicLong lastDegradedLogEpochMs = new AtomicLong(0);

    /** 버킷 하나 = 키 + 분·시간 한도 */
    private record Bucket(String key, int perMinute, int perHour) {}

    /** 인증이 필요한 API 의 종류 — 회원 기본 버킷에 더해 쓰는 버킷이 다르다 */
    public enum ApiCategory {
        /** 기본 버킷만 */
        DEFAULT,
        /** 건강 기록 쓰기 (복약 기록·회차·약·증상): {@code api.*} 버킷도 */
        RECORD,
        /** 무거운 조회 (내보내기·리포트·복약 통계·홈 달력): {@code heavy.*} 버킷도 */
        HEAVY
    }

    /**
     * 판정 결과
     *
     * @param allowed            통과 여부
     * @param limitPerMinute     대표 버킷의 분 한도 (응답 헤더용)
     * @param limitPerHour       대표 버킷의 시간 한도
     * @param remainingThisMinute 이번 분에 남은 횟수 (가장 적은 버킷 기준, 알 수 없으면 -1)
     * @param retryAfterSeconds  거절됐을 때 다시 시도까지 초
     */
    public record Decision(boolean allowed, int limitPerMinute, int limitPerHour, long remainingThisMinute,
                           long retryAfterSeconds) {}

    @Autowired
    public RateLimitingService(RedisTemplate<String, Object> redisTemplate,
                               @Autowired(required = false) RateLimitProperties properties,
                               @Autowired(required = false) MeterRegistry meterRegistry) {
        this(redisTemplate, properties, meterRegistry, System::currentTimeMillis);
    }

    RateLimitingService(RedisTemplate<String, Object> redisTemplate, RateLimitProperties properties,
                        MeterRegistry meterRegistry, LongSupplier clock) {
        this.redisTemplate = redisTemplate;
        this.properties = properties != null ? properties : new RateLimitProperties();
        this.meterRegistry = meterRegistry;
        this.clock = clock;
    }

    /**
     * 인증 API 한 번 (로그인·가입·가입 여부 확인·토큰 교환·로그아웃·탈퇴 취소).
     *
     * @param clientIp 클라이언트 IP
     * @param loginId  요청 본문의 loginId (없으면 null → IP 버킷만)
     */
    public Decision consumeAuth(String clientIp, String loginId) {
        RateLimitProperties.Auth auth = properties.getAuth();
        RateLimitProperties.AuthIp authIp = properties.getAuthIp();
        String ip = TrustedProxyService.rateLimitBucket(clientIp);
        List<Bucket> buckets = new ArrayList<>(2);
        if (loginId != null && !loginId.isBlank()) {
            buckets.add(new Bucket("auth:ip:" + ip + ":id:" + LoginIds.canonicalHash(loginId).substring(0, 16),
                    auth.getPerMinute(), auth.getPerHour()));
        }
        buckets.add(new Bucket("auth-ip:" + ip, authIp.getPerMinute(), authIp.getPerHour()));
        Decision decision = consume(buckets);
        recordMetric("auth", decision.allowed());
        return decision;
    }

    /**
     * 인증이 필요한(또는 인증된) API 한 번. 회원 기본 버킷과, 종류에 따라 건강 기록·무거운 조회 버킷을 함께 센다.
     * 응답 헤더의 한도는 가장 좁은 종류의 버킷 값이다.
     *
     * @param memberId 서명이 맞는 access token 의 회원 ID (없으면 null → IP)
     * @param clientIp 클라이언트 IP
     * @param category 경로 종류
     */
    public Decision consumeApi(Long memberId, String clientIp, ApiCategory category) {
        String who = memberId != null ? "member:" + memberId : "ip:" + TrustedProxyService.rateLimitBucket(clientIp);
        List<Bucket> buckets = new ArrayList<>(2);
        if (category == ApiCategory.RECORD) {
            RateLimitProperties.Api api = properties.getApi();
            buckets.add(new Bucket("api:" + who, api.getPerMinute(), api.getPerHour()));
        } else if (category == ApiCategory.HEAVY) {
            RateLimitProperties.Heavy heavy = properties.getHeavy();
            buckets.add(new Bucket("heavy:" + who, heavy.getPerMinute(), heavy.getPerHour()));
        }
        RateLimitProperties.Member member = properties.getMember();
        buckets.add(new Bucket("member-api:" + who, member.getPerMinute(), member.getPerHour()));
        Decision decision = consume(buckets);
        recordMetric(category == ApiCategory.DEFAULT ? "api" : "api-" + category.name().toLowerCase(java.util.Locale.ROOT),
                decision.allowed());
        return decision;
    }

    public boolean isDegraded() {
        return isDegradedModeActive();
    }

    private Decision consume(List<Bucket> buckets) {
        Bucket primary = buckets.get(0);
        if (isDegradedModeActive()) {
            logDegradedRequest();
            return new Decision(true, primary.perMinute(), primary.perHour(), -1, 0);
        }
        long now = clock.getAsLong();
        List<String> keys = new ArrayList<>(buckets.size() * 2);
        List<String> args = new ArrayList<>(2 + buckets.size() * 2);
        args.add(String.valueOf(now));
        args.add(now + ":" + UUID.randomUUID());
        for (Bucket bucket : buckets) {
            keys.add(KEY_PREFIX + bucket.key() + ":m");
            keys.add(KEY_PREFIX + bucket.key() + ":h");
            args.add(String.valueOf(Math.max(1, bucket.perMinute())));
            args.add(String.valueOf(Math.max(1, bucket.perHour())));
        }
        try {
            List<?> result = redisTemplate.execute(CONSUME, StringRedisSerializer.UTF_8, LIST_RESULT, keys, args.toArray());
            if (result == null || result.size() < 3) {
                throw new IllegalStateException("레이트 리밋 스크립트 결과가 비었습니다");
            }
            boolean allowed = toLong(result.get(0)) == 1L;
            long remaining = Math.max(0, toLong(result.get(1)));
            long retryAfterMs = toLong(result.get(2));
            if (!allowed) {
                log.warn("[RATE_LIMIT] 한도 초과 - bucket: {}", primary.key().replaceAll(":id:[0-9a-f]+", ":id:*"));
            }
            return new Decision(allowed, primary.perMinute(), primary.perHour(), allowed ? remaining : 0,
                    allowed ? 0 : Math.max(1, (retryAfterMs + 999) / 1000));
        } catch (Exception e) {
            enterDegradedMode(e);
            return new Decision(true, primary.perMinute(), primary.perHour(), -1, 0);
        }
    }

    private static long toLong(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        return Long.parseLong(String.valueOf(value));
    }

    private boolean isDegradedModeActive() {
        long until = degradedUntilEpochMs.get();
        if (until == 0L) {
            return false;
        }
        long now = clock.getAsLong();
        if (now >= until && degradedUntilEpochMs.compareAndSet(until, 0L)) {
            log.info("[RATE_LIMIT] Fail-open window expired. Resuming normal rate limiting.");
            return false;
        }
        return now < until;
    }

    private void enterDegradedMode(Exception e) {
        long now = clock.getAsLong();
        degradedUntilEpochMs.set(now + Duration.ofSeconds(properties.getDegradeSeconds()).toMillis());
        long lastLog = lastDegradedLogEpochMs.get();
        if (now - lastLog >= MIN_DEGRADED_LOG_INTERVAL_MS && lastDegradedLogEpochMs.compareAndSet(lastLog, now)) {
            log.error("[RATE_LIMIT] Redis unavailable. Entering fail-open mode for {} seconds: {}",
                    properties.getDegradeSeconds(), e.getMessage());
        }
    }

    private void logDegradedRequest() {
        long now = clock.getAsLong();
        long lastLog = lastDegradedLogEpochMs.get();
        if (now - lastLog >= MIN_DEGRADED_LOG_INTERVAL_MS && lastDegradedLogEpochMs.compareAndSet(lastLog, now)) {
            log.warn("[RATE_LIMIT] Fail-open mode active. Allowing requests without Redis enforcement.");
        }
    }

    private void recordMetric(String endpointType, boolean allowed) {
        if (meterRegistry == null || !properties.isMetricsEnabled()) {
            return;
        }
        Counter.builder("rate_limit.requests")
                .tag("endpoint_type", endpointType)
                .tag("outcome", allowed ? "allowed" : "blocked")
                .register(meterRegistry)
                .increment();
    }
}

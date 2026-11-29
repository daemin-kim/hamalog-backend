package com.Hamalog.service.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.Hamalog.config.RateLimitProperties;
import com.Hamalog.security.LoginIds;
import com.Hamalog.service.security.RateLimitingService.Decision;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.data.redis.serializer.RedisSerializer;

@DisplayName("RateLimitingService 테스트 (원자적 슬라이딩 윈도, 회원·IP+loginId 키)")
class RateLimitingServiceTest {

    @SuppressWarnings("unchecked")
    private final RedisTemplate<String, Object> redisTemplate = mock(RedisTemplate.class);
    private final AtomicLong now = new AtomicLong(1_700_000_000_000L);
    private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
    private RateLimitingService service;

    @BeforeEach
    void setUp() {
        service = new RateLimitingService(redisTemplate, new RateLimitProperties(), meterRegistry, now::get);
    }

    @SuppressWarnings("unchecked")
    private void scriptReturns(List<?>... results) {
        var stub = when(redisTemplate.execute(any(RedisScript.class), any(RedisSerializer.class),
                any(RedisSerializer.class), anyList(), any(Object[].class)));
        for (List<?> result : results) {
            stub = stub.thenReturn(result);
        }
    }

    @SuppressWarnings("unchecked")
    private ArgumentCaptor<List<String>> keysCaptor() {
        return ArgumentCaptor.forClass(List.class);
    }

    @Nested
    @DisplayName("인증 API")
    class Auth {

        @Test
        @DisplayName("loginId 가 있으면 IP+loginId 버킷(분 5·시간 20)과 IP 버킷(분 30·시간 300)을 한 번에 확인·기록한다")
        @SuppressWarnings("unchecked")
        void ipAndLoginIdBuckets() {
            scriptReturns(List.of(1L, 4L, 0L));

            Decision decision = service.consumeAuth("203.0.113.7", "User@Example.com");

            assertThat(decision.allowed()).isTrue();
            assertThat(decision.limitPerMinute()).isEqualTo(5);
            assertThat(decision.limitPerHour()).isEqualTo(20);
            assertThat(decision.remainingThisMinute()).isEqualTo(4);
            ArgumentCaptor<List<String>> keys = keysCaptor();
            ArgumentCaptor<Object[]> args = ArgumentCaptor.forClass(Object[].class);
            verify(redisTemplate).execute(any(RedisScript.class), any(RedisSerializer.class), any(RedisSerializer.class),
                    keys.capture(), args.capture());
            String idHash = LoginIds.canonicalHash("user@example.com").substring(0, 16);
            assertThat(keys.getValue()).containsExactly(
                    "rate_limit:auth:ip:203.0.113.7:id:" + idHash + ":m",
                    "rate_limit:auth:ip:203.0.113.7:id:" + idHash + ":h",
                    "rate_limit:auth-ip:203.0.113.7:m",
                    "rate_limit:auth-ip:203.0.113.7:h");
            Object[] argv = args.getAllValues().stream()
                    .flatMap(value -> value instanceof Object[] array ? java.util.Arrays.stream(array)
                            : java.util.stream.Stream.of((Object) value))
                    .toArray();
            assertThat(argv).hasSize(6);
            assertThat(argv[0]).isEqualTo(String.valueOf(now.get()));
            assertThat(argv).endsWith("5", "20", "30", "300");
            // 키에 이메일 원문이 들어가지 않는다
            assertThat(String.join(",", keys.getValue())).doesNotContain("example.com");
        }

        @Test
        @DisplayName("같은 밀리초의 요청도 ZSET 멤버가 매번 달라 따로 센다")
        @SuppressWarnings("unchecked")
        void uniqueMemberPerRequest() {
            scriptReturns(List.of(1L, 4L, 0L), List.of(1L, 3L, 0L));
            ArgumentCaptor<Object[]> args = ArgumentCaptor.forClass(Object[].class);

            service.consumeAuth("1.1.1.1", null);
            service.consumeAuth("1.1.1.1", null);

            verify(redisTemplate, times(2)).execute(any(RedisScript.class), any(RedisSerializer.class),
                    any(RedisSerializer.class), anyList(), args.capture());
            List<Object> all = args.getAllValues().stream()
                    .flatMap(value -> value instanceof Object[] array ? java.util.Arrays.stream(array)
                            : java.util.stream.Stream.of((Object) value))
                    .toList();
            // 인자 배열 두 번: [now, member, 30, 300] × 2 — 멤버(두 번째)가 서로 다르다
            assertThat(all).hasSize(8);
            assertThat(all.get(1)).isNotEqualTo(all.get(5));
        }

        @Test
        @DisplayName("loginId 가 없으면(카카오·Apple·로그아웃·탈퇴 취소) IP 버킷만, 초과면 Retry-After 초를 올림")
        @SuppressWarnings("unchecked")
        void ipOnlyAndBlocked() {
            scriptReturns(List.of(0L, 0L, 1_500L));

            Decision decision = service.consumeAuth("1.1.1.1", "  ");

            assertThat(decision.allowed()).isFalse();
            assertThat(decision.retryAfterSeconds()).isEqualTo(2);
            assertThat(decision.limitPerMinute()).isEqualTo(30);
            ArgumentCaptor<List<String>> keys = keysCaptor();
            verify(redisTemplate).execute(any(RedisScript.class), any(RedisSerializer.class), any(RedisSerializer.class),
                    keys.capture(), any(Object[].class));
            assertThat(keys.getValue()).containsExactly("rate_limit:auth-ip:1.1.1.1:m", "rate_limit:auth-ip:1.1.1.1:h");
            assertThat(meterRegistry.get("rate_limit.requests").tag("outcome", "blocked").counter().count())
                    .isEqualTo(1.0);
        }
    }

    @Nested
    @DisplayName("건강 기록 API")
    class Api {

        @Test
        @DisplayName("토큰의 회원 ID 로 센다 (공유 IP 의 다른 사용자와 한도를 나누지 않는다), 없으면 IP")
        @SuppressWarnings("unchecked")
        void memberKeyOrIp() {
            scriptReturns(List.of(1L, 59L, 0L), List.of(1L, 59L, 0L));
            ArgumentCaptor<List<String>> keys = keysCaptor();

            service.consumeApi(42L, "100.64.0.1");
            service.consumeApi(null, "100.64.0.1");

            verify(redisTemplate, times(2)).execute(any(RedisScript.class), any(RedisSerializer.class),
                    any(RedisSerializer.class), keys.capture(), any(Object[].class));
            assertThat(keys.getAllValues().get(0)).containsExactly("rate_limit:api:member:42:m", "rate_limit:api:member:42:h");
            assertThat(keys.getAllValues().get(1)).containsExactly("rate_limit:api:ip:100.64.0.1:m", "rate_limit:api:ip:100.64.0.1:h");
        }
    }

    @Nested
    @DisplayName("Redis 장애")
    class Degraded {

        @Test
        @DisplayName("오류면 정해진 시간 동안 Redis 없이 통과(fail-open)하고, 시간이 지나면 다시 센다")
        @SuppressWarnings("unchecked")
        void failOpenThenRecover() {
            when(redisTemplate.execute(any(RedisScript.class), any(RedisSerializer.class), any(RedisSerializer.class),
                    anyList(), any(Object[].class)))
                    .thenThrow(new RedisConnectionFailureException("down"))
                    .thenReturn(List.of(1L, 4L, 0L));

            assertThat(service.consumeApi(1L, "1.1.1.1").allowed()).isTrue();
            assertThat(service.isDegraded()).isTrue();
            assertThat(service.consumeApi(1L, "1.1.1.1").allowed()).isTrue();
            verify(redisTemplate, times(1)).execute(any(RedisScript.class), any(RedisSerializer.class),
                    any(RedisSerializer.class), anyList(), any(Object[].class));

            now.addAndGet(301_000);
            assertThat(service.isDegraded()).isFalse();
            assertThat(service.consumeApi(1L, "1.1.1.1").remainingThisMinute()).isEqualTo(4);
        }

        @Test
        @DisplayName("스크립트 결과가 비정상이면 fail-open")
        @SuppressWarnings("unchecked")
        void malformedResult() {
            scriptReturns(List.of(1L));

            assertThat(service.consumeAuth("1.1.1.1", "a@b.com").allowed()).isTrue();
            assertThat(service.isDegraded()).isTrue();
            verify(redisTemplate, never()).opsForZSet();
        }
    }
}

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
import com.Hamalog.service.security.RateLimitingService.ApiCategory;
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
        @DisplayName("loginId 가 없으면(Google 토큰 로그인·로그아웃·탈퇴 취소) IP 버킷만, 초과면 Retry-After 초를 올림")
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
    @DisplayName("인증이 필요한 API")
    class Api {

        @Test
        @DisplayName("건강 기록 쓰기: 회원 ID 로 기록 버킷(분 60·시간 1000)과 회원 기본 버킷(분 120·시간 3000)을 함께, 토큰이 없으면 IP")
        @SuppressWarnings("unchecked")
        void recordUsesMemberKeyOrIp() {
            scriptReturns(List.of(1L, 59L, 0L), List.of(1L, 59L, 0L));
            ArgumentCaptor<List<String>> keys = keysCaptor();
            ArgumentCaptor<Object[]> args = ArgumentCaptor.forClass(Object[].class);

            Decision decision = service.consumeApi(42L, "100.64.0.1", ApiCategory.RECORD);
            service.consumeApi(null, "100.64.0.1", ApiCategory.RECORD);

            verify(redisTemplate, times(2)).execute(any(RedisScript.class), any(RedisSerializer.class),
                    any(RedisSerializer.class), keys.capture(), args.capture());
            assertThat(keys.getAllValues().get(0)).containsExactly(
                    "rate_limit:api:member:42:m", "rate_limit:api:member:42:h",
                    "rate_limit:member-api:member:42:m", "rate_limit:member-api:member:42:h");
            assertThat(keys.getAllValues().get(1)).containsExactly(
                    "rate_limit:api:ip:100.64.0.1:m", "rate_limit:api:ip:100.64.0.1:h",
                    "rate_limit:member-api:ip:100.64.0.1:m", "rate_limit:member-api:ip:100.64.0.1:h");
            assertThat(decision.limitPerMinute()).isEqualTo(60);
            assertThat(flatten(args.getAllValues()).subList(0, 6)).endsWith("60", "1000", "120", "3000");
        }

        @Test
        @DisplayName("그 밖의 모든 경로는 회원 기본 버킷만, 무거운 조회는 무거운 버킷(분 30·시간 300)도")
        @SuppressWarnings("unchecked")
        void defaultAndHeavyBuckets() {
            scriptReturns(List.of(1L, 119L, 0L), List.of(1L, 29L, 0L));
            ArgumentCaptor<List<String>> keys = keysCaptor();

            Decision basic = service.consumeApi(7L, "1.1.1.1", ApiCategory.DEFAULT);
            Decision heavy = service.consumeApi(7L, "1.1.1.1", ApiCategory.HEAVY);

            verify(redisTemplate, times(2)).execute(any(RedisScript.class), any(RedisSerializer.class),
                    any(RedisSerializer.class), keys.capture(), any(Object[].class));
            assertThat(keys.getAllValues().get(0)).containsExactly(
                    "rate_limit:member-api:member:7:m", "rate_limit:member-api:member:7:h");
            assertThat(keys.getAllValues().get(1)).containsExactly(
                    "rate_limit:heavy:member:7:m", "rate_limit:heavy:member:7:h",
                    "rate_limit:member-api:member:7:m", "rate_limit:member-api:member:7:h");
            assertThat(basic.limitPerMinute()).isEqualTo(120);
            assertThat(basic.limitPerHour()).isEqualTo(3000);
            assertThat(heavy.limitPerMinute()).isEqualTo(30);
            assertThat(heavy.limitPerHour()).isEqualTo(300);
        }

        @Test
        @DisplayName("IP 키의 IPv6 는 /64 로 묶는다 (주소 끝을 바꿔 가며 새 한도를 받지 못한다)")
        @SuppressWarnings("unchecked")
        void ipv6KeyedByPrefix() {
            scriptReturns(List.of(1L, 29L, 0L), List.of(1L, 28L, 0L));
            ArgumentCaptor<List<String>> keys = keysCaptor();

            service.consumeAuth("2001:db8:aa:bb:1111:2222:3333:4444", null);
            service.consumeApi(null, "2001:db8:aa:bb::9", ApiCategory.DEFAULT);

            verify(redisTemplate, times(2)).execute(any(RedisScript.class), any(RedisSerializer.class),
                    any(RedisSerializer.class), keys.capture(), any(Object[].class));
            assertThat(keys.getAllValues().get(0)).containsExactly(
                    "rate_limit:auth-ip:2001:db8:aa:bb::/64:m", "rate_limit:auth-ip:2001:db8:aa:bb::/64:h");
            assertThat(keys.getAllValues().get(1)).containsExactly(
                    "rate_limit:member-api:ip:2001:db8:aa:bb::/64:m", "rate_limit:member-api:ip:2001:db8:aa:bb::/64:h");
        }

        private List<Object> flatten(List<Object[]> values) {
            return values.stream()
                    .flatMap(value -> value instanceof Object[] array ? java.util.Arrays.stream(array)
                            : java.util.stream.Stream.of((Object) value))
                    .toList();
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

            assertThat(service.consumeApi(1L, "1.1.1.1", ApiCategory.RECORD).allowed()).isTrue();
            assertThat(service.isDegraded()).isTrue();
            assertThat(service.consumeApi(1L, "1.1.1.1", ApiCategory.RECORD).allowed()).isTrue();
            verify(redisTemplate, times(1)).execute(any(RedisScript.class), any(RedisSerializer.class),
                    any(RedisSerializer.class), anyList(), any(Object[].class));

            now.addAndGet(301_000);
            assertThat(service.isDegraded()).isFalse();
            assertThat(service.consumeApi(1L, "1.1.1.1", ApiCategory.RECORD).remainingThisMinute()).isEqualTo(4);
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

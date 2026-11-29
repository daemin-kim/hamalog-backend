package com.Hamalog.service.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.Hamalog.exception.DetailedCustomException;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.security.LoginIds;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.data.redis.serializer.RedisSerializer;
import org.springframework.http.HttpStatus;

@DisplayName("계정별 로그인 시도 잠금")
class LoginAttemptServiceTest {

    private static final Duration WINDOW = Duration.ofMinutes(15);
    private static final Duration LOCK = Duration.ofMinutes(15);

    /** 비밀번호가 틀린 로그인을 times 번 */
    private static void failTimes(LoginAttemptService service, String loginId, int times) {
        for (int i = 0; i < times; i++) {
            service.recordFailure(loginId, service.reserveAttempt(loginId));
        }
    }

    @Nested
    @DisplayName("메모리 카운터 (Redis 없음·장애)")
    class Local {

        private final AtomicLong now = new AtomicLong(10_000_000L);
        private final LoginAttemptService service = new LoginAttemptService(null, 10, WINDOW, LOCK, now::get);

        @Test
        @DisplayName("9번까지는 그대로, 10번째 실패에 429 LOGIN_TEMPORARILY_LOCKED (retryAfterMinutes=15, Retry-After=900)")
        void locksOnTenthFailure() {
            failTimes(service, "victim@example.com", 9);
            long tenth = service.reserveAttempt("victim@example.com");
            assertThat(tenth).isEqualTo(10);

            assertThatThrownBy(() -> service.recordFailure("victim@example.com", tenth))
                    .isInstanceOfSatisfying(DetailedCustomException.class, e -> {
                        assertThat(e.getErrorCode()).isEqualTo(ErrorCode.LOGIN_TEMPORARILY_LOCKED);
                        assertThat(e.getStatus()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
                        assertThat(e.getDetails()).containsEntry("retryAfterMinutes", 15L);
                        assertThat(e.getHeaders()).containsEntry("Retry-After", "900");
                    });
            // 잠긴 동안은 비밀번호를 확인할 기회(예약)조차 주지 않는다
            assertThatThrownBy(() -> service.reserveAttempt("victim@example.com"))
                    .hasFieldOrPropertyWithValue("errorCode", ErrorCode.LOGIN_TEMPORARILY_LOCKED);
        }

        @Test
        @DisplayName("동시에 처리 중인 시도도 예약 순서로 센다: 한도를 넘는 시도는 비밀번호 확인 전에 429 (분산 대입 방지)")
        void concurrentAttemptsCannotExceedLimit() {
            failTimes(service, "a@b.com", 8);
            // 9·10번째 시도가 아직 결과를 기다리는 동안 더 들어온 시도들
            long ninth = service.reserveAttempt("a@b.com");
            long tenth = service.reserveAttempt("a@b.com");
            List<Integer> rejected = new ArrayList<>();
            for (int i = 0; i < 5; i++) {
                try {
                    service.reserveAttempt("a@b.com");
                } catch (DetailedCustomException e) {
                    rejected.add(i);
                }
            }

            assertThat(ninth).isEqualTo(9);
            assertThat(tenth).isEqualTo(10);
            assertThat(rejected).hasSize(5);
        }

        @Test
        @DisplayName("남은 시간은 올림한 분, 잠금이 끝나면 다시 시도할 수 있다")
        void unlocksAfterLockDuration() {
            failTimes(service, "a@b.com", 9);
            assertThatThrownBy(() -> failTimes(service, "a@b.com", 1)).isInstanceOf(DetailedCustomException.class);

            now.addAndGet(Duration.ofMinutes(14).plusSeconds(1).toMillis());
            assertThatThrownBy(() -> service.reserveAttempt("a@b.com"))
                    .isInstanceOfSatisfying(DetailedCustomException.class, e -> {
                        assertThat(e.getDetails()).containsEntry("retryAfterMinutes", 1L);
                        assertThat(e.getHeaders()).containsEntry("Retry-After", "59");
                    });

            now.addAndGet(Duration.ofMinutes(1).toMillis());
            assertThat(service.reserveAttempt("a@b.com")).isEqualTo(1);
            service.cleanupExpired();
        }

        @Test
        @DisplayName("대소문자·악센트·앞뒤 공백만 다른 로그인 ID 는 같은 카운터 (새 카운터로 우회 불가)")
        void canonicalLoginIdSharesCounter() {
            failTimes(service, "Victim@Example.com", 5);
            failTimes(service, " victim@example.com ", 3);
            failTimes(service, "victím@example.com", 1);

            assertThatThrownBy(() -> failTimes(service, "VICTIM@EXAMPLE.COM", 1))
                    .isInstanceOf(DetailedCustomException.class);
            assertThatThrownBy(() -> service.reserveAttempt("victim@example.com"))
                    .isInstanceOf(DetailedCustomException.class);
        }

        @Test
        @DisplayName("비밀번호가 맞으면 횟수를 지운다, 창(15분)이 지나면 새로 센다")
        void successAndWindowReset() {
            failTimes(service, "a@b.com", 9);
            service.reserveAttempt("a@b.com");
            service.recordSuccess("a@b.com");
            failTimes(service, "a@b.com", 9);

            now.addAndGet(WINDOW.toMillis() + 1);
            failTimes(service, "a@b.com", 9);
            assertThatCode(() -> service.reserveAttempt("a@b.com")).doesNotThrowAnyException();
        }
    }

    @Nested
    @DisplayName("Redis")
    class Redis {

        @SuppressWarnings("unchecked")
        private final RedisTemplate<String, Object> redisTemplate = mock(RedisTemplate.class);
        private final LoginAttemptService service =
                new LoginAttemptService(redisTemplate, 10, WINDOW, LOCK, System::currentTimeMillis);
        private final String hash = LoginIds.canonicalHash("a@b.com");

        @SuppressWarnings("unchecked")
        private void scriptReturns(Long... results) {
            var stub = when(redisTemplate.execute(any(RedisScript.class), any(RedisSerializer.class),
                    any(RedisSerializer.class), anyList(), any(Object[].class)));
            for (Long result : results) {
                stub = stub.thenReturn(result);
            }
        }

        @Test
        @DisplayName("예약은 Lua 한 번(창·최대 시도·잠금 시간), 음수 결과는 남은 잠금 → 429")
        @SuppressWarnings("unchecked")
        void reserveScript() {
            scriptReturns(3L, -120_000L);

            assertThat(service.reserveAttempt("a@b.com")).isEqualTo(3);
            assertThatThrownBy(() -> service.reserveAttempt("A@B.com"))
                    .isInstanceOfSatisfying(DetailedCustomException.class,
                            e -> assertThat(e.getDetails()).containsEntry("retryAfterMinutes", 2L));

            verify(redisTemplate, times(2)).execute(any(RedisScript.class), any(RedisSerializer.class),
                    any(RedisSerializer.class), eq(List.of("login_fail:" + hash, "login_lock:" + hash)),
                    any(Object[].class));
        }

        @Test
        @DisplayName("한도에 닿은 시도가 틀리면 잠금 스크립트를 실행하고 429, 그 전 시도는 Redis 를 더 부르지 않는다")
        @SuppressWarnings("unchecked")
        void lockOnLimit() {
            scriptReturns(900_000L);

            assertThatCode(() -> service.recordFailure("a@b.com", 9)).doesNotThrowAnyException();
            assertThatThrownBy(() -> service.recordFailure("a@b.com", 10))
                    .hasFieldOrPropertyWithValue("errorCode", ErrorCode.LOGIN_TEMPORARILY_LOCKED);
            verify(redisTemplate, times(1)).execute(any(RedisScript.class), any(RedisSerializer.class),
                    any(RedisSerializer.class), anyList(), any(Object[].class));
        }

        @Test
        @DisplayName("성공하면 시도 카운터를 지운다")
        void reset() {
            service.recordSuccess("a@b.com");
            verify(redisTemplate).delete("login_fail:" + hash);
        }

        @Test
        @DisplayName("Redis 장애면 메모리로 센다 (fail-open 하지 않는다)")
        @SuppressWarnings("unchecked")
        void redisFailureFallsBackToMemory() {
            when(redisTemplate.execute(any(RedisScript.class), any(RedisSerializer.class), any(RedisSerializer.class),
                    anyList(), any(Object[].class)))
                    .thenThrow(new RedisConnectionFailureException("down"));
            when(redisTemplate.delete(anyString())).thenThrow(new RedisConnectionFailureException("down"));

            failTimes(service, "a@b.com", 9);
            assertThatThrownBy(() -> failTimes(service, "a@b.com", 1)).isInstanceOf(DetailedCustomException.class);
            assertThatThrownBy(() -> service.reserveAttempt("a@b.com")).isInstanceOf(DetailedCustomException.class);
            assertThatCode(() -> service.recordSuccess("a@b.com")).doesNotThrowAnyException();
        }
    }
}

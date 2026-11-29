package com.Hamalog.service.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.Hamalog.exception.ErrorCode;
import com.Hamalog.exception.StatusCustomException;
import com.Hamalog.security.LoginIds;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.data.redis.serializer.RedisSerializer;
import org.springframework.http.HttpStatus;

@DisplayName("계정별 로그인 실패 잠금")
class LoginAttemptServiceTest {

    private static final Duration WINDOW = Duration.ofMinutes(15);
    private static final Duration LOCK = Duration.ofMinutes(15);

    private static void failTimes(LoginAttemptService service, String loginId, int times) {
        for (int i = 0; i < times; i++) {
            service.recordFailure(loginId);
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
            assertThatCode(() -> service.assertNotLocked("victim@example.com")).doesNotThrowAnyException();

            assertThatThrownBy(() -> service.recordFailure("victim@example.com"))
                    .isInstanceOfSatisfying(StatusCustomException.class, e -> {
                        assertThat(e.getErrorCode()).isEqualTo(ErrorCode.LOGIN_TEMPORARILY_LOCKED);
                        assertThat(e.getStatus()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
                        assertThat(e.getDetails()).containsEntry("retryAfterMinutes", 15L);
                        assertThat(e.getHeaders()).containsEntry("Retry-After", "900");
                    });
            assertThatThrownBy(() -> service.assertNotLocked("victim@example.com"))
                    .hasFieldOrPropertyWithValue("errorCode", ErrorCode.LOGIN_TEMPORARILY_LOCKED);
        }

        @Test
        @DisplayName("남은 시간은 올림한 분, 잠금이 끝나면 다시 시도할 수 있다")
        void unlocksAfterLockDuration() {
            failTimes(service, "a@b.com", 9);
            assertThatThrownBy(() -> service.recordFailure("a@b.com")).isInstanceOf(StatusCustomException.class);

            now.addAndGet(Duration.ofMinutes(14).plusSeconds(1).toMillis());
            assertThatThrownBy(() -> service.assertNotLocked("a@b.com"))
                    .isInstanceOfSatisfying(StatusCustomException.class, e -> {
                        assertThat(e.getDetails()).containsEntry("retryAfterMinutes", 1L);
                        assertThat(e.getHeaders()).containsEntry("Retry-After", "59");
                    });

            now.addAndGet(Duration.ofMinutes(1).toMillis());
            assertThatCode(() -> service.assertNotLocked("a@b.com")).doesNotThrowAnyException();
            service.cleanupExpired();
        }

        @Test
        @DisplayName("대소문자·악센트·앞뒤 공백만 다른 로그인 ID 는 같은 카운터 (새 카운터로 우회 불가)")
        void canonicalLoginIdSharesCounter() {
            failTimes(service, "Victim@Example.com", 5);
            failTimes(service, " victim@example.com ", 3);
            service.recordFailure("victím@example.com");

            assertThatThrownBy(() -> service.recordFailure("VICTIM@EXAMPLE.COM"))
                    .isInstanceOf(StatusCustomException.class);
            assertThatThrownBy(() -> service.assertNotLocked("victim@example.com"))
                    .isInstanceOf(StatusCustomException.class);
        }

        @Test
        @DisplayName("비밀번호가 맞으면 실패 횟수를 지운다, 창(15분)이 지나면 새로 센다")
        void successAndWindowReset() {
            failTimes(service, "a@b.com", 9);
            service.recordSuccess("a@b.com");
            failTimes(service, "a@b.com", 9);

            now.addAndGet(WINDOW.toMillis() + 1);
            failTimes(service, "a@b.com", 9);
            assertThatCode(() -> service.assertNotLocked("a@b.com")).doesNotThrowAnyException();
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

        @Test
        @DisplayName("실패는 Lua 한 번으로 원자적으로 센다 (창·최대 횟수·잠금 시간을 넘김), 잠기면 429")
        @SuppressWarnings("unchecked")
        void atomicScript() {
            when(redisTemplate.execute(any(RedisScript.class), any(RedisSerializer.class), any(RedisSerializer.class), anyList(), any(), any(), any()))
                    .thenReturn(0L)
                    .thenReturn(LOCK.toMillis());

            service.recordFailure("a@b.com");
            assertThatThrownBy(() -> service.recordFailure("A@B.com"))
                    .hasFieldOrPropertyWithValue("errorCode", ErrorCode.LOGIN_TEMPORARILY_LOCKED);

            verify(redisTemplate, org.mockito.Mockito.times(2)).execute(any(RedisScript.class), any(RedisSerializer.class), any(RedisSerializer.class),
                    eq(List.of("login_fail:" + hash, "login_lock:" + hash)),
                    eq("900000"), eq("10"), eq("900000"));
        }

        @Test
        @DisplayName("잠금 여부는 잠금 키 TTL 로 보고, 성공하면 실패 카운터를 지운다")
        void lockTtlAndReset() {
            when(redisTemplate.getExpire("login_lock:" + hash, TimeUnit.MILLISECONDS)).thenReturn(120_000L);
            assertThatThrownBy(() -> service.assertNotLocked("a@b.com"))
                    .isInstanceOfSatisfying(StatusCustomException.class,
                            e -> assertThat(e.getDetails()).containsEntry("retryAfterMinutes", 2L));

            when(redisTemplate.getExpire("login_lock:" + hash, TimeUnit.MILLISECONDS)).thenReturn(-2L);
            assertThatCode(() -> service.assertNotLocked("a@b.com")).doesNotThrowAnyException();

            service.recordSuccess("a@b.com");
            verify(redisTemplate).delete("login_fail:" + hash);
        }

        @Test
        @DisplayName("Redis 장애면 메모리로 센다 (fail-open 하지 않는다)")
        @SuppressWarnings("unchecked")
        void redisFailureFallsBackToMemory() {
            when(redisTemplate.execute(any(RedisScript.class), any(RedisSerializer.class), any(RedisSerializer.class), anyList(), any(), any(), any()))
                    .thenThrow(new RedisConnectionFailureException("down"));
            when(redisTemplate.getExpire(anyString(), any(TimeUnit.class)))
                    .thenThrow(new RedisConnectionFailureException("down"));
            when(redisTemplate.delete(anyString())).thenThrow(new RedisConnectionFailureException("down"));

            failTimes(service, "a@b.com", 9);
            assertThatThrownBy(() -> service.recordFailure("a@b.com")).isInstanceOf(StatusCustomException.class);
            assertThatThrownBy(() -> service.assertNotLocked("a@b.com")).isInstanceOf(StatusCustomException.class);
            assertThatCode(() -> service.recordSuccess("a@b.com")).doesNotThrowAnyException();
        }
    }
}

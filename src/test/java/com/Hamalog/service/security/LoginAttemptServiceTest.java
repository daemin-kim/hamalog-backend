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
import com.Hamalog.service.security.LoginAttemptService.AttemptKey;
import com.Hamalog.service.security.LoginAttemptService.Limit;
import com.Hamalog.service.security.LoginAttemptService.Policy;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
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

    /** 로그인 10회·비밀번호 변경 5회, 둘 다 15분 창·15분 잠금 */
    private static Map<Policy, Limit> limits() {
        return Map.of(Policy.LOGIN, new Limit(10, WINDOW, LOCK), Policy.PASSWORD_CHANGE, new Limit(5, WINDOW, LOCK));
    }

    /** 가입되지 않은 로그인 ID 의 로그인 키 (정규형 해시) */
    private static AttemptKey id(String loginId) {
        return AttemptKey.loginForUnknownId(loginId);
    }

    /** 비밀번호가 틀린 로그인을 times 번 */
    private static void failTimes(LoginAttemptService service, String loginId, int times) {
        failTimes(service, id(loginId), times);
    }

    private static void failTimes(LoginAttemptService service, AttemptKey key, int times) {
        for (int i = 0; i < times; i++) {
            service.recordFailure(key, service.reserveAttempt(key));
        }
    }

    @Nested
    @DisplayName("메모리 카운터 (Redis 없음·장애)")
    class Local {

        private final AtomicLong now = new AtomicLong(10_000_000L);
        private final LoginAttemptService service = new LoginAttemptService(null, limits(), now::get);

        @Test
        @DisplayName("9번까지는 그대로, 10번째 실패에 429 LOGIN_TEMPORARILY_LOCKED (retryAfterMinutes=15, Retry-After=900)")
        void locksOnTenthFailure() {
            failTimes(service, "victim@example.com", 9);
            long tenth = service.reserveAttempt(id("victim@example.com"));
            assertThat(tenth).isEqualTo(10);

            assertThatThrownBy(() -> service.recordFailure(id("victim@example.com"), tenth))
                    .isInstanceOfSatisfying(DetailedCustomException.class, e -> {
                        assertThat(e.getErrorCode()).isEqualTo(ErrorCode.LOGIN_TEMPORARILY_LOCKED);
                        assertThat(e.getStatus()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
                        assertThat(e.getDetails()).containsEntry("retryAfterMinutes", 15L);
                        assertThat(e.getHeaders()).containsEntry("Retry-After", "900");
                    });
            // 잠긴 동안은 비밀번호를 확인할 기회(예약)조차 주지 않는다
            assertThatThrownBy(() -> service.reserveAttempt(id("victim@example.com")))
                    .hasFieldOrPropertyWithValue("errorCode", ErrorCode.LOGIN_TEMPORARILY_LOCKED);
        }

        @Test
        @DisplayName("동시에 처리 중인 시도도 예약 순서로 센다: 한도를 넘는 시도는 비밀번호 확인 전에 429 (분산 대입 방지)")
        void concurrentAttemptsCannotExceedLimit() {
            failTimes(service, "a@b.com", 8);
            // 9·10번째 시도가 아직 결과를 기다리는 동안 더 들어온 시도들
            long ninth = service.reserveAttempt(id("a@b.com"));
            long tenth = service.reserveAttempt(id("a@b.com"));
            List<Integer> rejected = new ArrayList<>();
            for (int i = 0; i < 5; i++) {
                try {
                    service.reserveAttempt(id("a@b.com"));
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
            assertThatThrownBy(() -> service.reserveAttempt(id("a@b.com")))
                    .isInstanceOfSatisfying(DetailedCustomException.class, e -> {
                        assertThat(e.getDetails()).containsEntry("retryAfterMinutes", 1L);
                        assertThat(e.getHeaders()).containsEntry("Retry-After", "59");
                    });

            now.addAndGet(Duration.ofMinutes(1).toMillis());
            assertThat(service.reserveAttempt(id("a@b.com"))).isEqualTo(1);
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
            assertThatThrownBy(() -> service.reserveAttempt(id("victim@example.com")))
                    .isInstanceOf(DetailedCustomException.class);
        }

        @Test
        @DisplayName("회원 키는 회원 ID 로 센다: 로그인 ID 를 어떻게 바꿔 보내도 DB 가 같은 회원을 찾으면 같은 횟수")
        void memberKeySharesCounterRegardlessOfLoginIdSpelling() {
            failTimes(service, AttemptKey.loginForMember(42L), 9);

            assertThatThrownBy(() -> failTimes(service, AttemptKey.loginForMember(42L), 1))
                    .hasFieldOrPropertyWithValue("errorCode", ErrorCode.LOGIN_TEMPORARILY_LOCKED);
            // 다른 회원·같은 이메일 문자열의 '없는 이메일' 키와는 섞이지 않는다
            assertThatCode(() -> service.reserveAttempt(AttemptKey.loginForMember(43L))).doesNotThrowAnyException();
            assertThatCode(() -> service.reserveAttempt(id("m:42"))).doesNotThrowAnyException();
        }

        @Test
        @DisplayName("비밀번호 변경은 5번째 실패에 429 PASSWORD_CHANGE_TEMPORARILY_LOCKED, 로그인 횟수와 따로 센다")
        void passwordChangePolicy() {
            AttemptKey key = AttemptKey.passwordChange(7L);
            failTimes(service, key, 4);
            long fifth = service.reserveAttempt(key);

            assertThatThrownBy(() -> service.recordFailure(key, fifth))
                    .isInstanceOfSatisfying(DetailedCustomException.class, e -> {
                        assertThat(e.getErrorCode()).isEqualTo(ErrorCode.PASSWORD_CHANGE_TEMPORARILY_LOCKED);
                        assertThat(e.getStatus()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
                        assertThat(e.getDetails()).containsEntry("retryAfterMinutes", 15L);
                        assertThat(e.getHeaders()).containsEntry("Retry-After", "900");
                    });
            assertThatThrownBy(() -> service.reserveAttempt(key))
                    .hasFieldOrPropertyWithValue("errorCode", ErrorCode.PASSWORD_CHANGE_TEMPORARILY_LOCKED);
            // 같은 회원의 로그인은 잠기지 않는다
            assertThatCode(() -> service.reserveAttempt(AttemptKey.loginForMember(7L))).doesNotThrowAnyException();
        }

        @Test
        @DisplayName("키 값: 회원 m:<id>, 비밀번호 변경 pwchange:<id>, 없는 이메일은 정규형 해시")
        void keyValues() {
            assertThat(AttemptKey.loginForMember(5L).value()).isEqualTo("m:5");
            assertThat(AttemptKey.passwordChange(5L).value()).isEqualTo("pwchange:5");
            assertThat(id("A@B.com").value()).isEqualTo(LoginIds.canonicalHash("a@b.com"));
            assertThat(new Limit(0, WINDOW, LOCK).maxFailures()).isEqualTo(1);
        }

        @Test
        @DisplayName("비밀번호가 맞으면 횟수를 지운다, 창(15분)이 지나면 새로 센다")
        void successAndWindowReset() {
            failTimes(service, "a@b.com", 9);
            service.reserveAttempt(id("a@b.com"));
            service.recordSuccess(id("a@b.com"));
            failTimes(service, "a@b.com", 9);

            now.addAndGet(WINDOW.toMillis() + 1);
            failTimes(service, "a@b.com", 9);
            assertThatCode(() -> service.reserveAttempt(id("a@b.com"))).doesNotThrowAnyException();
        }
    }

    @Nested
    @DisplayName("Redis")
    class Redis {

        @SuppressWarnings("unchecked")
        private final RedisTemplate<String, Object> redisTemplate = mock(RedisTemplate.class);
        private final LoginAttemptService service =
                new LoginAttemptService(redisTemplate, limits(), System::currentTimeMillis);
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

            assertThat(service.reserveAttempt(id("a@b.com"))).isEqualTo(3);
            assertThatThrownBy(() -> service.reserveAttempt(id("A@B.com")))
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

            assertThatCode(() -> service.recordFailure(id("a@b.com"), 9)).doesNotThrowAnyException();
            assertThatThrownBy(() -> service.recordFailure(id("a@b.com"), 10))
                    .hasFieldOrPropertyWithValue("errorCode", ErrorCode.LOGIN_TEMPORARILY_LOCKED);
            verify(redisTemplate, times(1)).execute(any(RedisScript.class), any(RedisSerializer.class),
                    any(RedisSerializer.class), anyList(), any(Object[].class));
        }

        @Test
        @DisplayName("회원 키는 login_fail:m:<회원 ID> / login_lock:m:<회원 ID>")
        @SuppressWarnings("unchecked")
        void memberKeyNames() {
            scriptReturns(1L);

            service.reserveAttempt(AttemptKey.loginForMember(42L));

            verify(redisTemplate).execute(any(RedisScript.class), any(RedisSerializer.class),
                    any(RedisSerializer.class), eq(List.of("login_fail:m:42", "login_lock:m:42")), any(Object[].class));
        }

        @Test
        @DisplayName("성공하면 시도 카운터를 지운다")
        void reset() {
            service.recordSuccess(id("a@b.com"));
            verify(redisTemplate).delete("login_fail:" + hash);
        }

        @Test
        @DisplayName("쓰기만 막힌 Redis(noeviction OOM)면 Redis 의 잠금을 읽어 그대로 429 — 메모리 카운터로 새 기회를 주지 않는다")
        @SuppressWarnings("unchecked")
        void writeBlockedRedisKeepsExistingLock() {
            when(redisTemplate.execute(any(RedisScript.class), any(RedisSerializer.class), any(RedisSerializer.class),
                    anyList(), any(Object[].class)))
                    .thenThrow(new org.springframework.data.redis.RedisSystemException("OOM command not allowed",
                            new RuntimeException("OOM")));
            when(redisTemplate.execute(any(org.springframework.data.redis.core.RedisCallback.class)))
                    .thenReturn(600_000L);

            assertThatThrownBy(() -> service.reserveAttempt(AttemptKey.loginForMember(42L)))
                    .isInstanceOfSatisfying(DetailedCustomException.class, e -> {
                        assertThat(e.getErrorCode()).isEqualTo(ErrorCode.LOGIN_TEMPORARILY_LOCKED);
                        assertThat(e.getDetails()).containsEntry("retryAfterMinutes", 10L);
                    });
        }

        @Test
        @DisplayName("쓰기만 막힌 Redis 면 Redis 에 쌓인 실패 횟수를 이어받아 센다 (8번 틀린 계정은 2번 더 틀리면 잠김)")
        @SuppressWarnings("unchecked")
        void writeBlockedRedisContinuesCount() {
            when(redisTemplate.execute(any(RedisScript.class), any(RedisSerializer.class), any(RedisSerializer.class),
                    anyList(), any(Object[].class)))
                    .thenThrow(new org.springframework.data.redis.RedisSystemException("OOM", new RuntimeException("OOM")));
            org.springframework.data.redis.connection.RedisConnection connection =
                    mock(org.springframework.data.redis.connection.RedisConnection.class,
                            org.mockito.Mockito.RETURNS_DEEP_STUBS);
            when(connection.keyCommands().pTtl(any(byte[].class))).thenReturn(-2L);
            when(connection.stringCommands().get(any(byte[].class))).thenReturn("8".getBytes());
            when(redisTemplate.execute(any(org.springframework.data.redis.core.RedisCallback.class)))
                    .thenAnswer(inv -> ((org.springframework.data.redis.core.RedisCallback<?>) inv.getArgument(0))
                            .doInRedis(connection));

            AttemptKey key = AttemptKey.loginForMember(7L);
            assertThat(service.reserveAttempt(key)).isEqualTo(9);
            service.recordFailure(key, 9);
            long tenth = service.reserveAttempt(key);
            assertThat(tenth).isEqualTo(10);
            assertThatThrownBy(() -> service.recordFailure(key, tenth)).isInstanceOf(DetailedCustomException.class);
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
            assertThatThrownBy(() -> service.reserveAttempt(id("a@b.com"))).isInstanceOf(DetailedCustomException.class);
            assertThatCode(() -> service.recordSuccess(id("a@b.com"))).doesNotThrowAnyException();
        }
    }
}

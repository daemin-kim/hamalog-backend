package com.Hamalog.service.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.util.ReflectionTestUtils;

@DisplayName("탈퇴 취소용 1회용 복구 토큰 저장소")
class AccountRestoreTokenStoreTest {

    @Nested
    @DisplayName("Redis 가 없거나 실패할 때 (이 인스턴스 메모리)")
    class LocalFallback {

        private final java.util.concurrent.atomic.AtomicLong now = new java.util.concurrent.atomic.AtomicLong(1_000_000L);
        private final AccountRestoreTokenStore store = new AccountRestoreTokenStore(null, now::get);

        @Test
        @DisplayName("발급한 토큰은 한 번만 회원 ID 로 바뀐다")
        void oneTimeUse() {
            String token = store.issue(42L);

            assertThat(token).hasSize(43).matches("[A-Za-z0-9_-]+");
            assertThat(store.consume(token)).contains(42L);
            assertThat(store.consume(token)).isEmpty();
        }

        @Test
        @DisplayName("토큰마다 값이 다르고, 위조·빈 값·너무 긴 값은 empty")
        void forgedTokens() {
            assertThat(store.issue(1L)).isNotEqualTo(store.issue(1L));
            assertThat(store.consume("forged")).isEmpty();
            assertThat(store.consume("")).isEmpty();
            assertThat(store.consume(null)).isEmpty();
            assertThat(store.consume("x".repeat(500))).isEmpty();
        }

        @Test
        @DisplayName("5분 안에는 쓸 수 있고, 5분이 지나면 empty, 만료 항목은 정리된다")
        @SuppressWarnings("unchecked")
        void expired() {
            String fresh = store.issue(6L);
            String token = store.issue(7L);
            String other = store.issue(8L);
            now.addAndGet(AccountRestoreTokenStore.TTL.toMillis() - 1);
            assertThat(store.consume(fresh)).contains(6L);

            now.addAndGet(2);
            assertThat(store.consume(token)).isEmpty();
            store.cleanupExpired();
            Map<String, Object> local = (Map<String, Object>) ReflectionTestUtils.getField(store, "localTokens");
            assertThat(local).isEmpty();
            assertThat(store.consume(other)).isEmpty();
        }

        @Test
        @DisplayName("원문 토큰은 저장하지 않는다 (SHA-256 해시만)")
        @SuppressWarnings("unchecked")
        void storesHashOnly() {
            String token = store.issue(3L);
            Map<String, Object> local = (Map<String, Object>) ReflectionTestUtils.getField(store, "localTokens");

            assertThat(local).containsOnlyKeys(AccountRestoreTokenStore.sha256Hex(token));
        }
    }

    @Nested
    @DisplayName("Redis")
    class Redis {

        @SuppressWarnings("unchecked")
        private final RedisTemplate<String, Object> redisTemplate = mock(RedisTemplate.class);
        @SuppressWarnings("unchecked")
        private final ValueOperations<String, Object> ops = mock(ValueOperations.class);

        @Test
        @DisplayName("해시 키에 5분 TTL 로 저장하고 GETDEL 로 한 번만 꺼낸다")
        void storesWithTtlAndGetDel() {
            when(redisTemplate.opsForValue()).thenReturn(ops);
            AccountRestoreTokenStore store = new AccountRestoreTokenStore(redisTemplate);

            String token = store.issue(42L);
            String key = "account_restore:" + AccountRestoreTokenStore.sha256Hex(token);
            verify(ops).set(key, "42", AccountRestoreTokenStore.TTL);

            when(ops.getAndDelete(key)).thenReturn("42");
            assertThat(store.consume(token)).contains(42L);
            when(ops.getAndDelete(key)).thenReturn(null);
            assertThat(store.consume(token)).isEmpty();
        }

        @Test
        @DisplayName("Redis 쓰기 실패면 메모리에 두고, 읽기 실패는 empty")
        void fallsBackToMemory() {
            when(redisTemplate.opsForValue()).thenReturn(ops);
            org.mockito.Mockito.doThrow(new RedisConnectionFailureException("down"))
                    .when(ops).set(anyString(), eq("9"), eq(AccountRestoreTokenStore.TTL));
            AccountRestoreTokenStore store = new AccountRestoreTokenStore(redisTemplate);

            String token = store.issue(9L);
            assertThat(store.consume(token)).contains(9L);
            // 쓰기가 Redis 에 실제로 반영됐을 수도 있으므로 메모리에서 꺼낼 때 Redis 키도 지운다 (1회용)
            verify(redisTemplate).delete("account_restore:" + AccountRestoreTokenStore.sha256Hex(token));

            when(ops.getAndDelete(anyString())).thenThrow(new RedisConnectionFailureException("down"));
            assertThat(store.consume("unknown-token")).isEmpty();
        }
    }
}

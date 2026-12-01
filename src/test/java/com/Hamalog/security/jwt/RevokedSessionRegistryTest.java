package com.Hamalog.security.jwt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import com.Hamalog.repository.security.LoginHistoryRepository;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@DisplayName("종료된 세션 목록 (sid deny list)")
class RevokedSessionRegistryTest {

    @SuppressWarnings("unchecked")
    private final RedisTemplate<String, Object> redisTemplate = mock(RedisTemplate.class);
    @SuppressWarnings("unchecked")
    private final ValueOperations<String, Object> valueOperations = mock(ValueOperations.class);
    private final LoginHistoryRepository loginHistoryRepository = mock(LoginHistoryRepository.class);

    @AfterEach
    void clearSynchronization() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    @DisplayName("종료하면 메모리와 Redis 에 access token 수명 + 60초 TTL 로 기록하고 바로 막는다")
    void revokeWritesWithAccessTokenTtl() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        RevokedSessionRegistry registry = new RevokedSessionRegistry(redisTemplate, loginHistoryRepository, 1_800_000L);

        registry.revokeAfterCommit(List.of("sid-1"));

        verify(valueOperations).set("session_revoked:sid-1", "1", 1_860L, TimeUnit.SECONDS);
        assertThat(registry.isRevoked("sid-1")).isTrue();
        // 메모리에서 바로 걸러 Redis 를 묻지 않는다
        verify(redisTemplate, never()).hasKey(anyString());
    }

    @Test
    @DisplayName("다른 인스턴스가 종료한 세션은 Redis 로 안다")
    void readsFromRedis() {
        when(redisTemplate.hasKey("session_revoked:sid-2")).thenReturn(true);
        when(redisTemplate.hasKey("session_revoked:sid-3")).thenReturn(false);
        RevokedSessionRegistry registry = new RevokedSessionRegistry(redisTemplate, loginHistoryRepository, 1_800_000L);

        assertThat(registry.isRevoked("sid-2")).isTrue();
        assertThat(registry.isRevoked("sid-3")).isFalse();
        verifyNoInteractions(loginHistoryRepository);
    }

    @Test
    @DisplayName("Redis 오류면 DB(login_history.is_active)로 판단한다")
    void fallsBackToDatabaseOnRedisError() {
        when(redisTemplate.hasKey(anyString())).thenThrow(new RedisConnectionFailureException("down"));
        when(loginHistoryRepository.existsBySessionIdAndIsActiveTrue("sid-live")).thenReturn(true);
        when(loginHistoryRepository.existsBySessionIdAndIsActiveTrue("sid-ended")).thenReturn(false);
        RevokedSessionRegistry registry = new RevokedSessionRegistry(redisTemplate, loginHistoryRepository, 1_800_000L);

        assertThat(registry.isRevoked("sid-live")).isFalse();
        assertThat(registry.isRevoked("sid-ended")).isTrue();
    }

    @Test
    @DisplayName("Redis 쓰기가 실패해도 이 인스턴스는 메모리로 막는다")
    void writeFailureStillBlocksLocally() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        doThrow(new RedisConnectionFailureException("down"))
                .when(valueOperations).set(anyString(), eq("1"), anyLong(), eq(TimeUnit.SECONDS));
        RevokedSessionRegistry registry = new RevokedSessionRegistry(redisTemplate, loginHistoryRepository, 1_800_000L);

        registry.revokeAfterCommit(List.of("sid-1"));

        assertThat(registry.isRevoked("sid-1")).isTrue();
    }

    @Test
    @DisplayName("Redis 쓰기만 막히면(noeviction OOM, 읽기는 됨) 그 뒤 TTL 동안 Redis 에 없는 sid 도 DB 로 확인한다 — 다른 인스턴스·재시작이 종료한 세션도 막힌다")
    void writeOnlyFailureVerifiesWithDatabase() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        doThrow(new org.springframework.data.redis.RedisSystemException("OOM command not allowed when used memory > 'maxmemory'",
                new RuntimeException("OOM")))
                .when(valueOperations).set(anyString(), eq("1"), anyLong(), eq(TimeUnit.SECONDS));
        when(redisTemplate.hasKey(anyString())).thenReturn(false);
        when(loginHistoryRepository.existsBySessionIdAndIsActiveTrue("sid-ended-elsewhere")).thenReturn(false);
        when(loginHistoryRepository.existsBySessionIdAndIsActiveTrue("sid-live")).thenReturn(true);
        RevokedSessionRegistry registry = new RevokedSessionRegistry(redisTemplate, loginHistoryRepository, 1_800_000L);
        assertThat(registry.isRevoked("sid-ended-elsewhere")).as("쓰기 실패 전에는 Redis 만 믿는다").isFalse();

        registry.revokeAfterCommit(List.of("sid-1"));

        assertThat(registry.isVerifyingWithDb()).isTrue();
        assertThat(registry.isRevoked("sid-1")).isTrue();
        assertThat(registry.isRevoked("sid-ended-elsewhere")).isTrue();
        assertThat(registry.isRevoked("sid-live")).isFalse();
    }

    @Test
    @DisplayName("기동할 때 Redis 쓰기를 시험해 실패하면 DB 확인 모드로 시작한다 (재시작으로 메모리 기록을 잃어도 막히는 쪽)")
    void startupProbe() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        RevokedSessionRegistry healthy = new RevokedSessionRegistry(redisTemplate, loginHistoryRepository, 1_800_000L);
        healthy.probeRedisWrite();
        assertThat(healthy.isVerifyingWithDb()).isFalse();
        verify(valueOperations).set("session_revoked:__write_probe__", "1", 5L, TimeUnit.SECONDS);

        doThrow(new org.springframework.data.redis.RedisSystemException("OOM", new RuntimeException("OOM")))
                .when(valueOperations).set(anyString(), eq("1"), anyLong(), eq(TimeUnit.SECONDS));
        RevokedSessionRegistry full = new RevokedSessionRegistry(redisTemplate, loginHistoryRepository, 1_800_000L);
        full.probeRedisWrite();
        assertThat(full.isVerifyingWithDb()).isTrue();
        new RevokedSessionRegistry(null, loginHistoryRepository, 1_800_000L).probeRedisWrite();
    }

    @Test
    @DisplayName("표식이 있으면(Redis 가 데이터를 갖고 있음) 아무것도 바꾸지 않는다 - 요청은 Redis 만 본다")
    void markerPresentKeepsRedisOnlyMode() {
        when(redisTemplate.hasKey(RevokedSessionRegistry.MARKER_KEY)).thenReturn(true);
        RevokedSessionRegistry registry = new RevokedSessionRegistry(redisTemplate, loginHistoryRepository, 1_800_000L);

        registry.checkRedisMarker();

        assertThat(registry.isVerifyingWithDb()).isFalse();
        verify(redisTemplate, never()).opsForValue();
        assertThat(registry.isRevoked("sid-unknown")).isFalse();
        verifyNoInteractions(loginHistoryRepository);
    }

    @Test
    @DisplayName("표식이 없어졌으면(Redis 가 비었음) TTL 동안 DB 확인 모드 + 표식을 TTL 없이 다시 만든다 - 다른 인스턴스·재시작 전에 끝낸 세션도 막힌다")
    void missingMarkerSwitchesToDatabaseMode() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(redisTemplate.hasKey(anyString())).thenReturn(false);
        when(loginHistoryRepository.existsBySessionIdAndIsActiveTrue("sid-ended-elsewhere")).thenReturn(false);
        when(loginHistoryRepository.existsBySessionIdAndIsActiveTrue("sid-live")).thenReturn(true);
        RevokedSessionRegistry registry = new RevokedSessionRegistry(redisTemplate, loginHistoryRepository, 1_800_000L);
        assertThat(registry.isRevoked("sid-ended-elsewhere")).as("표식 확인 전: Redis 에 없으면 살아 있다고 본다").isFalse();

        long before = System.currentTimeMillis();
        registry.checkRedisMarker();

        assertThat(registry.isVerifyingWithDb()).isTrue();
        assertThat(registry.isRevoked("sid-ended-elsewhere")).isTrue();
        assertThat(registry.isRevoked("sid-live")).isFalse();
        verify(valueOperations).setIfAbsent(eq("session_revoked:__marker__"), anyString());
        verify(valueOperations, never()).set(eq(RevokedSessionRegistry.MARKER_KEY), any(), anyLong(), any(TimeUnit.class));
        // 모드는 access token 수명 + 60초 동안
        assertThat(verifyWithDbUntil(registry)).isBetween(before + 1_860_000L, System.currentTimeMillis() + 1_860_000L);
    }

    @Test
    @DisplayName("표식이 없어진 것은 한 번만 WARN 하고, 다시 생겼다 없어지면 또 알린다")
    @ExtendWith(OutputCaptureExtension.class)
    void warnsOncePerLoss(CapturedOutput output) {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(redisTemplate.hasKey(RevokedSessionRegistry.MARKER_KEY)).thenReturn(false, false, true, false);
        RevokedSessionRegistry registry = new RevokedSessionRegistry(redisTemplate, loginHistoryRepository, 1_800_000L);

        registry.checkRedisMarker();
        registry.checkRedisMarker();
        assertThat(countOccurrences(output.getOut(), "Redis 데이터가 비었습니다")).isEqualTo(1);

        registry.checkRedisMarker();   // 표식 다시 보임
        registry.checkRedisMarker();   // 또 없어짐
        assertThat(countOccurrences(output.getOut(), "Redis 데이터가 비었습니다")).isEqualTo(2);
    }

    @Test
    @DisplayName("표식을 읽지 못해도(Redis 재시작·연결 끊김) DB 확인 모드 - 다시 붙은 Redis 가 비어 있어도 다음 확인 전부터 막힌다")
    void markerReadErrorVerifiesWithDatabase() {
        when(redisTemplate.hasKey(RevokedSessionRegistry.MARKER_KEY)).thenThrow(new RedisConnectionFailureException("down"));
        when(redisTemplate.hasKey("session_revoked:sid-ended-elsewhere")).thenReturn(false);   // 다시 붙었는데 비어 있음
        when(loginHistoryRepository.existsBySessionIdAndIsActiveTrue("sid-ended-elsewhere")).thenReturn(false);
        RevokedSessionRegistry registry = new RevokedSessionRegistry(redisTemplate, loginHistoryRepository, 1_800_000L);

        registry.checkRedisMarker();

        assertThat(registry.isVerifyingWithDb()).isTrue();
        assertThat(registry.isRevoked("sid-ended-elsewhere")).isTrue();
        verify(redisTemplate, never()).opsForValue();
    }

    @Test
    @DisplayName("표식을 다시 만들지 못해도(noeviction OOM) DB 확인 모드는 켜진다")
    void markerRecreateFailureStillVerifiesWithDatabase() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(redisTemplate.hasKey(anyString())).thenReturn(false);
        when(valueOperations.setIfAbsent(anyString(), any()))
                .thenThrow(new org.springframework.data.redis.RedisSystemException("OOM", new RuntimeException("OOM")));
        RevokedSessionRegistry registry = new RevokedSessionRegistry(redisTemplate, loginHistoryRepository, 1_800_000L);

        registry.checkRedisMarker();

        assertThat(registry.isVerifyingWithDb()).isTrue();
    }

    @Test
    @DisplayName("요청마다 하는 검사는 표식을 보지 않는다 (평소 비용 그대로: 종료 기록 EXISTS 1번)")
    void requestPathDoesNotReadMarker() {
        when(redisTemplate.hasKey("session_revoked:sid-1")).thenReturn(false);
        RevokedSessionRegistry registry = new RevokedSessionRegistry(redisTemplate, loginHistoryRepository, 1_800_000L);

        registry.isRevoked("sid-1");

        verify(redisTemplate).hasKey("session_revoked:sid-1");
        verify(redisTemplate, never()).hasKey(RevokedSessionRegistry.MARKER_KEY);
    }

    @Test
    @DisplayName("기동할 때(요청을 받기 전) 쓰기 시험과 표식 확인을 한다")
    void startupRunsProbeAndMarkerCheck() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(redisTemplate.hasKey(RevokedSessionRegistry.MARKER_KEY)).thenReturn(false);
        RevokedSessionRegistry registry = new RevokedSessionRegistry(redisTemplate, loginHistoryRepository, 1_800_000L);

        registry.afterSingletonsInstantiated();

        verify(valueOperations).set("session_revoked:__write_probe__", "1", 5L, TimeUnit.SECONDS);
        verify(valueOperations).setIfAbsent(eq(RevokedSessionRegistry.MARKER_KEY), anyString());
        assertThat(registry.isVerifyingWithDb()).isTrue();
        new RevokedSessionRegistry(null, loginHistoryRepository, 1_800_000L).afterSingletonsInstantiated();
    }

    private static long verifyWithDbUntil(RevokedSessionRegistry registry) {
        Object until = org.springframework.test.util.ReflectionTestUtils.getField(registry, "verifyWithDbUntil");
        return ((java.util.concurrent.atomic.AtomicLong) until).get();
    }

    private static int countOccurrences(String text, String needle) {
        int count = 0;
        for (int i = text.indexOf(needle); i >= 0; i = text.indexOf(needle, i + needle.length())) {
            count++;
        }
        return count;
    }

    @Test
    @DisplayName("트랜잭션 안이면 커밋 후에만 기록한다 (롤백되면 막지 않음)")
    void revokesOnlyAfterCommit() {
        RevokedSessionRegistry registry = new RevokedSessionRegistry(null, loginHistoryRepository, 1_800_000L);
        TransactionSynchronizationManager.initSynchronization();

        registry.revokeAfterCommit(List.of("sid-1"));
        assertThat(registry.isRevoked("sid-1")).isFalse();

        TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);
        assertThat(registry.isRevoked("sid-1")).isTrue();
    }

    @Test
    @DisplayName("Redis 가 없는 환경(로컬)은 메모리만, sid 가 없으면 false")
    void withoutRedis() {
        RevokedSessionRegistry registry = new RevokedSessionRegistry(null, loginHistoryRepository, 1_800_000L);

        assertThat(registry.isRevoked(null)).isFalse();
        assertThat(registry.isRevoked("sid-unknown")).isFalse();
        verifyNoInteractions(loginHistoryRepository);
    }
}

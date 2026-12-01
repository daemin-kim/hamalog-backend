package com.Hamalog.security.jwt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.Hamalog.repository.security.LoginHistoryRepository;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.mock.env.MockEnvironment;

/**
 * Redis 가 비었을 때(서버 재구성·영속성 없는 재시작·FLUSHDB) 로그아웃한 access token 이 다시 통하지 않는지 -
 * 토큰 차단 목록(TokenBlacklistService)·세션 종료 기록(RevokedSessionRegistry)이 둘 다 사라져도 표식 확인 뒤 DB 로 막힌다.
 * Redis 는 키-값 맵으로 흉내 낸다 (실제 Redis·MySQL 은 mysqlTest 의 AuthSecurityVerificationTest).
 */
@DisplayName("Redis 가 비어도 로그아웃한 토큰은 다시 통하지 않는다 (차단 목록·종료 기록 유실)")
class EmptiedRedisRevocationTest {

    private static final long ACCESS_TOKEN_MS = 1_800_000L;
    private static final String SECRET = "ZW1wdGllZC1yZWRpcy10ZXN0LWp3dC1zZWNyZXQtMzI=";

    private final Map<String, Object> redisData = new ConcurrentHashMap<>();
    private final LoginHistoryRepository loginHistory = mock(LoginHistoryRepository.class);

    @SuppressWarnings("unchecked")
    private RedisTemplate<String, Object> fakeRedis() {
        RedisTemplate<String, Object> redis = mock(RedisTemplate.class);
        ValueOperations<String, Object> ops = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(ops);
        when(redis.hasKey(anyString())).thenAnswer(inv -> redisData.containsKey(inv.<String>getArgument(0)));
        when(ops.get(anyString())).thenAnswer(inv -> redisData.get(inv.<String>getArgument(0)));
        doAnswer(inv -> redisData.put(inv.getArgument(0), inv.getArgument(1)))
                .when(ops).set(anyString(), any(), any(Duration.class));
        when(ops.setIfAbsent(anyString(), any()))
                .thenAnswer(inv -> redisData.putIfAbsent(inv.getArgument(0), inv.getArgument(1)) == null);
        return redis;
    }

    /** 인스턴스 하나 (메모리 기록은 인스턴스마다 따로) */
    private record Instance(JwtTokenProvider jwt, TokenBlacklistService blacklist, RevokedSessionRegistry sessions) {
    }

    private Instance startInstance(RedisTemplate<String, Object> redis) {
        TokenBlacklistService blacklist = new TokenBlacklistService(redis, null);
        RevokedSessionRegistry sessions = new RevokedSessionRegistry(redis, loginHistory, ACCESS_TOKEN_MS);
        MockEnvironment environment = new MockEnvironment();
        environment.setActiveProfiles("test");
        JwtTokenProvider jwt = new JwtTokenProvider(SECRET, ACCESS_TOKEN_MS, "hamalog", blacklist, sessions, environment);
        jwt.init();
        sessions.afterSingletonsInstantiated();
        return new Instance(jwt, blacklist, sessions);
    }

    @Test
    @DisplayName("다른 인스턴스(또는 재시작 전)가 로그아웃시킨 토큰: Redis 가 비면 표식 확인 전엔 통하고, 확인 뒤엔 DB 로 막힌다. 살아 있는 세션은 그대로")
    void loggedOutTokenStaysRejectedAfterRedisIsEmptied() {
        RedisTemplate<String, Object> redis = fakeRedis();
        // 오래전에 만든 표식이 있는 평소 상태 - 두 인스턴스 모두 Redis 만 믿는다
        // (표식을 방금 다시 만든 Redis 에 뜬 인스턴스는 DB 확인 모드로 시작한다 - RevokedSessionRegistryTest)
        redisData.put(RevokedSessionRegistry.MARKER_KEY, "2026-01-01T00:00:00Z 00000000-0000-0000-0000-000000000001");
        Instance a = startInstance(redis);
        Instance b = startInstance(redis);
        assertThat(a.sessions().isVerifyingWithDb()).isFalse();
        assertThat(b.sessions().isVerifyingWithDb()).isFalse();

        String outToken = a.jwt().createAccessToken("out@hamalog.test", 1L, "sid-out");
        String liveToken = a.jwt().createAccessToken("live@hamalog.test", 2L, "sid-live");
        when(loginHistory.existsBySessionIdAndIsActiveTrue("sid-live")).thenReturn(true);

        // a 에서 로그아웃 (AuthenticationService.logoutUser 와 같은 기록): 차단 목록 + 세션 종료(DB 는 is_active = false)
        a.blacklist().blacklistToken(outToken);
        a.sessions().revokeAfterCommit(List.of("sid-out"));
        when(loginHistory.existsBySessionIdAndIsActiveTrue("sid-out")).thenReturn(false);
        assertThat(redisData).containsKeys("jwt_blacklist:" + outToken, "session_revoked:sid-out");
        assertThat(b.jwt().validateToken(outToken)).as("b 는 Redis 기록으로 막는다").isFalse();
        assertThat(b.jwt().validateToken(liveToken)).isTrue();

        redisData.clear();   // FLUSHDB
        assertThat(b.jwt().validateToken(outToken))
                .as("표식 확인 전: 차단 목록·종료 기록이 모두 사라져 다시 통한다 (복구 훈련에서 재현한 구멍)").isTrue();

        b.sessions().checkRedisMarker();

        assertThat(b.sessions().isVerifyingWithDb()).isTrue();
        assertThat(b.blacklist().isTokenBlacklisted(outToken)).as("차단 목록은 여전히 비어 있다").isFalse();
        assertThat(b.jwt().validateToken(outToken)).as("DB 의 세션 종료로 막힌다").isFalse();
        assertThat(b.jwt().validateToken(liveToken)).isTrue();
        assertThat(redisData).containsKey(RevokedSessionRegistry.MARKER_KEY);

        // 비운 뒤 새로 뜬 인스턴스(서버 재구성)도 기동하자마자 DB 로 확인한다
        redisData.clear();
        Instance restarted = startInstance(redis);
        assertThat(restarted.jwt().validateToken(outToken)).isFalse();
        assertThat(restarted.jwt().validateToken(liveToken)).isTrue();
    }
}

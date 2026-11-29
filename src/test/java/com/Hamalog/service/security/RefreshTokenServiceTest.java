package com.Hamalog.service.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.*;

import com.Hamalog.domain.member.Member;
import com.Hamalog.domain.security.RefreshToken;
import com.Hamalog.repository.security.RefreshTokenRepository;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.test.util.ReflectionTestUtils;

@DisplayName("Refresh Token Service Tests")
class RefreshTokenServiceTest {

    private RefreshTokenService service;

    @Mock
    private RefreshTokenRepository repository;

    private Member member;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        service = new RefreshTokenService(repository);
        ReflectionTestUtils.setField(service, "refreshTokenExpiryMs", 604800000L);
        member = Member.builder().memberId(1L).loginId("test@example.com").build();
        when(repository.save(any(RefreshToken.class))).thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    @DisplayName("세션에 RefreshToken 발급 - 같은 회원의 다른 세션 토큰은 건드리지 않는다")
    void createRefreshToken_KeepsOtherSessions() {
        LocalDateTime now = LocalDateTime.now();

        RefreshToken token = service.createRefreshToken(member, "sid-1", now);

        assertThat(token.getSessionId()).isEqualTo("sid-1");
        assertThat(token.getTokenValue()).hasSize(64);
        assertThat(token.getExpiresAt()).isEqualTo(now.plusDays(7));
        assertThat(token.isRevoked()).isFalse();
        // 예전에는 여기서 회원의 모든 토큰을 폐기해 다른 기기가 로그아웃됐다
        verify(repository, never()).revokeBySessionIds(anyCollection(), any());
        verify(repository, never()).revokeByIds(anyCollection(), any());
    }

    @Test
    @DisplayName("로테이션 폐기는 compare-and-set: 이미 폐기됐으면 false")
    void revokeForRotation_CompareAndSet() {
        RefreshToken token = RefreshToken.builder().id(5L).member(member).tokenValue("t").build();
        LocalDateTime now = LocalDateTime.now();
        when(repository.revokeIfActive(5L, now)).thenReturn(1, 0);

        assertThat(service.revokeForRotation(token, now)).isTrue();
        assertThat(service.revokeForRotation(token, now)).isFalse();
    }

    @Test
    @DisplayName("세션 단위 폐기 - 빈 목록이면 쿼리하지 않는다")
    void revokeBySessionIds() {
        LocalDateTime now = LocalDateTime.now();
        when(repository.revokeBySessionIds(List.of("sid-1"), now)).thenReturn(2);

        assertThat(service.revokeBySessionIds(List.of("sid-1"), now)).isEqualTo(2);
        assertThat(service.revokeBySessionIds(List.of(), now)).isZero();
        verify(repository, times(1)).revokeBySessionIds(anyCollection(), any());
    }

    @Test
    @DisplayName("세션 없는 예전 토큰은 PK 로 폐기한다 (회원 단위 UPDATE 없음)")
    void revokeLegacyTokens() {
        LocalDateTime now = LocalDateTime.now();
        when(repository.findActiveLegacyTokenIds(1L)).thenReturn(List.of(10L, 11L));
        when(repository.revokeByIds(List.of(10L, 11L), now)).thenReturn(2);

        assertThat(service.revokeLegacyTokens(1L, now)).isEqualTo(2);

        when(repository.findActiveLegacyTokenIds(2L)).thenReturn(List.of());
        assertThat(service.revokeLegacyTokens(2L, now)).isZero();
        verify(repository, times(1)).revokeByIds(anyList(), any());
    }

    @Test
    @DisplayName("재사용 기록")
    void recordReuse() {
        RefreshToken token = RefreshToken.builder().id(5L).member(member).tokenValue("t").revoked(true).build();

        service.recordReuse(token, "1.2.3.4 | UA");

        assertThat(token.isReuseDetected()).isTrue();
        assertThat(token.getReuseCount()).isEqualTo(1L);
        assertThat(token.getReuseClientFingerprint()).isEqualTo("1.2.3.4 | UA");
    }

    @Test
    @DisplayName("만료 토큰 정리")
    void cleanupExpiredTokens() {
        service.cleanupExpiredTokens();
        verify(repository).deleteExpiredTokens(any(LocalDateTime.class));
    }
}

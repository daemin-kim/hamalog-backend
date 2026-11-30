package com.Hamalog.service.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import com.Hamalog.domain.member.Member;
import com.Hamalog.domain.security.LoginHistory;
import com.Hamalog.domain.security.LoginHistory.LoginStatus;
import com.Hamalog.domain.security.RefreshToken;
import com.Hamalog.dto.auth.response.ActiveSessionsResponse;
import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.repository.security.LoginHistoryRepository;
import com.Hamalog.security.LoginClient;
import com.Hamalog.security.jwt.RevokedSessionRegistry;
import com.Hamalog.service.auth.LoginSessionService.IssuedSession;
import com.Hamalog.service.auth.LoginSessionService.RotatedSession;
import com.Hamalog.service.security.RefreshTokenService;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("로그인 세션 서비스 테스트")
class LoginSessionServiceTest {

    private static final LoginClient APP_CLIENT =
            new LoginClient("10.0.0.1", "Hamalog/1 CFNetwork/1494.0.7 Darwin/23.4.0", "hamalog-app/1.0 (iOS)");

    @Mock
    private LoginHistoryRepository loginHistoryRepository;

    @Mock
    private RefreshTokenService refreshTokenService;

    @Mock
    private RevokedSessionRegistry revokedSessionRegistry;

    private LoginSessionService service;
    private Member member;

    @BeforeEach
    void setUp() {
        service = new LoginSessionService(loginHistoryRepository, refreshTokenService, revokedSessionRegistry,
                new RefreshRotationReplayCache(10), 1_800_000L, 10);
        member = Member.builder().memberId(1L).loginId("test@example.com").build();
        lenient().when(refreshTokenService.expiresAtFrom(any())).thenAnswer(inv -> ((LocalDateTime) inv.getArgument(0)).plusDays(7));
        lenient().when(refreshTokenService.createRefreshToken(eq(member), any(), any())).thenAnswer(inv ->
                new com.Hamalog.service.security.RefreshTokenService.IssuedRefreshToken("new-token",
                        RefreshToken.builder().id(99L).member(member).sessionId(inv.getArgument(1)).tokenHash("new-hash")
                                .createdAt(inv.getArgument(2)).expiresAt(((LocalDateTime) inv.getArgument(2)).plusDays(7))
                                .rotatedAt(inv.getArgument(2)).build()));
    }

    private RefreshToken liveToken(String sessionId) {
        return RefreshToken.builder().id(5L).member(member).sessionId(sessionId).tokenHash("old-hash")
                .createdAt(LocalDateTime.now()).expiresAt(LocalDateTime.now().plusDays(7)).rotatedAt(LocalDateTime.now())
                .build();
    }

    private LoginHistory sessionRow(String sessionId, LocalDateTime loginTime) {
        return LoginHistory.builder().member(member).ipAddress("10.0.0.1").userAgent("okhttp/4.9.2")
                .deviceName("Android · 하마로그 앱").loginStatus(LoginStatus.SUCCESS).sessionId(sessionId)
                .loginTime(loginTime).expiresAt(loginTime.plusDays(7)).build();
    }

    @Nested
    @DisplayName("세션 시작")
    class StartSession {

        @Test
        @DisplayName("로그인마다 새 sid 로 login_history 행과 refresh token 을 만든다 (기기 이름 포함)")
        void startSessionWithRefreshToken() {
            IssuedSession issued = service.startSession(member, APP_CLIENT, true);

            assertThat(issued.sessionId()).isNotBlank();
            assertThat(issued.refreshToken().sessionId()).isEqualTo(issued.sessionId());

            ArgumentCaptor<LoginHistory> row = ArgumentCaptor.forClass(LoginHistory.class);
            verify(loginHistoryRepository).save(row.capture());
            assertThat(row.getValue().getSessionId()).isEqualTo(issued.sessionId());
            assertThat(row.getValue().getIsActive()).isTrue();
            assertThat(row.getValue().getDeviceName()).isEqualTo("iPhone · 하마로그 앱");
            assertThat(row.getValue().getExpiresAt()).isAfter(LocalDateTime.now().plusDays(6));
        }

        @Test
        @DisplayName("웹 쿠키 로그인은 refresh token 없이 access token 수명만큼 사는 세션")
        void startWebSession() {
            IssuedSession issued = service.startSession(member, LoginClient.UNKNOWN, false);

            assertThat(issued.refreshToken()).isNull();
            ArgumentCaptor<LoginHistory> row = ArgumentCaptor.forClass(LoginHistory.class);
            verify(loginHistoryRepository).save(row.capture());
            assertThat(row.getValue().getExpiresAt()).isBefore(LocalDateTime.now().plusMinutes(31));
            verify(refreshTokenService, never()).createRefreshToken(any(), any(), any());
        }
    }

    @Nested
    @DisplayName("RefreshToken 로테이션")
    class Rotate {

        @Test
        @DisplayName("사용한 토큰만 폐기하고 같은 sid 로 새 토큰 — 다른 세션은 건드리지 않는다")
        void rotateKeepsSessionId() {
            RefreshToken token = liveToken("sid-A");
            LoginHistory session = sessionRow("sid-A", LocalDateTime.now().minusHours(1));
            when(refreshTokenService.findByTokenValue("old-token")).thenReturn(Optional.of(token));
            when(loginHistoryRepository.findBySessionId("sid-A")).thenReturn(Optional.of(session));
            when(refreshTokenService.revokeForRotation(eq(token), any())).thenReturn(true);

            RotatedSession rotated = service.rotate("old-token", APP_CLIENT);

            assertThat(rotated.sessionId()).isEqualTo("sid-A");
            assertThat(rotated.refreshToken().sessionId()).isEqualTo("sid-A");
            assertThat(session.getLastActiveAt()).isAfter(LocalDateTime.now().minusMinutes(1));
            verify(refreshTokenService, never()).revokeBySessionIds(anyCollection(), any());
            verifyNoInteractions(revokedSessionRegistry);
        }

        @Test
        @DisplayName("탈퇴 유예 중인 회원의 refresh 는 403 ACCOUNT_DELETION_SCHEDULED(복구 토큰 없음), 그 세션은 끝낸다")
        void deletionScheduledMemberCannotRefresh() {
            member.scheduleDeletion(LocalDateTime.of(2026, 11, 29, 9, 0), 30);
            RefreshToken token = liveToken("sid-A");
            when(refreshTokenService.findByTokenValue("old-token")).thenReturn(Optional.of(token));

            assertThatThrownBy(() -> service.rotate("old-token", APP_CLIENT))
                    .isInstanceOfSatisfying(com.Hamalog.exception.member.AccountDeletionScheduledException.class, e -> {
                        assertThat(e.getDetails()).containsEntry("deletionDueAt", "2026-12-29T09:00:00");
                        assertThat(e.getDetails()).doesNotContainKey("restoreToken");
                    });
            verify(refreshTokenService).revokeBySessionIds(eq(List.of("sid-A")), any());
            verify(revokedSessionRegistry).revokeAfterCommit(List.of("sid-A"));
            verify(refreshTokenService, never()).createRefreshToken(any(), any(), any());
        }

        @Test
        @DisplayName("동시 갱신에서 compare-and-set 에 지면 401 REFRESH_TOKEN_REVOKED, 세션은 유지")
        void lostRaceIsRejectedWithoutEndingSession() {
            RefreshToken token = liveToken("sid-A");
            when(refreshTokenService.findByTokenValue("old-token")).thenReturn(Optional.of(token));
            when(loginHistoryRepository.findBySessionId("sid-A"))
                    .thenReturn(Optional.of(sessionRow("sid-A", LocalDateTime.now())));
            when(refreshTokenService.revokeForRotation(eq(token), any())).thenReturn(false);

            assertThatThrownBy(() -> service.rotate("old-token", APP_CLIENT))
                    .isInstanceOf(CustomException.class)
                    .hasMessage(ErrorCode.REFRESH_TOKEN_REVOKED.getMessage());
            verify(refreshTokenService, never()).createRefreshToken(any(), any(), any());
            verify(loginHistoryRepository, never()).deactivateSessions(anyCollection(), any());
        }

        /** old-token 으로 한 번 로테이션해 둔다 (새 토큰 new-token, 같은 sid-A). 로테이션된 옛 토큰을 돌려준다 */
        private RefreshToken rotateOnce(LoginClient client) {
            RefreshToken token = liveToken("sid-A");
            when(refreshTokenService.findByTokenValue("old-token")).thenReturn(Optional.of(token));
            when(loginHistoryRepository.findBySessionId("sid-A"))
                    .thenReturn(Optional.of(sessionRow("sid-A", LocalDateTime.now().minusHours(1))));
            when(refreshTokenService.revokeForRotation(eq(token), any())).thenAnswer(inv -> {
                token.setRevoked(true);
                token.setRevokedAt(inv.getArgument(1));
                return true;
            });
            assertThat(service.rotate("old-token", client).refreshToken().value()).isEqualTo("new-token");
            return token;
        }

        @Test
        @DisplayName("유예(10초) 안에 같은 클라이언트가 옛 토큰을 다시 보내면 이미 발급한 새 토큰을 그대로 준다 (멱등)")
        void sameClientRetryWithinGraceGetsSamePair() {
            rotateOnce(APP_CLIENT);
            RefreshToken successor = RefreshToken.builder().id(99L).member(member).sessionId("sid-A").tokenHash("new-hash")
                    .createdAt(LocalDateTime.now()).expiresAt(LocalDateTime.now().plusDays(7)).rotatedAt(LocalDateTime.now())
                    .build();
            when(refreshTokenService.findByTokenValue("new-token")).thenReturn(Optional.of(successor));

            RotatedSession replay = service.rotate("old-token", APP_CLIENT);

            assertThat(replay.sessionId()).isEqualTo("sid-A");
            assertThat(replay.refreshToken().value()).isEqualTo("new-token");
            verify(refreshTokenService, times(1)).createRefreshToken(any(), any(), any());
            verify(refreshTokenService, never()).recordReuse(any(), any());
            verify(loginHistoryRepository, never()).deactivateSessions(anyCollection(), any());
        }

        @Test
        @DisplayName("유예 안이라도 다른 클라이언트(IP·User-Agent 다름)가 옛 토큰을 보내면 탈취 의심 → 세션 종료")
        void otherClientWithinGraceEndsSession() {
            RefreshToken token = rotateOnce(APP_CLIENT);
            LoginClient attacker = new LoginClient("198.51.100.9", "curl/8.4.0", null);

            assertThatThrownBy(() -> service.rotate("old-token", attacker))
                    .hasMessage(ErrorCode.REFRESH_TOKEN_REVOKED.getMessage());
            verify(refreshTokenService).recordReuse(eq(token), any());
            verify(loginHistoryRepository).deactivateSessions(eq(List.of("sid-A")), any());
            verify(revokedSessionRegistry).revokeAfterCommit(List.of("sid-A"));
        }

        @Test
        @DisplayName("같은 클라이언트라도 새 토큰을 이미 쓸 수 없으면(그 사이 로그아웃·다시 로테이션) 401, 세션은 그대로")
        void retryAfterSuccessorRevokedIsRejected() {
            rotateOnce(APP_CLIENT);
            RefreshToken successor = RefreshToken.builder().id(99L).member(member).sessionId("sid-A").tokenHash("new-hash")
                    .createdAt(LocalDateTime.now()).expiresAt(LocalDateTime.now().plusDays(7)).rotatedAt(LocalDateTime.now())
                    .revoked(true).build();
            when(refreshTokenService.findByTokenValue("new-token")).thenReturn(Optional.of(successor));

            assertThatThrownBy(() -> service.rotate("old-token", APP_CLIENT))
                    .hasMessage(ErrorCode.REFRESH_TOKEN_REVOKED.getMessage());
            verify(refreshTokenService, never()).recordReuse(any(), any());
        }

        @Test
        @DisplayName("IPv6 는 /64 가 같으면 같은 클라이언트로 본다 (주소 끝이 바뀌는 프라이버시 주소)")
        void ipv6SamePrefixIsSameClient() {
            LoginClient first = new LoginClient("2001:db8:1:2::10", "Hamalog/1", "hamalog-app/1.0 (iOS)");
            LoginClient second = new LoginClient("2001:db8:1:2:aaaa::20", "Hamalog/1", "hamalog-app/1.0 (iOS)");
            assertThat(RefreshRotationReplayCache.fingerprint(first))
                    .isEqualTo(RefreshRotationReplayCache.fingerprint(second));
            assertThat(RefreshRotationReplayCache.fingerprint(first))
                    .isNotEqualTo(RefreshRotationReplayCache.fingerprint(new LoginClient("2001:db8:1:3::10", "Hamalog/1",
                            "hamalog-app/1.0 (iOS)")));
        }

        @Test
        @DisplayName("방금(유예 10초 안) 폐기된 토큰인데 로테이션 기록이 없으면(다른 인스턴스·재시작) 경합으로 보고 세션을 끝내지 않는다")
        void reuseWithinGraceKeepsSession() {
            RefreshToken token = liveToken("sid-A");
            token.setRevoked(true);
            token.setRevokedAt(LocalDateTime.now().minusSeconds(3));
            when(refreshTokenService.findByTokenValue("old-token")).thenReturn(Optional.of(token));

            assertThatThrownBy(() -> service.rotate("old-token", APP_CLIENT))
                    .hasMessage(ErrorCode.REFRESH_TOKEN_REVOKED.getMessage());
            verify(refreshTokenService, never()).recordReuse(any(), any());
            verify(loginHistoryRepository, never()).deactivateSessions(anyCollection(), any());
        }

        @Test
        @DisplayName("오래전에 폐기된 토큰 재사용 = 탈취 의심 → 그 세션(sid 계열)만 종료")
        void staleReuseEndsOnlyThatSession() {
            RefreshToken token = liveToken("sid-A");
            token.setRevoked(true);
            token.setRevokedAt(LocalDateTime.now().minusMinutes(10));
            when(refreshTokenService.findByTokenValue("old-token")).thenReturn(Optional.of(token));

            assertThatThrownBy(() -> service.rotate("old-token", APP_CLIENT))
                    .hasMessage(ErrorCode.REFRESH_TOKEN_REVOKED.getMessage());

            verify(refreshTokenService).recordReuse(eq(token), any());
            verify(refreshTokenService).revokeBySessionIds(eq(List.of("sid-A")), any());
            verify(loginHistoryRepository).deactivateSessions(eq(List.of("sid-A")), any());
            verify(revokedSessionRegistry).revokeAfterCommit(List.of("sid-A"));
            verify(refreshTokenService, never()).revokeLegacyTokens(any(), any());
        }

        @Test
        @DisplayName("만료된 토큰은 401 REFRESH_TOKEN_EXPIRED, 없는 토큰은 401 INVALID_REFRESH_TOKEN")
        void expiredAndUnknown() {
            RefreshToken expired = liveToken("sid-A");
            expired.setExpiresAt(LocalDateTime.now().minusMinutes(1));
            when(refreshTokenService.findByTokenValue("expired")).thenReturn(Optional.of(expired));
            when(refreshTokenService.findByTokenValue("unknown")).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.rotate("expired", APP_CLIENT))
                    .hasMessage(ErrorCode.REFRESH_TOKEN_EXPIRED.getMessage());
            assertThatThrownBy(() -> service.rotate("unknown", APP_CLIENT))
                    .hasMessage(ErrorCode.INVALID_REFRESH_TOKEN.getMessage());
        }

        @Test
        @DisplayName("이미 끝난 세션의 토큰이 남아 있으면 폐기하고 401")
        void endedSessionRejected() {
            RefreshToken token = liveToken("sid-A");
            LoginHistory ended = sessionRow("sid-A", LocalDateTime.now());
            ended.deactivateSession();
            when(refreshTokenService.findByTokenValue("old-token")).thenReturn(Optional.of(token));
            when(loginHistoryRepository.findBySessionId("sid-A")).thenReturn(Optional.of(ended));

            assertThatThrownBy(() -> service.rotate("old-token", APP_CLIENT))
                    .hasMessage(ErrorCode.REFRESH_TOKEN_REVOKED.getMessage());
            verify(refreshTokenService).revokeBySessionIds(eq(List.of("sid-A")), any());
            verify(refreshTokenService, never()).revokeForRotation(any(), any());
        }

        @Test
        @DisplayName("세션 도입 전 토큰(sid 없음)은 이번 갱신에서 새 세션으로 옮긴다")
        void legacyTokenGetsSession() {
            RefreshToken legacy = liveToken(null);
            when(refreshTokenService.findByTokenValue("old-token")).thenReturn(Optional.of(legacy));
            when(refreshTokenService.revokeForRotation(eq(legacy), any())).thenReturn(true);

            RotatedSession rotated = service.rotate("old-token", APP_CLIENT);

            assertThat(rotated.sessionId()).isNotBlank();
            ArgumentCaptor<LoginHistory> row = ArgumentCaptor.forClass(LoginHistory.class);
            verify(loginHistoryRepository).save(row.capture());
            assertThat(row.getValue().getSessionId()).isEqualTo(rotated.sessionId());
        }
    }

    @Nested
    @DisplayName("refresh token 으로 로그아웃")
    class LogoutByRefreshToken {

        @Test
        @DisplayName("그 토큰의 세션을 끝낸다 (토큰 폐기 + 세션 행 비활성 + 커밋 뒤 sid 차단)")
        void endsThatSession() {
            when(refreshTokenService.findByTokenValue("rt")).thenReturn(Optional.of(liveToken("sid-A")));
            when(loginHistoryRepository.findBySessionId("sid-A"))
                    .thenReturn(Optional.of(sessionRow("sid-A", LocalDateTime.now())));

            assertThat(service.endSessionByRefreshToken("rt")).isTrue();
            verify(refreshTokenService).revokeBySessionIds(eq(List.of("sid-A")), any());
            verify(loginHistoryRepository).deactivateSessions(eq(List.of("sid-A")), any());
            verify(revokedSessionRegistry).revokeAfterCommit(List.of("sid-A"));
        }

        @Test
        @DisplayName("로테이션으로 폐기된 옛 토큰이어도 그 세션을 끝낸다, 없는 토큰은 아무것도 하지 않는다")
        void revokedTokenStillEndsSessionAndUnknownIsNoop() {
            RefreshToken old = liveToken("sid-A");
            old.setRevoked(true);
            old.setRevokedAt(LocalDateTime.now().minusDays(1));
            when(refreshTokenService.findByTokenValue("old")).thenReturn(Optional.of(old));
            when(refreshTokenService.findByTokenValue("unknown")).thenReturn(Optional.empty());

            service.endSessionByRefreshToken("old");
            assertThat(service.endSessionByRefreshToken("unknown")).isFalse();

            verify(refreshTokenService).revokeBySessionIds(eq(List.of("sid-A")), any());
            verify(revokedSessionRegistry).revokeAfterCommit(List.of("sid-A"));
        }

        @Test
        @DisplayName("세션 도입 전 토큰(sid 없음)은 그 토큰만 폐기한다")
        void legacyTokenRevokedOnly() {
            RefreshToken legacy = liveToken(null);
            when(refreshTokenService.findByTokenValue("legacy")).thenReturn(Optional.of(legacy));
            when(refreshTokenService.revokeForRotation(eq(legacy), any())).thenReturn(true);

            assertThat(service.endSessionByRefreshToken("legacy")).isTrue();
            verify(refreshTokenService, never()).revokeBySessionIds(anyCollection(), any());
            verifyNoInteractions(revokedSessionRegistry);
        }
    }

    @Nested
    @DisplayName("세션 목록·종료")
    class ListAndEnd {

        @Test
        @DisplayName("현재 세션이 맨 위, isCurrentSession 은 sid 로 판정")
        void currentSessionFirst() {
            LocalDateTime now = LocalDateTime.now();
            when(loginHistoryRepository.findLiveSessionsByMemberId(eq(1L), any())).thenReturn(List.of(
                    sessionRow("sid-new", now), sessionRow("sid-current", now.minusDays(1)), sessionRow("sid-old", now.minusDays(2))));

            ActiveSessionsResponse response = service.getActiveSessions(1L, "sid-current");

            assertThat(response.totalActiveSessions()).isEqualTo(3);
            assertThat(response.sessions()).extracting(ActiveSessionsResponse.SessionInfo::sessionId)
                    .containsExactly("sid-current", "sid-new", "sid-old");
            assertThat(response.sessions()).extracting(ActiveSessionsResponse.SessionInfo::isCurrentSession)
                    .containsExactly(true, false, false);
            assertThat(response.sessions().get(0).deviceName()).isEqualTo("Android · 하마로그 앱");
        }

        @Test
        @DisplayName("세션 하나 종료: refresh token 폐기 → login_history 비활성 → 커밋 후 sid 차단")
        void endSession() {
            when(loginHistoryRepository.findBySessionIdAndMember_MemberId("sid-B", 1L))
                    .thenReturn(Optional.of(sessionRow("sid-B", LocalDateTime.now())));

            service.endSession(1L, "sid-B");

            var order = inOrder(refreshTokenService, loginHistoryRepository, revokedSessionRegistry);
            order.verify(refreshTokenService).revokeBySessionIds(eq(List.of("sid-B")), any());
            order.verify(loginHistoryRepository).deactivateSessions(eq(List.of("sid-B")), any());
            order.verify(revokedSessionRegistry).revokeAfterCommit(List.of("sid-B"));
        }

        @Test
        @DisplayName("다른 회원의 세션이나 없는 세션은 404 SESSION_NOT_FOUND")
        void endSessionOfOtherMember() {
            when(loginHistoryRepository.findBySessionIdAndMember_MemberId("sid-X", 1L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.endSession(1L, "sid-X"))
                    .isInstanceOf(CustomException.class)
                    .hasMessage(ErrorCode.SESSION_NOT_FOUND.getMessage());
            verifyNoInteractions(revokedSessionRegistry);
        }

        @Test
        @DisplayName("이미 끝난 내 세션 종료는 아무것도 하지 않는다")
        void endAlreadyEndedSession() {
            LoginHistory ended = sessionRow("sid-B", LocalDateTime.now());
            ended.deactivateSession();
            when(loginHistoryRepository.findBySessionIdAndMember_MemberId("sid-B", 1L)).thenReturn(Optional.of(ended));

            service.endSession(1L, "sid-B");

            verify(refreshTokenService, never()).revokeBySessionIds(anyCollection(), any());
        }

        @Test
        @DisplayName("다른 기기 모두 로그아웃: 현재 세션은 제외")
        void endOtherSessions() {
            when(loginHistoryRepository.findOpenSessionIdsByMemberId(1L)).thenReturn(List.of("sid-A", "sid-current", "sid-B"));

            int ended = service.endOtherSessions(1L, "sid-current");

            assertThat(ended).isEqualTo(2);
            verify(refreshTokenService).revokeBySessionIds(eq(List.of("sid-A", "sid-B")), any());
            verify(revokedSessionRegistry).revokeAfterCommit(List.of("sid-A", "sid-B"));
            verify(refreshTokenService, never()).revokeLegacyTokens(any(), any());
        }

        @Test
        @DisplayName("비밀번호 변경 뒤: 이 기기만 남기고 끝내고, 세션 도입 전(sid 없는) 토큰도 폐기")
        void endOtherSessionsAfterCredentialChange() {
            when(loginHistoryRepository.findOpenSessionIdsByMemberId(1L)).thenReturn(List.of("sid-A", "sid-current"));

            int ended = service.endOtherSessionsAfterCredentialChange(1L, "sid-current");

            assertThat(ended).isEqualTo(1);
            verify(refreshTokenService).revokeBySessionIds(eq(List.of("sid-A")), any());
            verify(revokedSessionRegistry).revokeAfterCommit(List.of("sid-A"));
            verify(refreshTokenService).revokeLegacyTokens(eq(1L), any());
        }

        @Test
        @DisplayName("모든 세션 종료: 세션 도입 전 토큰까지 폐기")
        void endAllSessions() {
            when(loginHistoryRepository.findOpenSessionIdsByMemberId(1L)).thenReturn(List.of("sid-A", "sid-B"));

            assertThat(service.endAllSessions(1L)).isEqualTo(2);

            verify(refreshTokenService).revokeBySessionIds(eq(List.of("sid-A", "sid-B")), any());
            verify(refreshTokenService).revokeLegacyTokens(eq(1L), any());
        }

        @Test
        @DisplayName("로그아웃: 현재 세션만 종료, sid 없으면 아무것도 안 함")
        void endCurrentSession() {
            when(loginHistoryRepository.findBySessionIdAndMember_MemberId("sid-current", 1L))
                    .thenReturn(Optional.of(sessionRow("sid-current", LocalDateTime.now())));

            service.endCurrentSession(1L, "sid-current");
            service.endCurrentSession(1L, null);

            verify(refreshTokenService, times(1)).revokeBySessionIds(eq(List.of("sid-current")), any());
        }
    }
}

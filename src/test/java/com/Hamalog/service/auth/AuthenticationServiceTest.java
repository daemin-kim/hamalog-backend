package com.Hamalog.service.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.*;

import com.Hamalog.domain.member.Member;
import com.Hamalog.domain.security.RefreshToken;
import com.Hamalog.dto.auth.response.LoginResponse;
import com.Hamalog.dto.auth.response.TokenRefreshResponse;
import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.repository.member.MemberRepository;
import com.Hamalog.security.LoginClient;
import com.Hamalog.security.SecurityContextUtils;
import com.Hamalog.security.jwt.JwtTokenProvider;
import com.Hamalog.security.jwt.TokenBlacklistService;
import com.Hamalog.service.common.TestTransactions;
import com.Hamalog.service.common.TransactionRunner;
import com.Hamalog.service.security.LoginAttemptService.AttemptKey;
import com.Hamalog.service.security.RefreshTokenService.IssuedRefreshToken;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import java.time.LocalDateTime;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;

@ExtendWith(MockitoExtension.class)
@DisplayName("AuthenticationService 테스트")
class AuthenticationServiceTest {

    @Mock
    private MemberRepository memberRepository;

    @Mock
    private JwtTokenProvider jwtTokenProvider;

    @Mock
    private TokenBlacklistService tokenBlacklistService;

    @Mock
    private LoginSessionService loginSessionService;

    @Mock
    private LoginHistoryService loginHistoryService;

    @Mock
    private AuthenticationManager authenticationManager;

    @Mock
    private Authentication authentication;

    @Mock
    private MemberConsentService memberConsentService;

    @Mock
    private SecurityContextUtils securityContextUtils;

    @Mock
    private AccountRestoreTokenStore accountRestoreTokenStore;

    @Mock
    private com.Hamalog.service.security.LoginAttemptService loginAttemptService;

    @Spy
    private TransactionRunner transactionRunner = TestTransactions.runner();

    @InjectMocks
    private AuthenticationService authenticationService;

    private static final String SID = "session-1";
    private static final LoginClient CLIENT = new LoginClient("127.0.0.1", "Mozilla/5.0", null);

    private Member testMember;
    private RefreshToken testRefreshToken;

    @BeforeEach
    void setUp() {
        testMember = Member.builder()
            .memberId(1L)
            .loginId("test@example.com")
            .password("encodedPassword")
            .name("테스트유저")
            .build();

        testRefreshToken = RefreshToken.builder()
            .id(1L)
            .member(testMember)
            .sessionId(SID)
            .tokenHash("refresh-token-value")
            .createdAt(LocalDateTime.now())
            .expiresAt(LocalDateTime.now().plusDays(7))
            .rotatedAt(LocalDateTime.now())
            .build();

        lenient().when(securityContextUtils.currentLoginClient()).thenReturn(CLIENT);
    }

    @Nested
    @DisplayName("탈퇴 유예 중 로그인 (403 ACCOUNT_DELETION_SCHEDULED)")
    class DeletionScheduledLoginTest {

        private Member scheduledMember() {
            Member member = Member.builder().memberId(1L).loginId("test@example.com").password("encoded")
                    .nickName("하마").build();
            member.scheduleDeletion(LocalDateTime.of(2026, 11, 29, 10, 0, 0, 123_000_000), 30);
            return member;
        }

        @Test
        @DisplayName("이메일: 비밀번호가 맞으면(DisabledException) 세션 없이 복구 토큰을 담은 403")
        void emailLoginWithCorrectPassword() {
            Member member = scheduledMember();
            given(authenticationManager.authenticate(any(UsernamePasswordAuthenticationToken.class)))
                    .willThrow(new org.springframework.security.authentication.DisabledException("disabled"));
            given(memberRepository.findByLoginId("test@example.com")).willReturn(Optional.of(member));
            given(accountRestoreTokenStore.issue(1L)).willReturn("restore-token");

            assertThatThrownBy(() -> authenticationService.authenticateAndGenerateToken("test@example.com", "pw"))
                    .isInstanceOfSatisfying(com.Hamalog.exception.member.AccountDeletionScheduledException.class, e -> {
                        assertThat(e.getStatus()).isEqualTo(org.springframework.http.HttpStatus.FORBIDDEN);
                        assertThat(e.getErrorCode()).isEqualTo(ErrorCode.ACCOUNT_DELETION_SCHEDULED);
                        assertThat(e.getDetails())
                                .containsEntry("deletionDueAt", "2026-12-29T10:00:00")
                                .containsEntry("restoreToken", "restore-token")
                                .containsEntry("restoreTokenExpiresIn", 300L);
                    });
            verify(loginSessionService, never()).startSession(any(), any(), anyBoolean());
            verify(loginHistoryService, never()).recordLoginFailure(any(), any(), any());
        }

        @Test
        @DisplayName("카카오·Apple: issueLoginTokens 에 온 탈퇴 예약 회원은 세션 없이 403 + 복구 토큰")
        void socialLogin() {
            Member member = scheduledMember();
            given(accountRestoreTokenStore.issue(1L)).willReturn("restore-token");

            assertThatThrownBy(() -> authenticationService.issueLoginTokens(member))
                    .isInstanceOf(com.Hamalog.exception.member.AccountDeletionScheduledException.class)
                    .hasFieldOrPropertyWithValue("errorCode", ErrorCode.ACCOUNT_DELETION_SCHEDULED);
            verify(loginSessionService, never()).startSession(any(), any(), anyBoolean());
            verify(jwtTokenProvider, never()).createAccessToken(any(), any(), any());
        }
    }

    @Nested
    @DisplayName("계정별 로그인 실패 잠금")
    class LoginLockoutTest {

        /** 가입되지 않은 로그인 ID 의 시도 키 */
        private final AttemptKey unknownKey = AttemptKey.loginForUnknownId("test@example.com");

        @Test
        @DisplayName("잠긴 로그인 ID 는 비밀번호를 확인하지 않고 429")
        void lockedLoginIdSkipsPasswordCheck() {
            org.mockito.Mockito.doThrow(new com.Hamalog.exception.DetailedCustomException(ErrorCode.LOGIN_TEMPORARILY_LOCKED))
                    .when(loginAttemptService).reserveAttempt(unknownKey);

            assertThatThrownBy(() -> authenticationService.authenticateAndGenerateToken("test@example.com", "pw"))
                    .hasFieldOrPropertyWithValue("errorCode", ErrorCode.LOGIN_TEMPORARILY_LOCKED);
            verifyNoInteractions(authenticationManager);
        }

        @Test
        @DisplayName("비밀번호 확인 전에 시도를 예약하고, 틀리면 그 시도 번호로 실패를 기록한다")
        void countsFailuresAndResetsOnSuccess() {
            given(loginAttemptService.reserveAttempt(unknownKey)).willReturn(7L);
            given(authenticationManager.authenticate(any(UsernamePasswordAuthenticationToken.class)))
                    .willThrow(new org.springframework.security.authentication.BadCredentialsException("bad"));

            assertThatThrownBy(() -> authenticationService.authenticateAndGenerateToken("test@example.com", "wrong"))
                    .isInstanceOf(org.springframework.security.authentication.BadCredentialsException.class);
            org.mockito.InOrder order = inOrder(loginAttemptService, authenticationManager);
            order.verify(loginAttemptService).reserveAttempt(unknownKey);
            order.verify(authenticationManager).authenticate(any(UsernamePasswordAuthenticationToken.class));
            order.verify(loginAttemptService).recordFailure(unknownKey, 7L);
            verify(loginAttemptService, never()).recordSuccess(any());
        }

        @Test
        @DisplayName("DB 가 로그인 ID 로 회원을 찾으면 회원 ID 키로 센다 (콜레이션이 같다고 보는 변형 ID 도 같은 횟수)")
        void existingMemberIsCountedByMemberId() {
            AttemptKey memberKey = AttemptKey.loginForMember(1L);
            given(memberRepository.findMemberIdByLoginId("test@example.com")).willReturn(Optional.of(1L));
            given(loginAttemptService.reserveAttempt(memberKey)).willReturn(3L);
            given(authenticationManager.authenticate(any(UsernamePasswordAuthenticationToken.class)))
                    .willThrow(new org.springframework.security.authentication.BadCredentialsException("bad"));

            assertThatThrownBy(() -> authenticationService.authenticateAndGenerateToken("test@example.com", "wrong"))
                    .isInstanceOf(org.springframework.security.authentication.BadCredentialsException.class);
            verify(loginAttemptService).recordFailure(memberKey, 3L);
            verify(loginAttemptService, never()).reserveAttempt(unknownKey);
        }
    }

    @Nested
    @DisplayName("로그인 테스트")
    class AuthenticateAndGenerateTokenTest {

        @Test
        @DisplayName("로그인 성공 - 새 세션을 만들고 sid 가 담긴 JWT 와 그 세션의 RefreshToken 이 반환된다")
        void authenticateAndGenerateToken_Success() {
            // given
            String loginId = "test@example.com";
            String password = "password123";
            String expectedToken = "jwt-access-token";

            given(authenticationManager.authenticate(any(UsernamePasswordAuthenticationToken.class)))
                .willReturn(authentication);
            given(authentication.getName()).willReturn(loginId);
            given(memberRepository.findByLoginId(loginId))
                .willReturn(Optional.of(testMember));
            given(loginSessionService.startSession(testMember, CLIENT, true))
                .willReturn(new LoginSessionService.IssuedSession(SID, new IssuedRefreshToken("refresh-token-value", testRefreshToken)));
            given(jwtTokenProvider.getAccessTokenValiditySeconds()).willReturn(1800L);
            given(jwtTokenProvider.createAccessToken(loginId, testMember.getMemberId(), SID))
                .willReturn(expectedToken);

            // when
            LoginResponse response = authenticationService.authenticateAndGenerateToken(loginId, password);

            // then
            assertThat(response.token()).isEqualTo(expectedToken);
            assertThat(response.refreshToken()).isEqualTo("refresh-token-value");
            assertThat(response.expiresIn()).isEqualTo(1800L);

            verify(authenticationManager).authenticate(any(UsernamePasswordAuthenticationToken.class));
            verify(loginSessionService).startSession(testMember, CLIENT, true);
            verify(loginHistoryService, never()).recordLoginFailure(anyString(), any(), anyString());
        }

        @Test
        @DisplayName("로그인 실패 - 잘못된 인증 정보면 실패 기록을 남기고 예외 발생")
        void authenticateAndGenerateToken_BadCredentials_ThrowsException() {
            // given
            String loginId = "test@example.com";
            String password = "wrongPassword";

            given(authenticationManager.authenticate(any(UsernamePasswordAuthenticationToken.class)))
                .willThrow(new BadCredentialsException("Bad credentials"));

            // when & then
            assertThatThrownBy(() -> authenticationService.authenticateAndGenerateToken(loginId, password))
                .isInstanceOf(BadCredentialsException.class)
                .hasMessage("Bad credentials");

            verify(loginHistoryService).recordLoginFailure(loginId, CLIENT, "BAD_CREDENTIALS");
            verify(jwtTokenProvider, never()).createAccessToken(anyString(), anyLong(), anyString());
            verify(loginSessionService, never()).startSession(any(), any(), anyBoolean());
        }

        @Test
        @DisplayName("로그인 실패 - 회원을 찾을 수 없음")
        void authenticateAndGenerateToken_MemberNotFound_ThrowsException() {
            // given
            String loginId = "nonexistent@example.com";
            String password = "password123";

            given(authenticationManager.authenticate(any(UsernamePasswordAuthenticationToken.class)))
                .willReturn(authentication);
            given(memberRepository.findByLoginId(loginId))
                .willReturn(Optional.empty());

            // when & then
            assertThatThrownBy(() -> authenticationService.authenticateAndGenerateToken(loginId, password))
                .isInstanceOf(CustomException.class)
                .hasMessage(ErrorCode.MEMBER_NOT_FOUND.getMessage());

            verify(loginSessionService, never()).startSession(any(), any(), anyBoolean());
        }
    }

    @Nested
    @DisplayName("로그아웃 테스트")
    class LogoutUserTest {

        @Test
        @DisplayName("로그아웃 성공 - 토큰을 블랙리스트에 올리고 현재 세션을 끝낸다")
        void logoutUser_ValidToken_EndsCurrentSession() {
            // given
            String token = "valid-jwt-token";
            Claims claims = Jwts.claims().add("sid", SID).add("memberId", 1).build();
            given(jwtTokenProvider.getAllClaims(token)).willReturn(claims);

            // when
            authenticationService.logoutUser(token);

            // then
            verify(tokenBlacklistService).blacklistToken(token);
            verify(loginSessionService).endCurrentSession(1L, SID);
        }

        @Test
        @DisplayName("로그아웃 - 세션 도입 전 토큰(sid 없음)은 블랙리스트만")
        void logoutUser_LegacyToken_OnlyBlacklisted() {
            String token = "legacy-jwt-token";
            given(jwtTokenProvider.getAllClaims(token)).willReturn(Jwts.claims().add("memberId", 1).build());

            authenticationService.logoutUser(token);

            verify(tokenBlacklistService).blacklistToken(token);
            verify(loginSessionService, never()).endCurrentSession(anyLong(), anyString());
        }

        @Test
        @DisplayName("로그아웃 - null 토큰은 블랙리스트에 등록되지 않는다")
        void logoutUser_NullToken_NotBlacklisted() {
            // given
            String token = null;

            // when
            authenticationService.logoutUser(token);

            // then
            verify(tokenBlacklistService, never()).blacklistToken(anyString());
        }

        @Test
        @DisplayName("로그아웃 - 빈 토큰은 블랙리스트에 등록되지 않는다")
        void logoutUser_BlankToken_NotBlacklisted() {
            // given
            String token = "   ";

            // when
            authenticationService.logoutUser(token);

            // then
            verify(tokenBlacklistService, never()).blacklistToken(anyString());
        }
    }

    @Nested
    @DisplayName("토큰 갱신 테스트")
    class RefreshAccessTokenTest {

        @Test
        @DisplayName("토큰 갱신 성공 - 같은 세션(sid)의 새 AccessToken과 RefreshToken이 반환된다")
        void refreshAccessToken_Success() {
            // given
            String oldRefreshTokenValue = "old-refresh-token";
            String newAccessToken = "new-access-token";

            RefreshToken rotatedToken = RefreshToken.builder()
                .id(2L)
                .member(testMember)
                .sessionId(SID)
                .tokenHash("new-refresh-token")
                .createdAt(LocalDateTime.now())
                .expiresAt(LocalDateTime.now().plusDays(7))
                .rotatedAt(LocalDateTime.now())
                .build();

            given(loginSessionService.rotate(oldRefreshTokenValue, CLIENT))
                .willReturn(new LoginSessionService.RotatedSession(testMember, SID, new IssuedRefreshToken("new-refresh-token", rotatedToken)));
            given(jwtTokenProvider.createAccessToken(testMember.getLoginId(), testMember.getMemberId(), SID))
                .willReturn(newAccessToken);
            given(jwtTokenProvider.getAccessTokenValiditySeconds()).willReturn(1800L);

            // when
            TokenRefreshResponse response = authenticationService.refreshAccessToken(oldRefreshTokenValue);

            // then
            assertThat(response.accessToken()).isEqualTo(newAccessToken);
            assertThat(response.refreshToken()).isEqualTo("new-refresh-token");
            assertThat(response.expiresIn()).isEqualTo(1800L);
        }

        @Test
        @DisplayName("잠금 경합(교착 희생)에 지면 다시 시도한다")
        void refreshAccessToken_RetriesOnLockFailure() {
            RefreshToken rotatedToken = RefreshToken.builder()
                .id(2L).member(testMember).sessionId(SID).tokenHash("new-refresh-token").build();
            given(loginSessionService.rotate("token", CLIENT))
                .willThrow(new CannotAcquireLockException("deadlock"))
                .willReturn(new LoginSessionService.RotatedSession(testMember, SID, new IssuedRefreshToken("new-refresh-token", rotatedToken)));
            given(jwtTokenProvider.createAccessToken(anyString(), anyLong(), anyString())).willReturn("access");

            TokenRefreshResponse response = authenticationService.refreshAccessToken("token");

            assertThat(response.refreshToken()).isEqualTo("new-refresh-token");
            verify(loginSessionService, times(2)).rotate("token", CLIENT);
        }

        @Test
        @DisplayName("잠금 경합이 계속되면 401 REFRESH_TOKEN_REVOKED (500 이 아님)")
        void refreshAccessToken_GivesUpAfterRetries() {
            given(loginSessionService.rotate("token", CLIENT)).willThrow(new CannotAcquireLockException("deadlock"));

            assertThatThrownBy(() -> authenticationService.refreshAccessToken("token"))
                .isInstanceOf(CustomException.class)
                .hasMessage(ErrorCode.REFRESH_TOKEN_REVOKED.getMessage());
            verify(loginSessionService, times(3)).rotate("token", CLIENT);
        }

        @Test
        @DisplayName("토큰 갱신 실패 - 로테이션이 거절하면 그대로 전달")
        void refreshAccessToken_Rejected_ThrowsException() {
            given(loginSessionService.rotate("refresh-token", CLIENT))
                .willThrow(new CustomException(ErrorCode.REFRESH_TOKEN_REVOKED));

            assertThatThrownBy(() -> authenticationService.refreshAccessToken("refresh-token"))
                .isInstanceOf(CustomException.class)
                .hasMessage(ErrorCode.REFRESH_TOKEN_REVOKED.getMessage());

            verify(jwtTokenProvider, never()).createAccessToken(anyString(), anyLong(), anyString());
        }
    }

    @Nested
    @DisplayName("토큰 블랙리스트 테스트")
    class BlacklistTokenTest {

        @Test
        @DisplayName("유효한 토큰을 블랙리스트에 등록한다")
        void blacklistToken_ValidToken_Success() {
            // given
            String token = "valid-token";

            // when
            authenticationService.blacklistToken(token);

            // then
            verify(tokenBlacklistService).blacklistToken(token);
        }

        @Test
        @DisplayName("null 토큰은 블랙리스트에 등록되지 않는다")
        void blacklistToken_NullToken_NotBlacklisted() {
            // given
            String token = null;

            // when
            authenticationService.blacklistToken(token);

            // then
            verify(tokenBlacklistService, never()).blacklistToken(anyString());
        }
    }

    @Nested
    @DisplayName("토큰 형식 검증 테스트")
    class IsValidTokenFormatTest {

        @Test
        @DisplayName("유효한 토큰 형식 - true 반환")
        void isValidTokenFormat_ValidToken_ReturnsTrue() {
            // given
            String token = "valid-jwt-token";

            // when
            boolean result = authenticationService.isValidTokenFormat(token);

            // then
            assertThat(result).isTrue();
        }

        @Test
        @DisplayName("null 토큰 - false 반환")
        void isValidTokenFormat_NullToken_ReturnsFalse() {
            // given
            String token = null;

            // when
            boolean result = authenticationService.isValidTokenFormat(token);

            // then
            assertThat(result).isFalse();
        }

        @Test
        @DisplayName("빈 토큰 - false 반환")
        void isValidTokenFormat_BlankToken_ReturnsFalse() {
            // given
            String token = "   ";

            // when
            boolean result = authenticationService.isValidTokenFormat(token);

            // then
            assertThat(result).isFalse();
        }

        @Test
        @DisplayName("빈 문자열 토큰 - false 반환")
        void isValidTokenFormat_EmptyToken_ReturnsFalse() {
            // given
            String token = "";

            // when
            boolean result = authenticationService.isValidTokenFormat(token);

            // then
            assertThat(result).isFalse();
        }
    }
}

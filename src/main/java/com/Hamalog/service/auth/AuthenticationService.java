package com.Hamalog.service.auth;

import com.Hamalog.domain.member.Member;
import com.Hamalog.dto.auth.response.LoginResponse;
import com.Hamalog.dto.auth.response.TokenRefreshResponse;
import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.exception.member.AccountDeletionScheduledException;
import com.Hamalog.logging.SensitiveDataMasker;
import com.Hamalog.repository.member.MemberRepository;
import com.Hamalog.security.LoginClient;
import com.Hamalog.security.SecurityContextUtils;
import com.Hamalog.security.jwt.JwtTokenProvider;
import com.Hamalog.security.jwt.TokenBlacklistService;
import com.Hamalog.service.auth.LoginSessionService.IssuedSession;
import com.Hamalog.service.auth.LoginSessionService.RotatedSession;
import com.Hamalog.service.security.LoginAttemptService;
import io.jsonwebtoken.Claims;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 인증 관련 서비스
 * 로그인, 로그아웃, 토큰 갱신 등의 책임을 담당합니다.
 *
 * <p>모든 로그인 경로(이메일·카카오 앱·Apple·웹 OAuth2)는 로그인 세션(sid)을 만들고,
 * access token 의 sid 클레임과 refresh token 을 그 세션에 묶는다 ({@link LoginSessionService}).
 */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
@Slf4j
public class AuthenticationService {

    /** 같은 회원의 로그인·갱신이 겹쳐 잠금 경합에 진 갱신을 다시 시도하는 횟수 */
    private static final int REFRESH_MAX_ATTEMPTS = 3;
    private static final long REFRESH_RETRY_BACKOFF_MS = 30;

    private final MemberRepository memberRepository;
    private final JwtTokenProvider jwtTokenProvider;
    private final TokenBlacklistService tokenBlacklistService;
    private final LoginSessionService loginSessionService;
    private final LoginHistoryService loginHistoryService;
    private final AuthenticationManager authenticationManager;
    private final MemberConsentService memberConsentService;
    private final SecurityContextUtils securityContextUtils;
    private final AccountRestoreTokenStore accountRestoreTokenStore;
    private final LoginAttemptService loginAttemptService;

    /**
     * 사용자 인증 후 JWT 토큰을 생성합니다. 비밀번호가 틀리면 로그인 실패 기록을 남깁니다.
     *
     * <p>로그인 ID 별로 시도를 센다 ({@link LoginAttemptService}, 기본 15분 10회 → 15분 잠금). 비밀번호를 확인하기 전에
     * 시도 1회를 원자적으로 예약하므로 동시 요청으로 한도를 넘겨 추측할 수 없다. 잠긴 동안은 비밀번호를 확인하지 않고
     * 429 LOGIN_TEMPORARILY_LOCKED. 없는 이메일도 같은 방식으로 센다.
     *
     * @param loginId 로그인 ID (이메일)
     * @param password 비밀번호
     * @return 로그인 응답 (AccessToken, RefreshToken, 만료 시간)
     * @throws CustomException 회원을 찾을 수 없는 경우
     * @throws AccountDeletionScheduledException 403 — 비밀번호는 맞지만 탈퇴 유예 중 (details 에 restoreToken)
     * @throws com.Hamalog.exception.DetailedCustomException 429 LOGIN_TEMPORARILY_LOCKED (details.retryAfterMinutes)
     */
    @Transactional(rollbackFor = {Exception.class})
    public LoginResponse authenticateAndGenerateToken(String loginId, String password) {
        long attempt = loginAttemptService.reserveAttempt(loginId);
        Authentication authentication;
        try {
            authentication = authenticationManager.authenticate(
                    new UsernamePasswordAuthenticationToken(loginId, password)
            );
        } catch (BadCredentialsException e) {
            // 따로 커밋된다 (REQUIRES_NEW). 없는 이메일은 기록하지 않는다.
            loginHistoryService.recordLoginFailure(loginId, securityContextUtils.currentLoginClient(), "BAD_CREDENTIALS");
            loginAttemptService.recordFailure(loginId, attempt);
            throw e;
        } catch (DisabledException e) {
            // 비밀번호 확인 뒤에만 계정 상태를 본다 (SecurityConfig). 비활성 = 탈퇴 유예 중
            loginAttemptService.recordSuccess(loginId);
            Member member = memberRepository.findByLoginId(loginId)
                    .orElseThrow(() -> new CustomException(ErrorCode.MEMBER_NOT_FOUND));
            throw deletionScheduled(member);
        }

        loginAttemptService.recordSuccess(loginId);
        Member member = memberRepository.findByLoginId(loginId)
            .orElseThrow(() -> new CustomException(ErrorCode.MEMBER_NOT_FOUND));

        // JWT subject 는 인증된 주체 이름(= 저장된 loginId)을 쓴다
        return issueLoginTokens(member, authentication.getName());
    }

    /**
     * 인증을 마친 회원에게 새 로그인 세션을 만들고 AccessToken·RefreshToken 을 발급합니다.
     * 이메일 로그인·카카오 앱 로그인·Apple로 로그인이 같은 응답 형식을 쓰도록 여기서만 만듭니다.
     *
     * @param member 인증된 회원
     * @return 로그인 응답 (AccessToken, RefreshToken, 만료 시간, 회원 ID, 약관 동의 필요 여부)
     */
    @Transactional(rollbackFor = {Exception.class})
    public LoginResponse issueLoginTokens(Member member) {
        return issueLoginTokens(member, member.getLoginId());
    }

    private LoginResponse issueLoginTokens(Member member, String subject) {
        if (member.isDeletionScheduled()) {
            // 카카오·Apple 은 토큰 검증으로 본인 확인을 마친 뒤 여기 온다 (이메일은 위에서 먼저 걸린다)
            throw deletionScheduled(member);
        }
        IssuedSession session = loginSessionService.startSession(member, securityContextUtils.currentLoginClient(), true);
        String accessToken = jwtTokenProvider.createAccessToken(subject, member.getMemberId(), session.sessionId());

        log.info("[AUTH] User logged in - loginId: {}, memberId: {}",
            SensitiveDataMasker.maskEmail(member.getLoginId()),
            SensitiveDataMasker.maskUserId(member.getMemberId()));

        return new LoginResponse(
            accessToken,
            session.refreshToken().value(),
            jwtTokenProvider.getAccessTokenValiditySeconds(),
            member.getMemberId(),
            memberConsentService.isTermsConsentRequired(member.getMemberId())
        );
    }

    /**
     * 탈퇴 유예 중인 회원이 본인 확인을 마친 로그인: 세션을 만들지 않고 1회용 복구 토큰을 담은 403 을 돌려준다.
     * 앱은 "탈퇴를 취소할까요?" 를 묻고 {@code POST /auth/account/restore} 로 그 토큰을 보낸다.
     */
    private AccountDeletionScheduledException deletionScheduled(Member member) {
        String restoreToken = accountRestoreTokenStore.issue(member.getMemberId());
        log.info("[AUTH] 탈퇴 유예 중 로그인 시도 - 복구 토큰 발급 - memberId: {}",
                SensitiveDataMasker.maskUserId(member.getMemberId()));
        return AccountDeletionScheduledException.withRestoreToken(
                member.getDeletionDueAt(), restoreToken, AccountRestoreTokenStore.TTL.toSeconds());
    }

    /**
     * 로그아웃: 현재 로그인 세션을 끝낸다. 이 세션의 refresh token 이 폐기되고 access token 은 즉시 막힌다.
     * 세션 도입 전 토큰(sid 없음)은 그 토큰만 블랙리스트에 올린다.
     *
     * @param token 현재 access token (유효성 검증을 마친 것)
     */
    @Transactional(rollbackFor = {Exception.class})
    public void logoutUser(String token) {
        if (!isValidTokenFormat(token)) {
            return;
        }
        tokenBlacklistService.blacklistToken(token);
        Claims claims = jwtTokenProvider.getAllClaims(token);
        String sessionId = claims.get(JwtTokenProvider.SESSION_ID_CLAIM, String.class);
        Long memberId = claims.get("memberId") instanceof Number number ? number.longValue() : null;
        if (sessionId != null && memberId != null) {
            loginSessionService.endCurrentSession(memberId, sessionId);
        }
        log.debug("[AUTH] User logged out - session ended");
    }

    /**
     * RefreshToken 로테이션 후 같은 세션의 새 AccessToken 을 발급합니다.
     * 트랜잭션은 {@link LoginSessionService#rotate} 가 갖고, 잠금 경합(교착 희생 등)에 지면 다시 시도한다.
     * 재시도에서는 경합 상대가 이미 토큰을 바꿨으므로 보통 401 REFRESH_TOKEN_REVOKED 가 된다.
     *
     * @param refreshTokenValue 현재 RefreshToken 값
     * @return 새 AccessToken과 RefreshToken
     * @throws CustomException INVALID_REFRESH_TOKEN, REFRESH_TOKEN_EXPIRED, REFRESH_TOKEN_REVOKED (모두 401)
     */
    @Transactional(propagation = Propagation.SUPPORTS, noRollbackFor = {CustomException.class})
    public TokenRefreshResponse refreshAccessToken(String refreshTokenValue) {
        LoginClient client = securityContextUtils.currentLoginClient();
        RotatedSession rotated = rotateWithRetry(refreshTokenValue, client);
        Member member = rotated.member();

        String newAccessToken = jwtTokenProvider.createAccessToken(
                member.getLoginId(), member.getMemberId(), rotated.sessionId());

        log.debug("[AUTH] Access token refreshed - memberId: {}", member.getMemberId());

        return new TokenRefreshResponse(
            newAccessToken,
            rotated.refreshToken().value(),
            jwtTokenProvider.getAccessTokenValiditySeconds()
        );
    }

    private RotatedSession rotateWithRetry(String refreshTokenValue, LoginClient client) {
        for (int attempt = 1; ; attempt++) {
            try {
                return loginSessionService.rotate(refreshTokenValue, client);
            } catch (ConcurrencyFailureException e) {
                if (attempt >= REFRESH_MAX_ATTEMPTS) {
                    log.warn("[AUTH] refresh token 갱신 잠금 경합 {}회 — 거절", attempt);
                    throw new CustomException(ErrorCode.REFRESH_TOKEN_REVOKED);
                }
                log.info("[AUTH] refresh token 갱신 잠금 경합 - 재시도 {}/{}", attempt, REFRESH_MAX_ATTEMPTS);
                sleepQuietly(REFRESH_RETRY_BACKOFF_MS * attempt);
            }
        }
    }

    private static void sleepQuietly(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * 토큰 블랙리스트 등록 (회원 탈퇴 등에서 사용)
     *
     * @param token 블랙리스트에 등록할 토큰
     */
    public void blacklistToken(String token) {
        if (isValidTokenFormat(token)) {
            tokenBlacklistService.blacklistToken(token);
        }
    }

    /**
     * 토큰 형식이 유효한지 확인합니다.
     *
     * @param token 확인할 토큰
     * @return 유효하면 true
     */
    public boolean isValidTokenFormat(String token) {
        return token != null && !token.isBlank();
    }
}

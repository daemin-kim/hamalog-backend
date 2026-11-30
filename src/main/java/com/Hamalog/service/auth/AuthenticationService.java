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
import com.Hamalog.service.common.TransactionRunner;
import com.Hamalog.service.security.LoginAttemptService;
import com.Hamalog.service.security.LoginAttemptService.AttemptKey;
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
 *
 * <p>클래스 기본 트랜잭션(readOnly)을 두지 않는다 — 이메일 로그인({@link #authenticateAndGenerateToken})은 트랜잭션 범위
 * 없이 돌아야 하기 때문이다 (SUPPORTS·NOT_SUPPORTED 도 범위를 만들어 그 안의 조회가 커넥션을 끝까지 쥔다).
 * DB 에 쓰는 메서드는 각자 {@code @Transactional} 을 붙인다.
 */
@Service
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
    private final TransactionRunner transactionRunner;

    /**
     * 사용자 인증 후 JWT 토큰을 생성합니다. 비밀번호가 틀리면 로그인 실패 기록을 남깁니다.
     *
     * <p>계정별로 시도를 센다 ({@link LoginAttemptService}, 기본 15분 10회 → 15분 잠금). 키는 DB 가 로그인 ID 로 찾은
     * 회원 ID 이고, 없는 이메일은 로그인 ID 정규형의 해시다 (같은 응답·같은 한도). 비밀번호를 확인하기 전에
     * 시도 1회를 원자적으로 예약하므로 동시 요청으로 한도를 넘겨 추측할 수 없다. 잠긴 동안은 비밀번호를 확인하지 않고
     * 429 LOGIN_TEMPORARILY_LOCKED.
     *
     * <p>트랜잭션 없이 돈다 (어노테이션 없음, 클래스 기본값도 없음). 회원 조회는 짧게 끝나 커넥션을 바로 돌려주고
     * (비밀번호 해시 비교 동안 커넥션을 쥐지 않음), 비밀번호가 틀리면 실패 기록이 자기 트랜잭션으로 바로 커밋된다 —
     * 로그인은 실패해도 기록은 남는다. 성공하면 세션·토큰 발급만 쓰기 트랜잭션으로 연다.
     * 예전에는 로그인 트랜잭션이 커넥션을 쥔 채 실패 기록이 REQUIRES_NEW 로 커넥션을 하나 더 잡아,
     * 틀린 비밀번호 한 번에 풀 커넥션 두 개를 썼다 (풀이 마르면 로그인 전체가 503/500).
     *
     * @param loginId 로그인 ID (이메일)
     * @param password 비밀번호
     * @return 로그인 응답 (AccessToken, RefreshToken, 만료 시간)
     * @throws CustomException 회원을 찾을 수 없는 경우
     * @throws AccountDeletionScheduledException 403 — 비밀번호는 맞지만 탈퇴 유예 중 (details 에 restoreToken)
     * @throws com.Hamalog.exception.DetailedCustomException 429 LOGIN_TEMPORARILY_LOCKED (details.retryAfterMinutes)
     */
    public LoginResponse authenticateAndGenerateToken(String loginId, String password) {
        AttemptKey attemptKey = loginAttemptKey(loginId);
        long attempt = loginAttemptService.reserveAttempt(attemptKey);
        Authentication authentication;
        try {
            authentication = authenticationManager.authenticate(
                    new UsernamePasswordAuthenticationToken(loginId, password)
            );
        } catch (BadCredentialsException e) {
            // 로그인 트랜잭션이 없으니 실패 기록만 짧게 커밋된다 (커넥션 하나). 없는 이메일은 기록하지 않는다.
            // (요청 밖에서 바깥 트랜잭션 안에 부르면 거기에 참여한다)
            loginHistoryService.recordLoginFailure(loginId, securityContextUtils.currentLoginClient(), "BAD_CREDENTIALS");
            loginAttemptService.recordFailure(attemptKey, attempt);
            throw e;
        } catch (DisabledException e) {
            // 비밀번호 확인 뒤에만 계정 상태를 본다 (SecurityConfig). 비활성 = 탈퇴 유예 중
            loginAttemptService.recordSuccess(attemptKey);
            Member member = memberRepository.findByLoginId(loginId)
                    .orElseThrow(() -> new CustomException(ErrorCode.MEMBER_NOT_FOUND));
            throw deletionScheduled(member);
        }

        loginAttemptService.recordSuccess(attemptKey);
        // 세션·refresh token 저장은 한 쓰기 트랜잭션으로. JWT subject 는 인증된 주체 이름(= 저장된 loginId)을 쓴다
        String subject = authentication.getName();
        return transactionRunner.write(() -> {
            Member member = memberRepository.findByLoginId(loginId)
                .orElseThrow(() -> new CustomException(ErrorCode.MEMBER_NOT_FOUND));
            return issueLoginTokens(member, subject);
        });
    }

    /**
     * 로그인 시도 횟수 키: DB 가 이 로그인 ID 로 찾은 회원이면 회원 ID, 없으면 로그인 ID 정규형의 해시.
     * 회원 ID 로 세므로 DB 콜레이션이 같다고 보는 변형 ID 로 새 횟수를 받지 못한다. 두 경우의 응답·한도는 같다.
     */
    private AttemptKey loginAttemptKey(String loginId) {
        return memberRepository.findMemberIdByLoginId(loginId)
                .map(AttemptKey::loginForMember)
                .orElseGet(() -> AttemptKey.loginForUnknownId(loginId));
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
     * refresh token 으로 로그아웃 (access token 이 만료됐어도). 그 토큰의 세션을 끝낸다 — 그 세션의 refresh token 은 폐기되고
     * 그 세션의 access token 은 바로 401. 없는·이미 폐기된 토큰도 오류 없이 끝난다 ({@link LoginSessionService#endSessionByRefreshToken}).
     *
     * @param refreshTokenValue 앱이 가진 refresh token
     */
    public void logoutByRefreshToken(String refreshTokenValue) {
        loginSessionService.endSessionByRefreshToken(refreshTokenValue);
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

package com.Hamalog.service.auth;

import com.Hamalog.domain.member.Member;
import com.Hamalog.dto.auth.response.LoginResponse;
import com.Hamalog.service.oauth2.GoogleIdTokenVerifier;
import com.Hamalog.service.oauth2.GoogleIdentity;
import com.Hamalog.service.oauth2.GoogleMemberService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * Google 로그인 서비스 ({@code POST /oauth2/google/token})
 *
 * <ol>
 *   <li>ID 토큰 검증 (Google 공개키 서명, iss, aud ∈ GOOGLE_CLIENT_IDS, exp·iat, email_verified)</li>
 *   <li>sub 로 회원 조회·생성 (처음이면 가입 — 약관 동의 전이라 로그인 응답의 terms_consent_required=true)</li>
 *   <li>/auth/login 과 같은 응답 발급 (탈퇴 유예 중이면 403 ACCOUNT_DELETION_SCHEDULED + 복구 토큰)</li>
 * </ol>
 *
 * <p>Google 공개키 조회 동안 DB 커넥션을 잡지 않도록 이 클래스는 트랜잭션을 열지 않는다.
 */
@Service
@RequiredArgsConstructor
public class GoogleOAuth2AuthService {

    private final GoogleIdTokenVerifier googleIdTokenVerifier;
    private final GoogleMemberService googleMemberService;
    private final AuthenticationService authenticationService;

    /**
     * @throws com.Hamalog.exception.CustomException GOOGLE_LOGIN_NOT_CONFIGURED(클라이언트 ID 미설정),
     *         GOOGLE_TOKEN_INVALID(검증 실패), GOOGLE_API_ERROR / EXTERNAL_API_TIMEOUT(공개키 조회 실패),
     *         SOCIAL_ACCOUNT_CONFLICT(이어받을 수 없는 기존 계정)
     */
    public LoginResponse login(String idToken) {
        GoogleIdentity identity = googleIdTokenVerifier.verify(idToken);
        Member member = googleMemberService.findOrCreate(identity);
        return authenticationService.issueLoginTokens(member);
    }
}

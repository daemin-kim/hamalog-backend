package com.Hamalog.service.auth;

import com.Hamalog.domain.member.AccountType;
import com.Hamalog.domain.member.Member;
import com.Hamalog.dto.auth.response.LoginResponse;
import com.Hamalog.repository.member.MemberRepository;
import com.Hamalog.security.LoginIds;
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
 *   <li>약관 동의가 필요한 로그인이면 같은 이메일의 이메일 가입 계정이 있는지 알린다 ({@code email_account_exists})</li>
 * </ol>
 *
 * <p>{@code email_account_exists}: 이메일 가입으로 쓰던 사람이 같은 Gmail 로 Google 을 누르면 별도 회원 규칙 때문에 빈 새 계정이 생겨
 * "기록이 사라졌다" 로 읽힌다. 계정을 잇지는 않고(이메일로 잇지 않는다는 규칙 그대로) 앱이 약관 화면에서 이메일 로그인을 안내하게 한다.
 * Google 이 확인한(email_verified) 주소의 주인에게만 알리므로 남의 가입 여부를 묻는 통로가 되지 않는다.
 *
 * <p>Google 공개키 조회 동안 DB 커넥션을 잡지 않도록 이 클래스는 트랜잭션을 열지 않는다.
 */
@Service
@RequiredArgsConstructor
public class GoogleOAuth2AuthService {

    private final GoogleIdTokenVerifier googleIdTokenVerifier;
    private final GoogleMemberService googleMemberService;
    private final AuthenticationService authenticationService;
    private final MemberRepository memberRepository;

    /**
     * @throws com.Hamalog.exception.CustomException GOOGLE_LOGIN_NOT_CONFIGURED(클라이언트 ID 미설정),
     *         GOOGLE_TOKEN_INVALID(검증 실패), GOOGLE_API_ERROR / EXTERNAL_API_TIMEOUT(공개키 조회 실패),
     *         SOCIAL_ACCOUNT_CONFLICT(이어받을 수 없는 기존 계정)
     */
    public LoginResponse login(String idToken) {
        GoogleIdentity identity = googleIdTokenVerifier.verify(idToken);
        Member member = googleMemberService.findOrCreate(identity);
        LoginResponse response = authenticationService.issueLoginTokens(member);
        if (response.termsConsentRequired() && emailAccountExists(identity.email())) {
            return response.withEmailAccountExists();
        }
        return response;
    }

    /** Google 이 확인한 이메일로 가입한 이메일 계정(비밀번호 로그인)이 있는지. 로그인 ID 와 같은 규칙(앞뒤 공백 제거·소문자)으로 찾는다 */
    private boolean emailAccountExists(String verifiedEmail) {
        String loginId = LoginIds.normalize(verifiedEmail);
        if (!LoginIds.isAcceptable(loginId)) {
            return false;
        }
        return memberRepository.findByLoginId(loginId)
                .filter(existing -> existing.getAccountType() == AccountType.EMAIL)
                .isPresent();
    }
}

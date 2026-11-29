package com.Hamalog.service.auth;

import com.Hamalog.domain.member.Member;
import com.Hamalog.dto.auth.request.AppleTokenLoginRequest;
import com.Hamalog.dto.auth.response.LoginResponse;
import com.Hamalog.service.oauth2.AppleAuthClient;
import com.Hamalog.service.oauth2.AppleIdentity;
import com.Hamalog.service.oauth2.AppleMemberService;
import com.Hamalog.service.oauth2.AppleTokenVerifier;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * Apple로 로그인(iOS 네이티브) 서비스
 *
 * <ol>
 *   <li>identity token 검증 (Apple 공개키 서명, iss, aud=번들 ID, exp, nonce)</li>
 *   <li>sub 로 회원 조회·생성 (이름·이메일은 첫 인증에만 오므로 비어 있을 때만 저장)</li>
 *   <li>authorizationCode 가 있으면 탈퇴 시 폐기할 Apple refresh token 으로 교환·보관 (실패해도 로그인은 진행)</li>
 *   <li>/auth/login 과 같은 응답 발급</li>
 * </ol>
 *
 * <p>Apple 공개키 조회 동안 DB 커넥션을 잡지 않도록 이 클래스는 트랜잭션을 열지 않는다.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class AppleOAuth2AuthService {

    private final AppleTokenVerifier appleTokenVerifier;
    private final AppleMemberService appleMemberService;
    private final AppleAuthClient appleAuthClient;
    private final AuthenticationService authenticationService;

    /**
     * @throws com.Hamalog.exception.CustomException APPLE_LOGIN_NOT_CONFIGURED(번들 ID 미설정),
     *         APPLE_TOKEN_INVALID(검증 실패), APPLE_API_ERROR / EXTERNAL_API_TIMEOUT(공개키 조회 실패)
     */
    public LoginResponse login(AppleTokenLoginRequest request) {
        AppleIdentity identity = appleTokenVerifier.verifyIdentityToken(request.identityToken(), request.nonce());
        String fullName = request.fullName() == null ? null : request.fullName().toDisplayName();

        Member member = appleMemberService.findOrCreate(identity, fullName);
        if (!member.isDeletionScheduled()) {
            // 탈퇴 유예 중이면 로그인은 403 으로 끝나므로 새 Apple 토큰을 보관하지 않는다
            // (보관하면 접수 때 이미 폐기를 마친 뒤라 최종 삭제 때 폐기되지 않고 남는다). 복구 후 다음 Apple 로그인 때 보관한다
            storeAppleRefreshToken(member, request.authorizationCode());
        }
        return authenticationService.issueLoginTokens(member);
    }

    private void storeAppleRefreshToken(Member member, String authorizationCode) {
        if (!StringUtils.hasText(authorizationCode)) {
            return;
        }
        try {
            appleAuthClient.exchangeAuthorizationCode(authorizationCode)
                    .ifPresent(token -> appleMemberService.saveAppleRefreshToken(member.getMemberId(), token));
        } catch (Exception e) {
            // 교환 실패가 로그인을 막지 않게 한다. 이 경우 탈퇴 때 Apple 토큰 폐기를 할 수 없다.
            log.warn("[APPLE] authorizationCode 교환 실패 - memberId: {}, error: {}", member.getMemberId(), e.getMessage());
        }
    }
}

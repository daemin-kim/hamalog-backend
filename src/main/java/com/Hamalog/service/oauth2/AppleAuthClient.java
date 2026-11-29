package com.Hamalog.service.oauth2;

import java.util.Optional;

/**
 * Sign in with Apple REST API (토큰 교환·폐기)
 *
 * <p>둘 다 팀 키(.p8)로 서명한 client_secret(ES256 JWT)이 필요하다. 키가 준비되기 전에는
 * {@link UnconfiguredAppleAuthClient} 가 아무 일도 하지 않고 로그만 남긴다.
 * 키가 준비되면 이 인터페이스를 구현해 https://appleid.apple.com/auth/token, /auth/revoke 를 호출한다.
 */
public interface AppleAuthClient {

    /**
     * 앱이 보낸 authorizationCode(5분 유효, 1회용)를 Apple refresh token 으로 교환한다.
     * 탈퇴 때 폐기하려면 이 값을 보관해야 한다.
     *
     * @return Apple refresh token (교환을 할 수 없으면 empty)
     */
    Optional<String> exchangeAuthorizationCode(String authorizationCode);

    /**
     * Apple 토큰 폐기 (App Store 심사 지침 5.1.1(v): 계정 삭제 시 필수)
     *
     * @return 폐기했으면 true, 설정이 없거나 실패했으면 false
     */
    boolean revokeRefreshToken(String appleRefreshToken);
}

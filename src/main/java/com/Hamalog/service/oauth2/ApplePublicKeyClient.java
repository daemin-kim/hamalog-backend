package com.Hamalog.service.oauth2;

import java.security.PublicKey;
import java.util.Map;

/**
 * Apple 공개키(JWKS, https://appleid.apple.com/auth/keys) 조회
 *
 * <p>네트워크 호출을 이 인터페이스 뒤로 숨겨 테스트에서 테스트용 RSA 키로 바꿀 수 있게 한다.
 * 캐시는 {@link AppleTokenVerifier} 가 맡는다.
 */
public interface ApplePublicKeyClient {

    /**
     * @return kid → RSA 공개키
     * @throws com.Hamalog.exception.CustomException APPLE_API_ERROR(Apple 서버 오류·응답 이상), EXTERNAL_API_TIMEOUT
     */
    Map<String, PublicKey> fetchPublicKeys();
}

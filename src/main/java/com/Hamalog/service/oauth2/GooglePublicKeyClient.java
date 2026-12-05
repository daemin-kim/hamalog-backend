package com.Hamalog.service.oauth2;

import java.security.PublicKey;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;

/**
 * Google 공개키(JWKS, https://www.googleapis.com/oauth2/v3/certs) 조회
 *
 * <p>네트워크 호출을 이 인터페이스 뒤로 숨겨 테스트에서 테스트용 RSA 키로 바꿀 수 있게 한다.
 * 캐시는 {@link GoogleIdTokenVerifier} 가 응답의 {@code Cache-Control: max-age} 만큼 맡는다
 * (Google 은 키를 주기적으로 바꾸며, 이 헤더로 언제 다시 받을지 알려 준다).
 */
public interface GooglePublicKeyClient {

    /**
     * @return kid → RSA 공개키, 그리고 응답의 max-age
     * @throws com.Hamalog.exception.CustomException GOOGLE_API_ERROR(Google 서버 오류·응답 이상), EXTERNAL_API_TIMEOUT
     */
    GooglePublicKeys fetchPublicKeys();

    /**
     * @param keys   kid → RSA 공개키 (비어 있지 않다)
     * @param maxAge 응답의 {@code Cache-Control: max-age} (no-store·no-cache 면 0, 헤더가 없으면 empty)
     */
    record GooglePublicKeys(Map<String, PublicKey> keys, Optional<Duration> maxAge) {
        public GooglePublicKeys {
            keys = Map.copyOf(keys);
            maxAge = maxAge == null ? Optional.empty() : maxAge;
        }
    }
}

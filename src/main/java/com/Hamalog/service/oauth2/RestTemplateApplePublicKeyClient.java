package com.Hamalog.service.oauth2;

import com.Hamalog.config.AppleLoginProperties;
import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;
import java.math.BigInteger;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.spec.RSAPublicKeySpec;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * RestTemplate 기반 Apple JWKS 조회. RSA(kty=RSA) 키만 쓴다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RestTemplateApplePublicKeyClient implements ApplePublicKeyClient {

    private final RestTemplate restTemplate;
    private final ObjectMapper objectMapper;
    private final AppleLoginProperties appleLoginProperties;

    @Override
    public Map<String, PublicKey> fetchPublicKeys() {
        String body;
        try {
            body = restTemplate.getForObject(appleLoginProperties.getKeysUrl(), String.class);
        } catch (ResourceAccessException e) {
            log.error("[APPLE_JWKS] 공개키 조회 연결 실패: {}", e.getMessage());
            throw new CustomException(ErrorCode.EXTERNAL_API_TIMEOUT);
        } catch (RestClientException e) {
            log.error("[APPLE_JWKS] 공개키 조회 실패: {}", e.getMessage());
            throw new CustomException(ErrorCode.APPLE_API_ERROR);
        }
        return parse(body);
    }

    private Map<String, PublicKey> parse(String body) {
        try {
            JsonNode keys = objectMapper.readTree(body == null ? "" : body).path("keys");
            Map<String, PublicKey> result = new HashMap<>();
            for (JsonNode jwk : keys) {
                if (!"RSA".equals(jwk.path("kty").asString("")) || !jwk.hasNonNull("kid")) {
                    continue;
                }
                BigInteger modulus = new BigInteger(1, Base64.getUrlDecoder().decode(jwk.path("n").asString("")));
                BigInteger exponent = new BigInteger(1, Base64.getUrlDecoder().decode(jwk.path("e").asString("")));
                result.put(jwk.get("kid").asString(""),
                        KeyFactory.getInstance("RSA").generatePublic(new RSAPublicKeySpec(modulus, exponent)));
            }
            if (result.isEmpty()) {
                log.error("[APPLE_JWKS] 응답에 RSA 공개키가 없습니다");
                throw new CustomException(ErrorCode.APPLE_API_ERROR);
            }
            return result;
        } catch (CustomException e) {
            throw e;
        } catch (Exception e) {
            log.error("[APPLE_JWKS] 공개키 응답을 해석하지 못했습니다: {}", e.getMessage());
            throw new CustomException(ErrorCode.APPLE_API_ERROR);
        }
    }
}

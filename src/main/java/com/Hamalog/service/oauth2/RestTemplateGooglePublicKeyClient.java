package com.Hamalog.service.oauth2;

import com.Hamalog.config.GoogleLoginProperties;
import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;
import java.math.BigInteger;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.spec.RSAPublicKeySpec;
import java.time.Duration;
import java.util.Base64;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * RestTemplate 기반 Google JWKS 조회. 서명용 RSA 키(kty=RSA, use 가 있으면 sig, alg 가 있으면 RS256)만 쓰고,
 * 응답의 {@code Cache-Control: max-age} 를 함께 돌려준다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RestTemplateGooglePublicKeyClient implements GooglePublicKeyClient {

    private static final Pattern MAX_AGE = Pattern.compile("(?:^|[,\\s])max-age\\s*=\\s*\"?(\\d{1,10})\"?");

    private final RestTemplate restTemplate;
    private final ObjectMapper objectMapper;
    private final GoogleLoginProperties googleLoginProperties;

    @Override
    public GooglePublicKeys fetchPublicKeys() {
        ResponseEntity<String> response;
        try {
            response = restTemplate.getForEntity(googleLoginProperties.getKeysUrl(), String.class);
        } catch (ResourceAccessException e) {
            log.error("[GOOGLE_JWKS] 공개키 조회 연결 실패: {}", e.getMessage());
            throw new CustomException(ErrorCode.EXTERNAL_API_TIMEOUT);
        } catch (RestClientException e) {
            log.error("[GOOGLE_JWKS] 공개키 조회 실패: {}", e.getMessage());
            throw new CustomException(ErrorCode.GOOGLE_API_ERROR);
        }
        return new GooglePublicKeys(parse(response.getBody()),
                maxAge(response.getHeaders().getFirst(HttpHeaders.CACHE_CONTROL)));
    }

    /**
     * {@code Cache-Control} 의 max-age. no-store·no-cache 면 0 (캐시하지 말라는 뜻), 헤더·지시어가 없으면 empty.
     */
    static Optional<Duration> maxAge(String cacheControl) {
        if (cacheControl == null || cacheControl.isBlank()) {
            return Optional.empty();
        }
        String value = cacheControl.toLowerCase(Locale.ROOT);
        if (value.contains("no-store") || value.contains("no-cache")) {
            return Optional.of(Duration.ZERO);
        }
        Matcher matcher = MAX_AGE.matcher(value);
        return matcher.find() ? Optional.of(Duration.ofSeconds(Long.parseLong(matcher.group(1)))) : Optional.empty();
    }

    private Map<String, PublicKey> parse(String body) {
        try {
            JsonNode keys = objectMapper.readTree(body == null ? "" : body).path("keys");
            Map<String, PublicKey> result = new HashMap<>();
            for (JsonNode jwk : keys) {
                if (!isRsaSigningKey(jwk)) {
                    continue;
                }
                BigInteger modulus = new BigInteger(1, Base64.getUrlDecoder().decode(jwk.path("n").asString("")));
                BigInteger exponent = new BigInteger(1, Base64.getUrlDecoder().decode(jwk.path("e").asString("")));
                result.put(jwk.get("kid").asString(""),
                        KeyFactory.getInstance("RSA").generatePublic(new RSAPublicKeySpec(modulus, exponent)));
            }
            if (result.isEmpty()) {
                log.error("[GOOGLE_JWKS] 응답에 RSA 서명 키가 없습니다");
                throw new CustomException(ErrorCode.GOOGLE_API_ERROR);
            }
            return result;
        } catch (CustomException e) {
            throw e;
        } catch (Exception e) {
            log.error("[GOOGLE_JWKS] 공개키 응답을 해석하지 못했습니다: {}", e.getMessage());
            throw new CustomException(ErrorCode.GOOGLE_API_ERROR);
        }
    }

    private static boolean isRsaSigningKey(JsonNode jwk) {
        return "RSA".equals(jwk.path("kty").asString(""))
                && jwk.hasNonNull("kid")
                && (!jwk.hasNonNull("use") || "sig".equals(jwk.path("use").asString("")))
                && (!jwk.hasNonNull("alg") || "RS256".equals(jwk.path("alg").asString("")));
    }
}

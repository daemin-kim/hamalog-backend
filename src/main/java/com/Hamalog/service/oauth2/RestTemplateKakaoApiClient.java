package com.Hamalog.service.oauth2;

import com.Hamalog.config.KakaoLoginProperties;
import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestTemplate;

/**
 * RestTemplate 기반 카카오 API 클라이언트
 *
 * <p>토큰 값과 응답 본문은 로그에 남기지 않는다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RestTemplateKakaoApiClient implements KakaoApiClient {

    static final String TOKEN_INFO_PATH = "/v1/user/access_token_info";
    static final String USER_ME_PATH = "/v2/user/me";

    private final RestTemplate restTemplate;
    private final ObjectMapper objectMapper;
    private final KakaoLoginProperties kakaoLoginProperties;

    @Override
    public KakaoTokenInfo fetchTokenInfo(String kakaoAccessToken) {
        JsonNode body = get(TOKEN_INFO_PATH, kakaoAccessToken);
        if (!body.hasNonNull("id") || !body.hasNonNull("app_id")) {
            log.error("[KAKAO_API] 토큰 정보 응답에 id/app_id 가 없습니다");
            throw new CustomException(ErrorCode.KAKAO_API_ERROR);
        }
        return new KakaoTokenInfo(
                body.get("id").asLong(),
                body.get("app_id").asLong(),
                body.path("expires_in").asLong(0));
    }

    @Override
    public KakaoUserInfo fetchUserInfo(String kakaoAccessToken) {
        JsonNode body = get(USER_ME_PATH, kakaoAccessToken);
        if (!body.hasNonNull("id")) {
            log.error("[KAKAO_API] 사용자 정보 응답에 id 가 없습니다");
            throw new CustomException(ErrorCode.KAKAO_API_ERROR);
        }
        return new KakaoUserInfo(body.get("id").asLong(), extractNickname(body));
    }

    /** kakao_account.profile.nickname 우선, 없으면 예전 형식인 properties.nickname */
    private String extractNickname(JsonNode body) {
        JsonNode nickname = body.path("kakao_account").path("profile").path("nickname");
        if (!nickname.isTextual()) {
            nickname = body.path("properties").path("nickname");
        }
        return nickname.isTextual() ? nickname.asText() : null;
    }

    private JsonNode get(String path, String kakaoAccessToken) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(kakaoAccessToken);
        try {
            ResponseEntity<String> response = restTemplate.exchange(
                    kakaoLoginProperties.getApiBaseUrl() + path, HttpMethod.GET, new HttpEntity<>(headers), String.class);
            String body = response.getBody();
            if (body == null || body.isBlank()) {
                log.error("[KAKAO_API] {} 응답 본문이 비어 있습니다", path);
                throw new CustomException(ErrorCode.KAKAO_API_ERROR);
            }
            return objectMapper.readTree(body);
        } catch (HttpClientErrorException e) {
            // 401(만료·무효 토큰), 400(잘못된 형식) 등 → 앱이 카카오 로그인을 다시 해야 한다
            log.warn("[KAKAO_API] {} 요청이 {} 로 거부됨", path, e.getStatusCode());
            throw new CustomException(ErrorCode.KAKAO_TOKEN_INVALID);
        } catch (HttpServerErrorException e) {
            log.error("[KAKAO_API] {} 카카오 서버 오류 {}", path, e.getStatusCode());
            throw new CustomException(ErrorCode.KAKAO_API_ERROR);
        } catch (ResourceAccessException e) {
            log.error("[KAKAO_API] {} 연결 실패: {}", path, e.getMessage());
            throw new CustomException(ErrorCode.EXTERNAL_API_TIMEOUT);
        } catch (JsonProcessingException e) {
            log.error("[KAKAO_API] {} 응답을 JSON 으로 해석하지 못했습니다", path);
            throw new CustomException(ErrorCode.KAKAO_API_ERROR);
        }
    }
}

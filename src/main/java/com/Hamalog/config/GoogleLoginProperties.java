package com.Hamalog.config;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * Google 로그인 설정 ({@code POST /oauth2/google/token})
 *
 * <p>클라이언트(웹 Google Identity Services, 나중에 네이티브)가 받은 Google ID 토큰을 서버가 직접 검증한다
 * ({@link com.Hamalog.service.oauth2.GoogleIdTokenVerifier}). {@code clientIds} 는 그 토큰의 {@code aud} 로 받을 OAuth
 * 클라이언트 ID 목록이다 (환경 변수 {@code GOOGLE_CLIENT_IDS}, 쉼표로 여러 개 — 지금은 웹 클라이언트 하나).
 * 비어 있으면 Google 로그인을 거부한다(fail-closed, 503 GOOGLE_LOGIN_NOT_CONFIGURED).
 */
@Configuration
@ConfigurationProperties(prefix = "hamalog.oauth2.google")
@Data
public class GoogleLoginProperties {

    /** ID 토큰의 aud 로 받을 OAuth 클라이언트 ID (…apps.googleusercontent.com). 비밀값 아님 */
    private List<String> clientIds = new ArrayList<>();

    /** Google 공개키(JWKS) 주소 */
    private String keysUrl = "https://www.googleapis.com/oauth2/v3/certs";

    /** JWKS 응답에 Cache-Control max-age 가 없을 때 공개키를 캐시하는 시간(초) */
    private long keysCacheFallbackSeconds = 3600;

    /** 앞뒤 공백·빈 값을 뺀 클라이언트 ID (비면 Google 로그인 꺼짐) */
    public Set<String> allowedClientIds() {
        Set<String> result = new LinkedHashSet<>();
        if (clientIds != null) {
            for (String clientId : clientIds) {
                if (clientId != null && !clientId.isBlank()) {
                    result.add(clientId.strip());
                }
            }
        }
        return Set.copyOf(result);
    }
}

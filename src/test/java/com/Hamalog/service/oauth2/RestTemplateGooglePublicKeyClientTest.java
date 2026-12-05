package com.Hamalog.service.oauth2;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.Hamalog.config.GoogleLoginProperties;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.service.oauth2.GooglePublicKeyClient.GooglePublicKeys;
import java.io.IOException;
import java.time.Duration;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;
import tools.jackson.databind.ObjectMapper;

@DisplayName("Google JWKS 클라이언트 테스트 (MockRestServiceServer)")
class RestTemplateGooglePublicKeyClientTest {

    private static final String KEYS_URL = "https://www.googleapis.com/oauth2/v3/certs";

    private MockRestServiceServer server;
    private RestTemplateGooglePublicKeyClient client;

    @BeforeEach
    void setUp() {
        RestTemplate restTemplate = new RestTemplate();
        server = MockRestServiceServer.bindTo(restTemplate).build();
        client = new RestTemplateGooglePublicKeyClient(restTemplate, new ObjectMapper(), new GoogleLoginProperties());
    }

    @Test
    @DisplayName("JWKS 의 RSA 서명 키만 kid 별 공개키로 바꾸고, 응답의 Cache-Control max-age 를 함께 돌려준다")
    void parsesSigningKeysAndMaxAge() {
        HttpHeaders headers = new HttpHeaders();
        headers.setCacheControl("public, max-age=21600, must-revalidate, no-transform");
        server.expect(requestTo(KEYS_URL)).andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(GoogleTestTokens.jwksJson(), MediaType.APPLICATION_JSON).headers(headers));

        GooglePublicKeys keys = client.fetchPublicKeys();

        assertThat(keys.keys()).containsOnlyKeys(GoogleTestTokens.KID);
        assertThat(keys.keys().get(GoogleTestTokens.KID).getEncoded()).isEqualTo(GoogleTestTokens.publicKey().getEncoded());
        assertThat(keys.maxAge()).contains(Duration.ofSeconds(21600));
    }

    @Test
    @DisplayName("Cache-Control 해석: max-age, no-store·no-cache 는 0, 없으면 empty")
    void cacheControl() {
        assertThat(RestTemplateGooglePublicKeyClient.maxAge("public, max-age=19774, must-revalidate"))
                .contains(Duration.ofSeconds(19774));
        assertThat(RestTemplateGooglePublicKeyClient.maxAge("MAX-AGE=\"60\"")).contains(Duration.ofSeconds(60));
        assertThat(RestTemplateGooglePublicKeyClient.maxAge("s-maxage=100")).isEmpty();
        assertThat(RestTemplateGooglePublicKeyClient.maxAge("no-store")).contains(Duration.ZERO);
        assertThat(RestTemplateGooglePublicKeyClient.maxAge("private, no-cache, max-age=600")).contains(Duration.ZERO);
        assertThat(RestTemplateGooglePublicKeyClient.maxAge("public")).isEmpty();
        assertThat(RestTemplateGooglePublicKeyClient.maxAge(null)).isEqualTo(Optional.empty());
    }

    @Test
    @DisplayName("Google 서버 오류·빈 키 목록·JSON 아님은 GOOGLE_API_ERROR, 연결 실패는 EXTERNAL_API_TIMEOUT")
    void errors() {
        server.expect(requestTo(KEYS_URL)).andRespond(withServerError());
        server.expect(requestTo(KEYS_URL)).andRespond(withSuccess("{\"keys\":[]}", MediaType.APPLICATION_JSON));
        server.expect(requestTo(KEYS_URL)).andRespond(withSuccess("<html>", MediaType.TEXT_HTML));
        server.expect(requestTo(KEYS_URL)).andRespond(request -> {
            throw new IOException("connect timed out");
        });

        assertThatThrownBy(client::fetchPublicKeys).extracting("errorCode").isEqualTo(ErrorCode.GOOGLE_API_ERROR);
        assertThatThrownBy(client::fetchPublicKeys).extracting("errorCode").isEqualTo(ErrorCode.GOOGLE_API_ERROR);
        assertThatThrownBy(client::fetchPublicKeys).extracting("errorCode").isEqualTo(ErrorCode.GOOGLE_API_ERROR);
        assertThatThrownBy(client::fetchPublicKeys).extracting("errorCode").isEqualTo(ErrorCode.EXTERNAL_API_TIMEOUT);
    }
}

package com.Hamalog.service.oauth2;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.Hamalog.config.AppleLoginProperties;
import com.Hamalog.exception.ErrorCode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.security.PublicKey;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

@DisplayName("Apple JWKS 클라이언트 테스트 (MockRestServiceServer)")
class RestTemplateApplePublicKeyClientTest {

    private static final String KEYS_URL = "https://appleid.apple.com/auth/keys";

    private MockRestServiceServer server;
    private RestTemplateApplePublicKeyClient client;

    @BeforeEach
    void setUp() {
        RestTemplate restTemplate = new RestTemplate();
        server = MockRestServiceServer.bindTo(restTemplate).build();
        client = new RestTemplateApplePublicKeyClient(restTemplate, new ObjectMapper(), new AppleLoginProperties());
    }

    @Test
    @DisplayName("JWKS 의 RSA 키를 kid 별 공개키로 바꾸고, RSA 가 아닌 키는 건너뛴다")
    void parsesRsaKeys() {
        server.expect(requestTo(KEYS_URL)).andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(AppleTestTokens.jwksJson(), MediaType.APPLICATION_JSON));

        Map<String, PublicKey> keys = client.fetchPublicKeys();

        assertThat(keys).containsOnlyKeys(AppleTestTokens.KID);
        assertThat(keys.get(AppleTestTokens.KID).getEncoded()).isEqualTo(AppleTestTokens.publicKey().getEncoded());
    }

    @Test
    @DisplayName("Apple 서버 오류·빈 키 목록은 APPLE_API_ERROR")
    void errors() {
        server.expect(requestTo(KEYS_URL)).andRespond(withServerError());
        server.expect(requestTo(KEYS_URL)).andRespond(withSuccess("{\"keys\":[]}", MediaType.APPLICATION_JSON));

        assertThatThrownBy(client::fetchPublicKeys).extracting("errorCode").isEqualTo(ErrorCode.APPLE_API_ERROR);
        assertThatThrownBy(client::fetchPublicKeys).extracting("errorCode").isEqualTo(ErrorCode.APPLE_API_ERROR);
    }
}

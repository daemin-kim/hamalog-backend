package com.Hamalog.service.oauth2;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.Hamalog.config.KakaoLoginProperties;
import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.SocketTimeoutException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

/**
 * 실제 네트워크 대신 MockRestServiceServer 로 카카오 응답을 흉내 낸다.
 */
@DisplayName("RestTemplate 카카오 API 클라이언트 테스트")
class RestTemplateKakaoApiClientTest {

    private static final String BASE = "https://kapi.kakao.com";

    private MockRestServiceServer server;
    private RestTemplateKakaoApiClient client;

    @BeforeEach
    void setUp() {
        RestTemplate restTemplate = new RestTemplate();
        server = MockRestServiceServer.bindTo(restTemplate).build();
        KakaoLoginProperties properties = new KakaoLoginProperties();
        client = new RestTemplateKakaoApiClient(restTemplate, new ObjectMapper(), properties);
    }

    @Test
    @DisplayName("토큰 정보: Bearer 헤더로 호출하고 id·app_id 를 읽는다")
    void fetchTokenInfo() {
        server.expect(requestTo(BASE + "/v1/user/access_token_info"))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("Authorization", "Bearer tkn"))
                .andRespond(withSuccess("{\"id\":42,\"expires_in\":7199,\"app_id\":1234567}", MediaType.APPLICATION_JSON));

        KakaoTokenInfo info = client.fetchTokenInfo("tkn");

        assertThat(info).isEqualTo(new KakaoTokenInfo(42L, 1234567L, 7199L));
        server.verify();
    }

    @Test
    @DisplayName("사용자 정보: kakao_account.profile.nickname 을 읽는다")
    void fetchUserInfo() {
        server.expect(requestTo(BASE + "/v2/user/me"))
                .andExpect(header("Authorization", "Bearer tkn"))
                .andRespond(withSuccess("""
                        {"id":42,"connected_at":"2026-11-29T00:00:00Z",
                         "kakao_account":{"profile_nickname_needs_agreement":false,"profile":{"nickname":"하마"}}}
                        """, MediaType.APPLICATION_JSON));

        assertThat(client.fetchUserInfo("tkn")).isEqualTo(new KakaoUserInfo(42L, "하마"));
    }

    @Test
    @DisplayName("사용자 정보: 닉네임 제공에 동의하지 않았으면 null")
    void fetchUserInfo_withoutNickname() {
        server.expect(requestTo(BASE + "/v2/user/me"))
                .andRespond(withSuccess("{\"id\":42,\"kakao_account\":{}}", MediaType.APPLICATION_JSON));

        assertThat(client.fetchUserInfo("tkn").nickname()).isNull();
    }

    @Test
    @DisplayName("카카오가 401 을 주면 KAKAO_TOKEN_INVALID")
    void unauthorized_mapsToTokenInvalid() {
        server.expect(requestTo(BASE + "/v1/user/access_token_info"))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED)
                        .body("{\"msg\":\"this access token does not exist\",\"code\":-401}")
                        .contentType(MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.fetchTokenInfo("expired"))
                .isInstanceOf(CustomException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.KAKAO_TOKEN_INVALID);
    }

    @Test
    @DisplayName("카카오 5xx 는 KAKAO_API_ERROR")
    void serverError_mapsToApiError() {
        server.expect(requestTo(BASE + "/v2/user/me")).andRespond(withServerError());

        assertThatThrownBy(() -> client.fetchUserInfo("tkn"))
                .isInstanceOf(CustomException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.KAKAO_API_ERROR);
    }

    @Test
    @DisplayName("연결 실패·시간 초과는 EXTERNAL_API_TIMEOUT")
    void ioError_mapsToTimeout() {
        server.expect(requestTo(BASE + "/v2/user/me")).andRespond(withException(new SocketTimeoutException("timeout")));

        assertThatThrownBy(() -> client.fetchUserInfo("tkn"))
                .isInstanceOf(CustomException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.EXTERNAL_API_TIMEOUT);
    }

    @Test
    @DisplayName("응답에 app_id 가 없거나 JSON 이 아니면 KAKAO_API_ERROR")
    void malformedResponse_mapsToApiError() {
        server.expect(requestTo(BASE + "/v1/user/access_token_info"))
                .andRespond(withSuccess("{\"id\":42}", MediaType.APPLICATION_JSON));
        server.expect(requestTo(BASE + "/v2/user/me"))
                .andRespond(withSuccess("not-json", MediaType.TEXT_PLAIN));

        assertThatThrownBy(() -> client.fetchTokenInfo("tkn"))
                .extracting("errorCode").isEqualTo(ErrorCode.KAKAO_API_ERROR);
        assertThatThrownBy(() -> client.fetchUserInfo("tkn"))
                .extracting("errorCode").isEqualTo(ErrorCode.KAKAO_API_ERROR);
    }
}

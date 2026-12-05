package com.Hamalog.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.RestTemplate;

@ExtendWith(OutputCaptureExtension.class)
@DisplayName("RestTemplateConfig.OAuth2ResponseErrorHandler - 외부 API(Google 공개키 등) 오류 응답")
class OAuth2ResponseErrorHandlerTest {

    private final RestTemplate restTemplate = new RestTemplate();
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(restTemplate).build();

    {
        restTemplate.setErrorHandler(new RestTemplateConfig.OAuth2ResponseErrorHandler());
    }

    @Test
    @DisplayName("4xx 는 로그를 남기고 HttpClientErrorException (RestTemplate 이 이 핸들러를 실제로 부른다)")
    void clientErrorIsLoggedAndThrown(CapturedOutput output) {
        server.expect(requestTo("https://www.googleapis.com/oauth2/v3/certs"))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED));

        assertThatThrownBy(() -> restTemplate.getForObject("https://www.googleapis.com/oauth2/v3/certs", String.class))
                .isInstanceOf(HttpClientErrorException.Unauthorized.class);
        assertThat(output).contains("[OAUTH2_HTTP] Upstream error method=GET uri=https://www.googleapis.com/oauth2/v3/certs status=401");
    }

    @Test
    @DisplayName("5xx 는 HttpServerErrorException")
    void serverErrorIsThrown() {
        server.expect(requestTo("https://www.googleapis.com/oauth2/v3/certs"))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));

        assertThatThrownBy(() -> restTemplate.getForObject("https://www.googleapis.com/oauth2/v3/certs", String.class))
                .isInstanceOf(HttpServerErrorException.ServiceUnavailable.class);
    }
}

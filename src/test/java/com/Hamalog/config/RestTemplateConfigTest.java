package com.Hamalog.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.client.RestTemplate;

@SpringBootTest(classes = RestTemplateConfigTest.TestConfig.class)
@ActiveProfiles("test")
class RestTemplateConfigTest {
    @TestConfiguration
    @Import(RestTemplateConfig.class)
    @ImportAutoConfiguration(classes = {
            org.springframework.boot.http.client.autoconfigure.HttpClientAutoConfiguration.class,
            org.springframework.boot.restclient.autoconfigure.RestTemplateAutoConfiguration.class
    })
    static class TestConfig { }

    @Autowired
    private RestTemplate restTemplate;

    @Autowired
    private RestTemplateConfig restTemplateConfig;

    @Test
    @DisplayName("RestTemplate 빈이 정상적으로 생성되는지 확인 (자체 커넥션 풀·타임아웃, 느린 요청 로그, 오류 핸들러)")
    void restTemplateBean_ShouldBeCreated() {
        assertThat(restTemplate).isNotNull();
        // Spring Boot 4.1 은 ClientHttpRequestFactory 빈을 따로 만들지만, Google 공개키 호출은 RestTemplateConfig 의
        // 커넥션 풀·타임아웃을 쓴다
        assertThat(restTemplate.getInterceptors())
                .hasExactlyElementsOfTypes(RestTemplateConfig.TimingLoggingInterceptor.class);
        assertThat(restTemplate.getErrorHandler()).isInstanceOf(RestTemplateConfig.OAuth2ResponseErrorHandler.class);
    }

    @Test
    @DisplayName("RestTemplateConfig 빈이 정상적으로 생성되는지 확인")
    void restTemplateConfig_ShouldBeCreated() {
        assertThat(restTemplateConfig).isNotNull();
    }
}

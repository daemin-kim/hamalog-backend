package com.Hamalog.service.alert;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.Hamalog.config.AlertProperties;
import com.Hamalog.handler.ErrorSeverity;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.http.HttpEntity;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.client.RestTemplate;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = org.mockito.quality.Strictness.LENIENT)
@DisplayName("DiscordAlertService 테스트")
class DiscordAlertServiceTest {

    private DiscordAlertService discordAlertService;

    @Mock
    private RestTemplate restTemplate;

    @Mock
    private RedisTemplate<String, Object> redisTemplate;

    @Mock
    private ValueOperations<String, Object> valueOperations;

    private AlertProperties alertProperties;

    @BeforeEach
    void setUp() {
        lenient().when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        lenient().when(valueOperations.increment(anyString())).thenReturn(1L);
        lenient().when(redisTemplate.expire(anyString(), anyLong(), any(TimeUnit.class))).thenReturn(true);
    }

    @Nested
    @DisplayName("서버 에러 알림")
    class ServerErrorAlert {

        @Test
        @DisplayName("성공: CRITICAL 에러 발생 시 Discord 알림 발송")
        void sendCriticalErrorAlert() {
            // given
            alertProperties = createAlertProperties(true, "https://error.webhook", ErrorSeverity.HIGH);
            discordAlertService = new DiscordAlertService(alertProperties, restTemplate, redisTemplate);

            Exception exception = new RuntimeException("Critical system error");
            MockHttpServletRequest request = new MockHttpServletRequest();
            request.setMethod("GET");
            request.setRequestURI("/api/test");

            when(restTemplate.postForEntity(anyString(), any(HttpEntity.class), eq(String.class)))
                    .thenReturn(ResponseEntity.ok(""));

            // when
            discordAlertService.sendServerErrorAlert(exception, AlertRequest.from(request), ErrorSeverity.CRITICAL);

            // then
            verify(restTemplate).postForEntity(
                    eq("https://error.webhook"),
                    any(HttpEntity.class),
                    eq(String.class)
            );
        }

        @Test
        @DisplayName("성공: HIGH 에러 발생 시 Discord 알림 발송")
        void sendHighErrorAlert() {
            // given
            alertProperties = createAlertProperties(true, "https://error.webhook", ErrorSeverity.HIGH);
            discordAlertService = new DiscordAlertService(alertProperties, restTemplate, redisTemplate);

            Exception exception = new SecurityException("Security violation");
            MockHttpServletRequest request = new MockHttpServletRequest();
            request.setMethod("POST");
            request.setRequestURI("/api/auth/login");

            when(restTemplate.postForEntity(anyString(), any(HttpEntity.class), eq(String.class)))
                    .thenReturn(ResponseEntity.ok(""));

            // when
            discordAlertService.sendServerErrorAlert(exception, AlertRequest.from(request), ErrorSeverity.HIGH);

            // then
            verify(restTemplate).postForEntity(anyString(), any(HttpEntity.class), eq(String.class));
        }

        @Test
        @DisplayName("스킵: minSeverity보다 낮은 심각도는 알림 발송하지 않음")
        void skipLowSeverityAlert() {
            // given
            alertProperties = createAlertProperties(true, "https://error.webhook", ErrorSeverity.HIGH);
            discordAlertService = new DiscordAlertService(alertProperties, restTemplate, redisTemplate);

            Exception exception = new IllegalArgumentException("Validation error");
            MockHttpServletRequest request = new MockHttpServletRequest();

            // when
            discordAlertService.sendServerErrorAlert(exception, AlertRequest.from(request), ErrorSeverity.MEDIUM);

            // then
            verifyNoInteractions(restTemplate);
        }

        @Test
        @DisplayName("스킵: 웹훅 URL이 설정되지 않으면 알림 발송하지 않음")
        void skipWhenWebhookNotConfigured() {
            // given
            alertProperties = createAlertProperties(true, "", ErrorSeverity.HIGH);
            discordAlertService = new DiscordAlertService(alertProperties, restTemplate, redisTemplate);

            Exception exception = new RuntimeException("Error");
            MockHttpServletRequest request = new MockHttpServletRequest();

            // when
            discordAlertService.sendServerErrorAlert(exception, AlertRequest.from(request), ErrorSeverity.CRITICAL);

            // then
            verifyNoInteractions(restTemplate);
        }
    }

    @Nested
    @DisplayName("요청 정보 (비동기 전에 복사)")
    class RequestSnapshot {

        @Test
        @DisplayName("요청 스레드에서 복사한 메서드·경로·traceId 로 알림을 만든다 - 요청 객체가 재사용돼 바뀌어도 그대로")
        void usesSnapshotTakenOnRequestThread() {
            alertProperties = createAlertProperties(true, "https://error.webhook", ErrorSeverity.HIGH);
            discordAlertService = new DiscordAlertService(alertProperties, restTemplate, redisTemplate);
            when(restTemplate.postForEntity(anyString(), any(HttpEntity.class), eq(String.class)))
                    .thenReturn(ResponseEntity.ok(""));

            MockHttpServletRequest request = new MockHttpServletRequest("PUT", "/medication-doses/1/2/2026-11-29");
            request.setQueryString("date=2026-11-29");
            org.slf4j.MDC.put(com.Hamalog.logging.MDCUtil.CORRELATION_ID, "trace-123");
            AlertRequest snapshot;
            try {
                snapshot = AlertRequest.from(request);
            } finally {
                org.slf4j.MDC.remove(com.Hamalog.logging.MDCUtil.CORRELATION_ID);
            }
            // 요청이 끝나 컨테이너가 객체를 다른 요청에 재사용한 상황
            request.setMethod("GET");
            request.setRequestURI("/other");
            request.setQueryString(null);

            discordAlertService.sendServerErrorAlert(new RuntimeException("boom"), snapshot, ErrorSeverity.CRITICAL);

            org.mockito.ArgumentCaptor<HttpEntity> captor = org.mockito.ArgumentCaptor.forClass(HttpEntity.class);
            verify(restTemplate).postForEntity(eq("https://error.webhook"), captor.capture(), eq(String.class));
            org.assertj.core.api.Assertions.assertThat(String.valueOf(captor.getValue().getBody()))
                    .contains("PUT /medication-doses/1/2/2026-11-29")
                    .contains("trace-123")
                    .doesNotContain("/other");
        }

        @Test
        @DisplayName("외부로는 예외 클래스·경로·traceId 만: 예외 메시지·스택 트레이스·쿼리(검색어 등)는 보내지 않는다")
        void sendsOnlyClassPathAndTraceId() {
            alertProperties = createAlertProperties(true, "https://error.webhook", ErrorSeverity.HIGH);
            discordAlertService = new DiscordAlertService(alertProperties, restTemplate, redisTemplate);
            when(restTemplate.postForEntity(anyString(), any(HttpEntity.class), eq(String.class)))
                    .thenReturn(ResponseEntity.ok(""));
            MockHttpServletRequest request = new MockHttpServletRequest("GET", "/medication-schedule/search");
            request.setQueryString("keyword=%ED%83%80%EC%9D%B4%EB%A0%88%EB%86%80&page=0");

            discordAlertService.sendServerErrorAlert(
                    new IllegalStateException("Duplicate entry 'victim@example.com' for key 'member.login_id'"),
                    AlertRequest.from(request), ErrorSeverity.CRITICAL);

            org.mockito.ArgumentCaptor<HttpEntity> captor = org.mockito.ArgumentCaptor.forClass(HttpEntity.class);
            verify(restTemplate).postForEntity(eq("https://error.webhook"), captor.capture(), eq(String.class));
            org.assertj.core.api.Assertions.assertThat(String.valueOf(captor.getValue().getBody()))
                    .contains("java.lang.IllegalStateException")
                    .contains("GET /medication-schedule/search")
                    .doesNotContain("victim@example.com")
                    .doesNotContain("Duplicate entry")
                    .doesNotContain("keyword")
                    .doesNotContain("DiscordAlertServiceTest.java");
            org.assertj.core.api.Assertions.assertThat(AlertRequest.from(request).describe())
                    .isEqualTo("GET /medication-schedule/search");
        }

        @Test
        @DisplayName("요청 정보가 없으면 N/A")
        void noRequest() {
            org.assertj.core.api.Assertions.assertThat(AlertRequest.from(null).describe()).isEqualTo("N/A");
            org.assertj.core.api.Assertions.assertThat(new AlertRequest("GET", "/a", null).describe()).isEqualTo("GET /a");
        }
    }

    @Nested
    @DisplayName("Rate Limiting")
    class RateLimiting {

        @Test
        @DisplayName("Rate limit 초과 시 알림 발송하지 않음")
        void rateLimitExceeded() {
            // given
            alertProperties = createAlertProperties(true, "https://error.webhook", ErrorSeverity.HIGH, 5);
            discordAlertService = new DiscordAlertService(alertProperties, restTemplate, redisTemplate);

            // Rate limit 초과 상황 시뮬레이션
            when(valueOperations.increment(anyString())).thenReturn(6L);

            Exception exception = new RuntimeException("Error");
            MockHttpServletRequest request = new MockHttpServletRequest();

            // when
            discordAlertService.sendServerErrorAlert(exception, AlertRequest.from(request), ErrorSeverity.CRITICAL);

            // then
            verifyNoInteractions(restTemplate);
        }

        @Test
        @DisplayName("Rate limit 이내 시 알림 정상 발송")
        void withinRateLimit() {
            // given
            alertProperties = createAlertProperties(true, "https://error.webhook", ErrorSeverity.HIGH, 10);
            discordAlertService = new DiscordAlertService(alertProperties, restTemplate, redisTemplate);

            when(valueOperations.increment(anyString())).thenReturn(5L);
            when(restTemplate.postForEntity(anyString(), any(HttpEntity.class), eq(String.class)))
                    .thenReturn(ResponseEntity.ok(""));

            Exception exception = new RuntimeException("Error");
            MockHttpServletRequest request = new MockHttpServletRequest();

            // when
            discordAlertService.sendServerErrorAlert(exception, AlertRequest.from(request), ErrorSeverity.CRITICAL);

            // then
            verify(restTemplate).postForEntity(anyString(), any(HttpEntity.class), eq(String.class));
        }
    }

    // ==================== Helper Methods ====================

    private AlertProperties createAlertProperties(
            boolean enabled, String errorUrl, ErrorSeverity minSeverity) {
        return createAlertProperties(enabled, errorUrl, minSeverity, 10);
    }

    private AlertProperties createAlertProperties(
            boolean enabled, String errorUrl, ErrorSeverity minSeverity, int maxAlertsPerHour) {
        return new AlertProperties(
                new AlertProperties.DiscordConfig(enabled, errorUrl, minSeverity),
                new AlertProperties.RateLimitConfig(maxAlertsPerHour, 3600)
        );
    }
}

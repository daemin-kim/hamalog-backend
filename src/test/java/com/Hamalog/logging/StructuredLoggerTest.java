package com.Hamalog.logging;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.Hamalog.logging.events.ApiEvent;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

@DisplayName("StructuredLogger 테스트")
class StructuredLoggerTest {

    private final StructuredLogger structuredLogger = new StructuredLogger();
    private Logger logger;
    private ListAppender<ILoggingEvent> appender;

    @BeforeEach
    void setUp() {
        logger = (Logger) LoggerFactory.getLogger(StructuredLogger.class);
        appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
    }

    @AfterEach
    void tearDown() {
        logger.detachAppender(appender);
        MDC.clear();
    }

    private ApiEvent apiEvent(int status, String userId) {
        Map<String, Object> parameters = new HashMap<>();
        parameters.put("headers", new HashMap<>(Map.of("Authorization", "Bearer secret-token", "Accept", "*/*")));
        return ApiEvent.builder()
                .httpMethod("POST")
                .path("/medication-schedule")
                .userId(userId)
                .ipAddress("192.168.1.1")
                .userAgent("Hamalog/1.0 (iOS)")
                .durationMs(25)
                .statusCode(status)
                .requestType("EXTERNAL")
                .parameters(parameters)
                .build();
    }

    @Nested
    @DisplayName("요청 로그")
    class ApiLog {

        @Test
        @DisplayName("성공: 한 줄 key=value 로 남기고 공백이 있는 값은 따옴표로 감싼다")
        void success_singleKeyValueLine() {
            // when
            structuredLogger.api(apiEvent(201, "42"));

            // then
            assertThat(appender.list).hasSize(1);
            ILoggingEvent event = appender.list.get(0);
            assertThat(event.getLevel()).isEqualTo(Level.INFO);
            assertThat(event.getFormattedMessage())
                    .startsWith("API method=POST path=/medication-schedule status=201 duration_ms=25 user_id=42 ip=192.168.1.1")
                    .contains("user_agent=\"Hamalog/1.0 (iOS)\"")
                    .contains("request_type=EXTERNAL")
                    .doesNotContain("\n");
        }

        @Test
        @DisplayName("성공: 이메일 로그인 ID 와 Authorization 헤더는 가린다")
        void success_masksSensitiveValues() {
            // when
            structuredLogger.api(apiEvent(200, "user@example.com"));

            // then
            String message = appender.list.get(0).getFormattedMessage();
            assertThat(message).contains("user_id=***").doesNotContain("user@example.com");
            assertThat(message).doesNotContain("secret-token");
        }

        @Test
        @DisplayName("성공: 상태 코드에 따라 4xx 는 WARN, 5xx 는 ERROR")
        void success_levelByStatus() {
            // when
            structuredLogger.api(apiEvent(404, "42"));
            structuredLogger.api(apiEvent(503, "42"));

            // then
            assertThat(appender.list).extracting(ILoggingEvent::getLevel).containsExactly(Level.WARN, Level.ERROR);
        }

        @Test
        @DisplayName("성공: 호출한 쪽의 MDC 를 지우거나 바꾸지 않는다")
        void success_keepsCallerMdc() {
            // given
            MDC.put(MDCUtil.REQUEST_ID, "req-1");
            MDC.put("security.clientIp", "10.0.0.1");

            // when
            structuredLogger.api(apiEvent(200, "42"));

            // then
            assertThat(MDC.getCopyOfContextMap())
                    .containsExactlyInAnyOrderEntriesOf(Map.of(MDCUtil.REQUEST_ID, "req-1", "security.clientIp", "10.0.0.1"));
        }
    }

    @Nested
    @DisplayName("예외 로그")
    class ErrorLog {

        @Test
        @DisplayName("성공: 예외를 throwable 로 넘기고 스택 트레이스 문자열·null 값은 줄에서 뺀다")
        void success_passesThrowableAndSkipsStackTrace() {
            // given
            RuntimeException ex = new IllegalStateException("boom");
            Map<String, Object> context = new HashMap<>();
            context.put("error_severity", "HIGH");
            context.put("request_path", "/auth/login");
            context.put("stack_trace", "java.lang.IllegalStateException: boom\n\tat ...");
            context.put("session_id", null);

            // when
            structuredLogger.error("처리 실패", ex, context);

            // then
            ILoggingEvent event = appender.list.get(0);
            assertThat(event.getLevel()).isEqualTo(Level.ERROR);
            assertThat(event.getThrowableProxy().getMessage()).isEqualTo("boom");
            assertThat(event.getFormattedMessage())
                    .startsWith("ERROR message=\"처리 실패\" error_type=IllegalStateException")
                    .contains("error_severity=HIGH", "request_path=/auth/login")
                    .doesNotContain("stack_trace", "session_id");
        }

        @Test
        @DisplayName("성공: 값의 줄바꿈은 이스케이프해 로그 줄을 쪼개지 않는다")
        void success_escapesNewlines() {
            // when
            structuredLogger.error("line1\nline2", new RuntimeException("x"), null);

            // then
            assertThat(appender.list.get(0).getFormattedMessage())
                    .contains("message=line1\\nline2")
                    .doesNotContain("\n");
        }
    }
}

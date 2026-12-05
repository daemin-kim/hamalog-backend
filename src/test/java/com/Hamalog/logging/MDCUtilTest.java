package com.Hamalog.logging;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

@DisplayName("MDCUtil 테스트")
class MDCUtilTest {

    @BeforeEach
    void setUp() {
        MDC.clear();
    }

    @AfterEach
    void tearDown() {
        MDC.clear();
    }

    @Test
    @DisplayName("오류 맥락: 예외 종류와 메시지를 넣는다")
    void addErrorContext_WithThrowable_SetsErrorInfo() {
        MDCUtil.addErrorContext(new IllegalArgumentException("Invalid input: value must be positive"));

        assertThat(MDC.get(MDCUtil.ERROR_TYPE)).isEqualTo("IllegalArgumentException");
        assertThat(MDC.get(MDCUtil.ERROR_MESSAGE)).isEqualTo("Invalid input: value must be positive");
    }

    @Test
    @DisplayName("오류 맥락: 예외가 없으면 아무것도 넣지 않는다")
    void addErrorContext_WithNullThrowable_DoesNothing() {
        MDCUtil.addErrorContext(null);

        assertThat(MDC.get(MDCUtil.ERROR_TYPE)).isNull();
        assertThat(MDC.get(MDCUtil.ERROR_MESSAGE)).isNull();
    }

    @Test
    @DisplayName("오류 맥락: 메시지가 없으면 'No error message', 줄바꿈은 공백으로, 500자 넘으면 자른다 (로그 주입 방지)")
    void addErrorContext_SanitizesMessage() {
        MDCUtil.addErrorContext(new RuntimeException((String) null));
        assertThat(MDC.get(MDCUtil.ERROR_MESSAGE)).isEqualTo("No error message");

        MDCUtil.addErrorContext(new RuntimeException("line1\nline2\r\tend"));
        assertThat(MDC.get(MDCUtil.ERROR_MESSAGE)).isEqualTo("line1 line2  end");

        MDCUtil.addErrorContext(new RuntimeException("x".repeat(600)));
        assertThat(MDC.get(MDCUtil.ERROR_MESSAGE)).hasSize(503).endsWith("...");
    }

    @Test
    @DisplayName("오류 맥락 빼기: 오류 키만 빼고 다른 값은 둔다")
    void clearErrorContext_KeepsOtherEntries() {
        MDCUtil.addErrorContext(new RuntimeException("Test error"));
        MDC.put(MDCUtil.CORRELATION_ID, "trace-1");

        MDCUtil.clearErrorContext();

        assertThat(MDC.get(MDCUtil.ERROR_TYPE)).isNull();
        assertThat(MDC.get(MDCUtil.ERROR_MESSAGE)).isNull();
        assertThat(MDC.get(MDCUtil.CORRELATION_ID)).isEqualTo("trace-1");
    }

    @Test
    @DisplayName("put·get: 키·값이 모두 있을 때만 넣는다")
    void putAndGet() {
        MDCUtil.put("testKey", "testValue");
        MDCUtil.put(null, "value");
        MDCUtil.put("nullValue", null);

        assertThat(MDCUtil.get("testKey")).isEqualTo("testValue");
        assertThat(MDCUtil.get("nullValue")).isNull();
        assertThat(MDCUtil.get("nonExistentKey")).isNull();
        assertThat(MDC.getCopyOfContextMap()).containsOnlyKeys("testKey");
    }
}

package com.Hamalog.logging;

import org.slf4j.MDC;

/**
 * MDC 키와 오류 맥락 도우미.
 *
 * <p>요청 맥락(correlationId·requestId)은 {@link RequestLoggingFilter} 가 넣고 뺀다. 이 클래스는 키 이름과,
 * 예외 처리기가 오류 종류·메시지를 잠깐 넣었다 빼는 도우미만 둔다 (예전 요청·업무·성능 맥락 초기화 메서드는 부르는 곳이 없어 지웠다).
 */
public final class MDCUtil {

    public static final String CORRELATION_ID = "correlationId";
    public static final String REQUEST_ID = "requestId";
    public static final String USER_ID = "userId";
    public static final String SESSION_ID = "sessionId";
    public static final String HOSTNAME = "hostname";
    public static final String ERROR_TYPE = "errorType";
    public static final String ERROR_MESSAGE = "errorMessage";

    private static final int MAX_ERROR_MESSAGE_LENGTH = 500;

    private MDCUtil() {
    }

    /**
     * 오류 종류·메시지를 MDC 에 넣는다 (메시지는 줄바꿈을 없애고 500자로 자름 - 로그 주입 방지)
     */
    public static void addErrorContext(Throwable throwable) {
        if (throwable != null) {
            MDC.put(ERROR_TYPE, throwable.getClass().getSimpleName());
            MDC.put(ERROR_MESSAGE, sanitizeErrorMessage(throwable.getMessage()));
        }
    }

    /**
     * 키·값이 모두 있을 때만 넣는다
     */
    public static void put(String key, String value) {
        if (key != null && value != null) {
            MDC.put(key, value);
        }
    }

    public static String get(String key) {
        return MDC.get(key);
    }

    /**
     * {@link #addErrorContext} 로 넣은 오류 맥락을 뺀다
     */
    public static void clearErrorContext() {
        MDC.remove(ERROR_TYPE);
        MDC.remove(ERROR_MESSAGE);
    }

    private static String sanitizeErrorMessage(String errorMessage) {
        if (errorMessage == null || errorMessage.trim().isEmpty()) {
            return "No error message";
        }
        String sanitized = errorMessage.replaceAll("[\\r\\n\\t]", " ").trim();
        return sanitized.length() > MAX_ERROR_MESSAGE_LENGTH
                ? sanitized.substring(0, MAX_ERROR_MESSAGE_LENGTH) + "..."
                : sanitized;
    }
}

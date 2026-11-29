package com.Hamalog.logging;

/**
 * 로깅 관련 공용 상수 (요청 속성 이름, 상관관계 ID 헤더)
 */
public final class LoggingConstants {

    private LoggingConstants() {
    }

    public static final String RESPONSE_STATUS_ATTRIBUTE = "hamalog.response.status";
    public static final String API_EVENT_LOGGED_ATTRIBUTE = "hamalog.logging.api.event.logged";
    public static final String CORRELATION_ID_HEADER = "X-Correlation-Id";
}

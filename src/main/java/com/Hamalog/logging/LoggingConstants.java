package com.Hamalog.logging;

/**
 * 로깅 관련 공용 상수 (요청 속성 이름, 상관관계 ID 헤더)
 */
public final class LoggingConstants {

    private LoggingConstants() {
    }

    public static final String RESPONSE_STATUS_ATTRIBUTE = "hamalog.response.status";
    public static final String API_EVENT_LOGGED_ATTRIBUTE = "hamalog.logging.api.event.logged";
    /**
     * 인증된 요청의 로그용 주체 ("memberId:15") - JWT 필터가 남기고 요청 로그 필터가 체인을 마친 뒤 읽는다.
     * 요청 로그 필터는 보안 필터보다 앞에서 돌아 SecurityContext 로는 늘 anonymous 였다.
     */
    public static final String AUTHENTICATED_PRINCIPAL_ATTRIBUTE = "hamalog.logging.principal";
    public static final String CORRELATION_ID_HEADER = "X-Correlation-Id";
}

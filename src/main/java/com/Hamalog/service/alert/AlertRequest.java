package com.Hamalog.service.alert;

import com.Hamalog.logging.MDCUtil;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.MDC;

/**
 * 알림에 넣을 요청 정보 (요청 스레드에서 미리 복사한 값)
 *
 * <p>알림은 비동기(@Async)로 보낸다. HttpServletRequest 는 요청이 끝나면 컨테이너가 재사용·정리하므로
 * 다른 스레드에서 읽으면 다른 요청의 값이나 null 이 나온다. 그래서 요청 스레드에서 필요한 값만 복사해 넘긴다.
 *
 * <p>외부 서비스(Discord)로 나가므로 <b>경로와 추적 ID 만</b> 담는다. 쿼리 문자열(날짜·검색어 등)은 싣지 않는다 —
 * 자세한 내용은 traceId 로 서버 로그에서 찾는다.
 *
 * @param method  HTTP 메서드
 * @param uri     요청 경로 (쿼리 제외)
 * @param traceId 에러 응답의 traceId 와 같은 값 (MDC correlationId, 없으면 null)
 */
public record AlertRequest(String method, String uri, String traceId) {

    public static final AlertRequest NONE = new AlertRequest(null, null, null);

    public static AlertRequest from(HttpServletRequest request) {
        if (request == null) {
            return NONE;
        }
        return new AlertRequest(request.getMethod(), request.getRequestURI(), MDC.get(MDCUtil.CORRELATION_ID));
    }

    /** "GET /path" (요청 정보가 없으면 N/A) */
    public String describe() {
        if (uri == null) {
            return "N/A";
        }
        return String.format("%s %s", method, uri);
    }
}

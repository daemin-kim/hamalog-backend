package com.Hamalog.service.alert;

import com.Hamalog.logging.SensitiveDataMasker;
import jakarta.servlet.http.HttpServletRequest;

/**
 * 알림에 넣을 요청 정보 (요청 스레드에서 미리 복사한 값)
 *
 * <p>알림은 비동기(@Async)로 보낸다. HttpServletRequest 는 요청이 끝나면 컨테이너가 재사용·정리하므로
 * 다른 스레드에서 읽으면 다른 요청의 값이나 null 이 나온다. 그래서 요청 스레드에서 필요한 값만 복사해 넘긴다.
 *
 * @param method HTTP 메서드
 * @param uri    요청 경로
 * @param query  쿼리 문자열 (없으면 null, 검색어 같은 자유 텍스트 값은 가림)
 */
public record AlertRequest(String method, String uri, String query) {

    public static final AlertRequest NONE = new AlertRequest(null, null, null);

    public static AlertRequest from(HttpServletRequest request) {
        if (request == null) {
            return NONE;
        }
        return new AlertRequest(request.getMethod(), request.getRequestURI(),
                SensitiveDataMasker.maskQueryString(request.getQueryString()));
    }

    /** "GET /path?query" (요청 정보가 없으면 N/A) */
    public String describe() {
        if (uri == null) {
            return "N/A";
        }
        return query != null ? String.format("%s %s?%s", method, uri, query) : String.format("%s %s", method, uri);
    }
}

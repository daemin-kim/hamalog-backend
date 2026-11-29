package com.Hamalog.exception;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.HttpStatus;

/**
 * 에러 응답 details·응답 헤더를 함께 싣는 예외 (HTTP 상태는 {@link ErrorCode#getHttpStatus()}).
 *
 * <p>GlobalExceptionHandler 는 CustomException 의 details·헤더를 싣지 않는다. 403 ACCOUNT_DELETION_SCHEDULED
 * (details.deletionDueAt·restoreToken), 429 LOGIN_TEMPORARILY_LOCKED (details.retryAfterMinutes + Retry-After) 처럼
 * 추가 정보가 필요한 에러는 이 예외로 던지고 {@code DetailedCustomExceptionHandler} 가 표준 ErrorResponse 로 바꾼다.
 * 필터 단계에서는 {@code SecurityErrorResponseWriter.write(request, response, ex)} 로 같은 모양을 쓴다.
 */
public class DetailedCustomException extends CustomException {

    private final Map<String, Object> details;
    private final Map<String, String> headers;

    public DetailedCustomException(ErrorCode errorCode) {
        this(errorCode, null, null);
    }

    public DetailedCustomException(ErrorCode errorCode, Map<String, Object> details, Map<String, String> headers) {
        super(errorCode);
        this.details = details == null ? null : Collections.unmodifiableMap(new LinkedHashMap<>(details));
        this.headers = headers == null ? Map.of() : Map.copyOf(headers);
    }

    public HttpStatus getStatus() {
        return getErrorCode().getHttpStatus();
    }

    /** 에러 응답 details (없으면 null → 응답에서 빠진다) */
    public Map<String, Object> getDetails() {
        return details;
    }

    /** 에러 응답에 함께 실을 헤더 (예: Retry-After) */
    public Map<String, String> getHeaders() {
        return headers;
    }
}

package com.Hamalog.exception;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.HttpStatus;

/**
 * HTTP 상태·에러 응답 details·응답 헤더를 직접 정하는 예외.
 *
 * <p>{@link CustomException} 의 HTTP 상태는 GlobalExceptionHandler 가 ErrorCode 마다 정하고, 모르는 코드는 400 이 된다.
 * 400 이 아닌 새 에러(403 ACCOUNT_DELETION_SCHEDULED, 429 LOGIN_TEMPORARILY_LOCKED 등)나 details·Retry-After 가
 * 필요한 에러는 이 예외로 던지고 {@code StatusCustomExceptionHandler} 가 표준 ErrorResponse 로 바꾼다.
 */
public class StatusCustomException extends CustomException {

    private final HttpStatus status;
    private final Map<String, Object> details;
    private final Map<String, String> headers;

    public StatusCustomException(ErrorCode errorCode, HttpStatus status) {
        this(errorCode, status, null, null);
    }

    public StatusCustomException(
            ErrorCode errorCode, HttpStatus status, Map<String, Object> details, Map<String, String> headers) {
        super(errorCode);
        this.status = status;
        this.details = details == null ? null : Collections.unmodifiableMap(new LinkedHashMap<>(details));
        this.headers = headers == null ? Map.of() : Map.copyOf(headers);
    }

    public HttpStatus getStatus() {
        return status;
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

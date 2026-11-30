package com.Hamalog.handler;

import com.Hamalog.logging.MDCUtil;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import java.time.LocalDateTime;
import java.util.Map;
import org.springframework.http.HttpStatus;

/**
 * 에러 응답 DTO
 * REST API 에러 응답의 표준 형식을 정의합니다.
 *
 * <p>키 순서를 고정한다 (Jackson 3 은 기본이 알파벳순이고, 시큐리티 필터는 Spring 의 ObjectMapper 를 쓰지 않는다).
 */
@JsonPropertyOrder({"code", "message", "path", "violations", "details", "timestamp", "traceId"})
public class ErrorResponse {

    private final String code;
    private final String message;
    private final String path;
    private final Map<String, String> violations;
    private final Map<String, Object> details;
    private final LocalDateTime timestamp;
    private final String traceId;

    private ErrorResponse(
            HttpStatus status,
            String code,
            String message,
            String path,
            Map<String, String> violations,
            Map<String, Object> details,
            LocalDateTime timestamp,
            String traceId) {
        this.code = code;
        this.message = message;
        this.path = path;
        this.violations = violations;
        this.details = details;
        this.timestamp = timestamp;
        this.traceId = traceId;
    }

    public static ErrorResponse of(
            HttpStatus status, String code, String message, String path, Map<String, String> violations) {
        return of(status, code, message, path, violations, null);
    }

    /**
     * 추가 정보가 있는 에러 (예: INSUFFICIENT_COINS 의 shortfall)
     */
    public static ErrorResponse of(
            HttpStatus status, String code, String message, String path, Map<String, String> violations,
            Map<String, Object> details) {
        return new ErrorResponse(
                status,
                code,
                message,
                path,
                violations,
                details,
                LocalDateTime.now(),
                MDCUtil.get(MDCUtil.CORRELATION_ID));
    }

    public String getCode() {
        return code;
    }

    public String getMessage() {
        return message;
    }

    public String getPath() {
        return path;
    }

    public Map<String, String> getViolations() {
        return violations;
    }

    /**
     * 에러별 추가 정보 (없으면 응답에서 빠짐 - 기존 에러 응답 모양 유지)
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public Map<String, Object> getDetails() {
        return details;
    }

    public LocalDateTime getTimestamp() {
        return timestamp;
    }

    public String getTraceId() {
        return traceId;
    }
}

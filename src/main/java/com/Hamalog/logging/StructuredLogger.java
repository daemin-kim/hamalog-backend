package com.Hamalog.logging;

import com.Hamalog.logging.events.ApiEvent;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.StringJoiner;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 요청 로그(RequestLoggingFilter)와 예외 로그(GlobalExceptionHandler)를 한 줄로 남기는 로거
 *
 * <p>값은 {@link SensitiveDataMasker} 로 가린 뒤 {@code key=value} 로 이어 붙인다 (null 값은 뺀다).
 * MDC 는 바꾸지 않는다 — 요청 ID 는 로그 패턴의 {@code %X{requestId}} 가 붙이고, 호출한 쪽의 MDC 를 지우지 않는다.
 */
@Component
public class StructuredLogger {

    private static final Logger log = LoggerFactory.getLogger(StructuredLogger.class);

    /** 예외 객체를 로거에 함께 넘기므로 스택 트레이스 문자열은 줄에 다시 넣지 않는다 */
    private static final Set<String> SKIPPED_KEYS = Set.of("stack_trace", "error_stack_trace");

    /**
     * HTTP 요청 한 건 (5xx ERROR, 4xx WARN, 나머지 INFO)
     */
    public void api(ApiEvent event) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("method", event.getHttpMethod());
        fields.put("path", event.getPath());
        fields.put("status", event.getStatusCode());
        fields.put("duration_ms", event.getDurationMs());
        fields.put("user_id", event.getUserId());
        fields.put("ip", event.getIpAddress());
        fields.put("user_agent", event.getUserAgent());
        fields.put("request_type", event.getRequestType());
        fields.put("parameters", SensitiveDataMasker.maskHeadersIfPresent(event.getParameters()));

        String line = format("API", fields);
        int status = event.getStatusCode();
        if (status >= 500) {
            log.error(line);
        } else if (status >= 400) {
            log.warn(line);
        } else {
            log.info(line);
        }
    }

    /**
     * 처리한 예외 한 건 (스택 트레이스는 로거가 throwable 로 남긴다)
     */
    public void error(String message, Throwable throwable, Map<String, Object> additionalContext) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("message", message);
        fields.put("error_type", throwable != null ? throwable.getClass().getSimpleName() : null);
        if (additionalContext != null) {
            additionalContext.forEach(fields::putIfAbsent);
        }
        log.error(format("ERROR", fields), throwable);
    }

    private static String format(String type, Map<String, Object> fields) {
        SKIPPED_KEYS.forEach(fields::remove);
        fields.values().removeIf(Objects::isNull);
        SensitiveDataMasker.mask(fields);
        StringJoiner line = new StringJoiner(" ");
        line.add(type);
        fields.forEach((key, value) -> line.add(key + "=" + quoteIfNeeded(String.valueOf(value))));
        return line.toString();
    }

    /** 공백·따옴표·등호가 있으면 따옴표로 감싸고, 줄바꿈은 이스케이프해 로그 한 줄이 쪼개지지 않게 한다 */
    private static String quoteIfNeeded(String value) {
        String escaped = value.replace("\r", "\\r").replace("\n", "\\n");
        boolean needsQuotes = escaped.isEmpty() || escaped.chars()
                .anyMatch(c -> Character.isWhitespace(c) || c == '"' || c == '=');
        if (!needsQuotes) {
            return escaped;
        }
        return "\"" + escaped.replace("\"", "\\\"") + "\"";
    }
}

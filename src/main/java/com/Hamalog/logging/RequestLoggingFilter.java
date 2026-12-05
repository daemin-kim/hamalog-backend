package com.Hamalog.logging;

import com.Hamalog.logging.events.ApiEvent;
import com.Hamalog.security.SecurityContextUtils;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * HTTP 요청/응답 로깅 필터
 * 모든 API 요청에 대한 요청 로그를 한 곳에서 남깁니다 (요청당 한 줄, {@link StructuredLogger#api}).
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestLoggingFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(RequestLoggingFilter.class);
    public static final String REQUEST_ID_HEADER = "X-Request-Id";
    /** 받아 쓰는 Correlation·Request ID 형식 (UUID 포함) */
    private static final Pattern SAFE_ID = Pattern.compile("^[A-Za-z0-9-]{1,64}$");

    private final StructuredLogger structuredLogger;
    private final SecurityContextUtils securityContextUtils;

    public RequestLoggingFilter(StructuredLogger structuredLogger,
                                SecurityContextUtils securityContextUtils) {
        this.structuredLogger = structuredLogger;
        this.securityContextUtils = securityContextUtils;
    }

    private static final String ANONYMOUS = "anonymous";

    /** JWT 필터가 남긴 로그용 주체 ("memberId:15"), 인증하지 않은 요청이면 anonymous - 로그에 로그인 ID(이메일)를 남기지 않는다 */
    private static String principalOf(HttpServletRequest request) {
        Object principal = request.getAttribute(LoggingConstants.AUTHENTICATED_PRINCIPAL_ATTRIBUTE);
        return principal instanceof String value ? value : ANONYMOUS;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        return path != null && path.startsWith("/actuator");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        long start = System.currentTimeMillis();
        boolean requestFailed = false;

        // Correlation/Request ID 설정
        String correlationId = headerOrGenerate(request, LoggingConstants.CORRELATION_ID_HEADER);
        String requestId = headerOrGenerate(request, REQUEST_ID_HEADER);

        boolean putCorrelationId = MDC.get(MDCUtil.CORRELATION_ID) == null;
        boolean putRequestId = MDC.get(MDCUtil.REQUEST_ID) == null;

        if (putCorrelationId) MDC.put(MDCUtil.CORRELATION_ID, correlationId);
        if (putRequestId) MDC.put(MDCUtil.REQUEST_ID, requestId);
        MDC.put("method", request.getMethod());
        MDC.put("path", request.getRequestURI());

        response.setHeader(LoggingConstants.CORRELATION_ID_HEADER, correlationId);
        response.setHeader(REQUEST_ID_HEADER, requestId);

        String user = ANONYMOUS; // 이 필터는 보안 필터보다 앞이라 아직 인증 전 - 체인을 마친 뒤 다시 읽는다 ({@link #principalOf})
        String ip = securityContextUtils.getClientIpAddress(request);
        String ua = securityContextUtils.sanitizeUserAgent(request.getHeader("User-Agent"));
        String requestType = securityContextUtils.determineRequestType(request.getRequestURI());

        Map<String, Object> requestParams = new HashMap<>(4);
        if (request.getQueryString() != null) {
            requestParams.put("queryString", SensitiveDataMasker.maskQueryString(request.getQueryString()));
        }
        requestParams.put("headers", SensitiveDataMasker.maskHeaders(collectSafeHeaders(request)));

        StatusAwareResponseWrapper statusAwareResponse = wrapResponse(response);

        try {
            log.debug("REQ [{}] {} {} | User: {} | IP: {}",
                    requestType, request.getMethod(), request.getRequestURI(), user, ip);
            filterChain.doFilter(request, statusAwareResponse);
            user = principalOf(request);

            long took = System.currentTimeMillis() - start;
            int status = resolveStatus(statusAwareResponse, false);
            request.setAttribute(LoggingConstants.RESPONSE_STATUS_ATTRIBUTE, status);

            logStructuredApiOnce(request, buildEvent(request, requestType, user, ip, ua, took, status, requestParams));
        } catch (Exception ex) {
            requestFailed = true;
            user = principalOf(request);
            long took = System.currentTimeMillis() - start;
            int status = resolveStatus(statusAwareResponse, true);
            request.setAttribute(LoggingConstants.RESPONSE_STATUS_ATTRIBUTE, status);

            logStructuredApiOnce(request, buildEvent(request, requestType, user, ip, ua, took, status, requestParams));

            log.error("ERR [{}] {} {} | User: {} | Status: {} | Error: {}",
                    requestType, request.getMethod(), request.getRequestURI(), user, status, ex.toString());
            throw ex;
        } finally {
            long took = System.currentTimeMillis() - start;
            int status = resolveStatus(statusAwareResponse, requestFailed);
            request.setAttribute(LoggingConstants.RESPONSE_STATUS_ATTRIBUTE, status);

            log.debug("RES [{}] {} {} | User: {} | Status: {} | Time: {}ms",
                    requestType, request.getMethod(), request.getRequestURI(), user, status, took);

            MDC.remove("method");
            MDC.remove("path");
            if (putRequestId) MDC.remove(MDCUtil.REQUEST_ID);
            if (putCorrelationId) MDC.remove(MDCUtil.CORRELATION_ID);
        }
    }

    private void logStructuredApiOnce(HttpServletRequest request, ApiEvent event) {
        if (request == null) {
            structuredLogger.api(event);
            return;
        }
        Object alreadyLogged = request.getAttribute(LoggingConstants.API_EVENT_LOGGED_ATTRIBUTE);
        if (Boolean.TRUE.equals(alreadyLogged)) {
            return;
        }
        structuredLogger.api(event);
        request.setAttribute(LoggingConstants.API_EVENT_LOGGED_ATTRIBUTE, true);
    }

    /**
     * 클라이언트가 보낸 Correlation·Request ID 는 영문·숫자·하이픈 1~64자(UUID 포함)일 때만 쓰고, 아니면 새로 만든다.
     * 이 값은 MDC(모든 로그 줄)·응답 헤더·에러 응답의 traceId 로 그대로 나가므로, 예전처럼 아무 값이나 받으면 로그에 가짜 줄
     * (줄바꿈·제어 문자)이나 긴 값을 끼워 넣을 수 있었다.
     */
    static String headerOrGenerate(HttpServletRequest request, String name) {
        String v = request.getHeader(name);
        return v != null && SAFE_ID.matcher(v).matches() ? v : UUID.randomUUID().toString();
    }

    private Map<String, String> collectSafeHeaders(HttpServletRequest request) {
        Map<String, String> headers = new HashMap<>();
        var names = request.getHeaderNames();
        if (names == null) return headers;

        while (names.hasMoreElements()) {
            String header = names.nextElement();
            String lower = header.toLowerCase();
            if (lower.contains("authorization") || lower.contains("cookie") || lower.contains("token")) {
                headers.put(header, "***");
            } else {
                String v = request.getHeader(header);
                headers.put(header, v != null && v.length() > 200 ? v.substring(0, 200) + "..." : v);
            }
        }
        return headers;
    }

    private StatusAwareResponseWrapper wrapResponse(HttpServletResponse response) {
        if (response instanceof StatusAwareResponseWrapper existingWrapper) {
            return existingWrapper;
        }
        return new StatusAwareResponseWrapper(response);
    }

    private int resolveStatus(StatusAwareResponseWrapper responseWrapper, boolean failed) {
        int status = responseWrapper.getStatusCode();
        if (status == 0) {
            return failed ? HttpServletResponse.SC_INTERNAL_SERVER_ERROR : HttpServletResponse.SC_OK;
        }
        return status;
    }

    private ApiEvent buildEvent(HttpServletRequest request, String requestType, String user, String ip, String ua,
                                long took, int status, Map<String, Object> requestParams) {
        return ApiEvent.builder()
                .httpMethod(request.getMethod())
                .path(request.getRequestURI())
                .controller("FILTER")
                .action("HTTP_REQUEST")
                .userId(user)
                .ipAddress(ip)
                .userAgent(ua)
                .durationMs(took)
                .statusCode(status)
                .requestType(requestType)
                .parameters(requestParams)
                .build();
    }
}

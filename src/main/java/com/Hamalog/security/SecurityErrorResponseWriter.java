package com.Hamalog.security;

import com.Hamalog.handler.ErrorResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;

/**
 * 시큐리티 필터·엔트리포인트에서 나가는 에러를 컨트롤러 에러와 같은 {@link ErrorResponse} 형식으로 쓴다.
 * 필터 단계 응답은 GlobalExceptionHandler 를 거치지 않으므로 형식이 따로 놀기 쉽다.
 */
public final class SecurityErrorResponseWriter {

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

    private SecurityErrorResponseWriter() {}

    public static void write(
            HttpServletRequest request, HttpServletResponse response, HttpStatus status, String code, String message)
            throws IOException {
        ErrorResponse body = ErrorResponse.of(status, code, message, request.getRequestURI(), null);
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        response.getWriter().write(MAPPER.writeValueAsString(body));
        response.getWriter().flush();
    }
}

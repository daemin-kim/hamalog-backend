package com.Hamalog.handler;

import com.Hamalog.exception.StatusCustomException;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * {@link StatusCustomException} 을 예외가 정한 HTTP 상태·details·헤더로 응답한다.
 *
 * <p>GlobalExceptionHandler 의 CustomException 처리보다 먼저 잡도록 가장 높은 우선순위를 둔다.
 * 이 클래스는 StatusCustomException 만 처리하므로 다른 예외는 그대로 GlobalExceptionHandler 로 간다.
 */
@Slf4j
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class StatusCustomExceptionHandler {

    @ExceptionHandler(StatusCustomException.class)
    public ResponseEntity<ErrorResponse> handle(StatusCustomException ex, HttpServletRequest request) {
        ErrorResponse body = ErrorResponse.of(
                ex.getStatus(),
                ex.getErrorCode().getCode(),
                ex.getErrorCode().getMessage(),
                request.getRequestURI(),
                null,
                ex.getDetails());

        log.info("[BUSINESS_ERROR] {} {} - path={}", ex.getStatus().value(), ex.getErrorCode().getCode(),
                request.getRequestURI());

        HttpHeaders headers = new HttpHeaders();
        ex.getHeaders().forEach(headers::set);
        return ResponseEntity.status(ex.getStatus()).headers(headers).body(body);
    }
}

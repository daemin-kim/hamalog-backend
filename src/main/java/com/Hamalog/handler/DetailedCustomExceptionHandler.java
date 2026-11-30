package com.Hamalog.handler;

import com.Hamalog.exception.DetailedCustomException;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * {@link DetailedCustomException} 을 ErrorCode 의 HTTP 상태 + 예외의 details·헤더로 응답한다.
 *
 * <p>GlobalExceptionHandler 의 CustomException 처리(details·헤더 없음)보다 먼저 잡도록 가장 높은 우선순위를 둔다.
 * 이 클래스는 DetailedCustomException 만 처리하므로 다른 예외는 그대로 GlobalExceptionHandler 로 간다.
 * 지금 쓰는 코드는 4xx 와 내보내기 동시 한도의 503 SERVICE_UNAVAILABLE(부하 조절 - 장애가 아님)이라 서버 오류 알림 대상이 아니다.
 */
@Slf4j
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class DetailedCustomExceptionHandler {

    @ExceptionHandler(DetailedCustomException.class)
    public ResponseEntity<ErrorResponse> handle(DetailedCustomException ex, HttpServletRequest request) {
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

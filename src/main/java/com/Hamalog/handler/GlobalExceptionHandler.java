package com.Hamalog.handler;

import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.DataIntegrityViolations;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.exception.hama.InsufficientCoinsException;
import com.Hamalog.exception.medication.MedicationRecordNotFoundException;
import com.Hamalog.exception.medication.MedicationScheduleNotFoundException;
import com.Hamalog.exception.medication.MedicationTimeNotFoundException;
import com.Hamalog.exception.member.MemberNotFoundException;
import com.Hamalog.exception.sideEffect.SideEffectNotFoundException;
import com.Hamalog.exception.token.TokenException;
import com.Hamalog.exception.validation.InvalidInputException;
import com.Hamalog.logging.MDCUtil;
import com.Hamalog.logging.StructuredLogger;
import com.Hamalog.security.filter.TrustedProxyService;
import com.Hamalog.security.validation.InputValidationUtil;
import com.Hamalog.service.alert.AlertRequest;
import com.Hamalog.service.alert.DiscordAlertService;
import com.Hamalog.validation.ImageValidator;
import com.Hamalog.validation.ValidImage;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonMappingException;
import jakarta.persistence.OptimisticLockException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolation;
import java.io.IOException;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.FieldError;
import org.springframework.validation.method.ParameterErrors;
import org.springframework.validation.method.ParameterValidationResult;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * 전역 예외 처리기
 * REST API에서 발생하는 모든 예외를 일관된 형식으로 처리합니다.
 * OWASP Top 10 A05: Security Misconfiguration 대응을 포함합니다.
 *
 * <p>HTTP 상태는 {@link ErrorCode#getHttpStatus()} 하나로 정한다 (여기서 따로 고르지 않음).
 * <ul>
 *   <li>5xx (서버 문제): ERROR 로그 + Discord CRITICAL 알림</li>
 *   <li>4xx (클라이언트 문제): 알림 없이 WARN/INFO 로그</li>
 *   <li>클라이언트가 먼저 연결을 끊은 경우: 응답 본문·알림 없음 (쓸 곳이 없다)</li>
 * </ul>
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);
    private static final Logger securityLog = LoggerFactory.getLogger("SECURITY");

    private final StructuredLogger structuredLogger;
    private final ExceptionHandlerUtils handlerUtils;
    private final TrustedProxyService trustedProxyService;
    private final InputValidationUtil inputValidationUtil;
    private final DiscordAlertService discordAlertService;

    public GlobalExceptionHandler(
            StructuredLogger structuredLogger,
            ExceptionHandlerUtils handlerUtils,
            TrustedProxyService trustedProxyService,
            InputValidationUtil inputValidationUtil,
            @Autowired(required = false) DiscordAlertService discordAlertService
    ) {
        this.structuredLogger = structuredLogger;
        this.handlerUtils = handlerUtils;
        this.trustedProxyService = trustedProxyService;
        this.inputValidationUtil = inputValidationUtil;
        this.discordAlertService = discordAlertService;
    }

    // ==================== 리소스 Not Found 예외 ====================

    @ExceptionHandler({
            MedicationScheduleNotFoundException.class,
            MedicationRecordNotFoundException.class,
            MedicationTimeNotFoundException.class,
            MemberNotFoundException.class,
            SideEffectNotFoundException.class
    })
    public ResponseEntity<ErrorResponse> handleNotFound(CustomException ex, HttpServletRequest request) {
        return handleException(ex, request, ErrorSeverity.LOW, "RESOURCE_NOT_FOUND", "Resource not found");
    }

    // ==================== 인증/인가 예외 ====================

    @ExceptionHandler(TokenException.class)
    public ResponseEntity<ErrorResponse> handleTokenException(TokenException ex, HttpServletRequest request) {
        return handleException(ex, request, ErrorSeverity.MEDIUM, "TOKEN_ERROR", "Token error");
    }

    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<ErrorResponse> handleAuth(AuthenticationException ex, HttpServletRequest request) {
        String clientIp = getClientIp(request);
        String sanitizedPath = inputValidationUtil.sanitizeForLog(request.getRequestURI());

        securityLog.warn("인증 실패: IP={}, Path={}, Error={}",
                        clientIp, sanitizedPath, ex.getMessage());

        String message = ex instanceof org.springframework.security.authentication.BadCredentialsException
                ? "아이디 또는 비밀번호가 올바르지 않습니다."
                : "인증에 실패했습니다.";
        return handleSimpleException(request, ErrorCode.UNAUTHORIZED, message, "AUTHENTICATION_ERROR");
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ErrorResponse> handleAccessDenied(AccessDeniedException ex, HttpServletRequest request) {
        String clientIp = getClientIp(request);
        String sanitizedPath = inputValidationUtil.sanitizeForLog(request.getRequestURI());

        securityLog.warn("접근 거부: IP={}, Path={}, Error={}",
                        clientIp, sanitizedPath, ex.getMessage());

        return handleSimpleException(request, ErrorCode.ACCESS_DENIED, "ACCESS_DENIED_ERROR");
    }

    // ==================== 유효성 검증 예외 ====================

    @ExceptionHandler(InvalidInputException.class)
    public ResponseEntity<ErrorResponse> handleInvalidInput(InvalidInputException ex, HttpServletRequest request) {
        Map<String, String> violations = ex.getViolations();
        if (violations != null && !violations.isEmpty()) {
            // 서비스가 정한 필드별 검증 실패 - 요청 검증(@Valid) 실패와 같은 모양으로 응답한다
            log.info("[VALIDATION_ERROR] Input validation failed - path={} violations={}",
                    request.getRequestURI(), violations);
            return respond(request, ex.getErrorCode(), "Request data validation failed", violations);
        }
        return handleException(ex, request, ErrorSeverity.LOW, "VALIDATION_ERROR", "Input validation failed");
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorResponse> handleValidation(MethodArgumentNotValidException ex, HttpServletRequest request) {
        Map<String, String> violations = new HashMap<>();
        for (FieldError fe : ex.getBindingResult().getFieldErrors()) {
            violations.put(fe.getField(), fe.getDefaultMessage());
        }

        log.info("[VALIDATION_ERROR] Input validation failed - path={} violations={}",
                request.getRequestURI(), violations);

        return respond(request, ErrorCode.INVALID_INPUT, "Request data validation failed", violations);
    }

    /**
     * 컨트롤러 메서드 인자에 직접 붙은 제약 (예: multipart 의 {@code @ValidImage}) 위반 - 400.
     * 이미지 검증 실패는 파일 오류 코드로 나눈다: 크기 초과 413 FILE_SIZE_EXCEEDED, 형식·확장자·파일 내용 400 INVALID_FILE_TYPE.
     * (예전에는 이 예외를 처리하지 않아 500 + CRITICAL 알림이었다)
     */
    @ExceptionHandler(HandlerMethodValidationException.class)
    public ResponseEntity<ErrorResponse> handleMethodValidation(
            HandlerMethodValidationException ex, HttpServletRequest request) {
        Map<String, String> violations = new LinkedHashMap<>();
        ErrorCode errorCode = ErrorCode.INVALID_INPUT;
        for (ParameterValidationResult result : ex.getParameterValidationResults()) {
            // @Valid 객체 인자(예: multipart 의 data 파트)는 필드별로 (MethodArgumentNotValidException 과 같은 모양)
            if (result instanceof ParameterErrors errors && errors.hasFieldErrors()) {
                errors.getFieldErrors().forEach(fe -> violations.putIfAbsent(fe.getField(), fe.getDefaultMessage()));
                continue;
            }
            String name = parameterName(result);
            for (MessageSourceResolvable error : result.getResolvableErrors()) {
                violations.putIfAbsent(name, error.getDefaultMessage());
                ErrorCode imageError = imageErrorCode(result, error);
                if (imageError != null && errorCode != ErrorCode.FILE_SIZE_EXCEEDED) {
                    errorCode = imageError;
                }
            }
        }

        log.info("[VALIDATION_ERROR] Method parameter validation failed - path={} code={} violations={}",
                request.getRequestURI(), errorCode.getCode(), violations);

        String message = errorCode == ErrorCode.INVALID_INPUT ? "Request data validation failed" : errorCode.getMessage();
        return respond(request, errorCode, message, violations);
    }

    /**
     * JSON 본문을 읽지 못함 - 400. 메시지에 Jackson 내부 메시지(클래스 이름·enum 값 목록 등)를 넣지 않고
     * 어느 필드가 틀렸는지만 알려 준다.
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ErrorResponse> handleMessageNotReadable(HttpMessageNotReadableException ex, HttpServletRequest request) {
        Throwable cause = ex.getCause();
        String message;
        Map<String, String> violations = null;
        if (cause instanceof JsonMappingException mapping && !mapping.getPath().isEmpty()) {
            String field = fieldPath(mapping.getPath());
            message = "'" + field + "' 값의 형식이 올바르지 않습니다.";
            violations = Map.of(field, "형식이 올바르지 않습니다.");
        } else if (cause instanceof JsonProcessingException) {
            message = "요청 본문이 올바른 JSON 형식이 아닙니다.";
        } else {
            message = ErrorCode.MESSAGE_NOT_READABLE.getMessage();
        }

        log.warn("[MESSAGE_PARSE_ERROR] {} - path={} cause={}", message, request.getRequestURI(),
                cause != null ? cause.getClass().getSimpleName() : "none");
        return respond(request, ErrorCode.MESSAGE_NOT_READABLE, message, violations);
    }

    // ==================== 동시성/데이터 예외 ====================

    @ExceptionHandler({OptimisticLockException.class, OptimisticLockingFailureException.class})
    public ResponseEntity<ErrorResponse> handleOptimisticLock(Exception ex, HttpServletRequest request) {
        return handleSimpleException(request, ErrorCode.OPTIMISTIC_LOCK_FAILED, "CONCURRENCY_ERROR");
    }

    /**
     * 유니크 제약 위반(동시 요청이 같은 행을 처음 만듦) 만 409 RESOURCE_CONFLICT.
     * FK·NOT NULL 위반, 값이 컬럼보다 김(Data too long) 은 서버 쪽 문제라 500 DATABASE_ERROR + 알림
     * (예전에는 전부 409 라 "Data too long" 같은 버그가 충돌처럼 보였다).
     */
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ErrorResponse> handleDataIntegrityViolation(DataIntegrityViolationException ex, HttpServletRequest request) {
        if (DataIntegrityViolations.isUniqueViolation(ex)) {
            return handleSimpleException(request, ErrorCode.RESOURCE_CONFLICT, "CONCURRENCY_ERROR");
        }
        return handleServerError(ex, request, ErrorCode.DATABASE_ERROR);
    }

    // ==================== HTTP 요청 예외 ====================

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ErrorResponse> handleMediaTypeNotSupported(HttpMediaTypeNotSupportedException ex, HttpServletRequest request) {
        String supportedTypes = ex.getSupportedMediaTypes().stream()
                .map(Object::toString)
                .reduce((a, b) -> a + ", " + b)
                .orElse("unknown");
        String errorMessage = String.format("Content-Type '%s' is not supported. Supported: %s",
                ex.getContentType(), supportedTypes);

        return handleSimpleException(request, ErrorCode.UNSUPPORTED_MEDIA_TYPE, errorMessage, "MEDIA_TYPE_ERROR");
    }

    /**
     * 쿼리·경로 파라미터 형식 오류 (예: date=2025-13-40) 와 필수 파라미터 누락은 400 으로 응답한다.
     */
    @ExceptionHandler({MethodArgumentTypeMismatchException.class, MissingServletRequestParameterException.class})
    public ResponseEntity<ErrorResponse> handleInvalidRequestParameter(Exception ex, HttpServletRequest request) {
        return handleSimpleException(request, ErrorCode.INVALID_PARAMETER, "PARAMETER_ERROR");
    }

    @ExceptionHandler(MissingServletRequestPartException.class)
    public ResponseEntity<ErrorResponse> handleMissingPart(MissingServletRequestPartException ex, HttpServletRequest request) {
        String errorMessage = String.format("Required request part '%s' is missing.", ex.getRequestPartName());
        return handleSimpleException(request, ErrorCode.MISSING_REQUEST_PART, errorMessage, "REQUEST_PART_ERROR");
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<ErrorResponse> handleMaxUploadSizeExceeded(
            MaxUploadSizeExceededException ex, HttpServletRequest request) {
        String clientIp = getClientIp(request);

        securityLog.warn("파일 업로드 크기 초과: IP={}", clientIp);

        return handleSimpleException(request, ErrorCode.FILE_SIZE_EXCEEDED, "FILE_SIZE_ERROR");
    }

    /**
     * multipart 가 아니거나 깨진 multipart 요청 - 400 (예전에는 500 + 알림)
     */
    @ExceptionHandler(MultipartException.class)
    public ResponseEntity<ErrorResponse> handleMultipart(MultipartException ex, HttpServletRequest request) {
        return handleSimpleException(request, ErrorCode.INVALID_MULTIPART, "MULTIPART_ERROR");
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ErrorResponse> handleMethodNotSupported(
            HttpRequestMethodNotSupportedException ex, HttpServletRequest request) {
        String sanitizedPath = inputValidationUtil.sanitizeForLog(request.getRequestURI());
        String method = inputValidationUtil.sanitizeForLog(request.getMethod());

        log.warn("지원하지 않는 HTTP 메서드: {} {}", method, sanitizedPath);

        return handleSimpleException(request, ErrorCode.METHOD_NOT_ALLOWED, "METHOD_ERROR");
    }

    // 없는 경로 (Spring 6.1+ 는 정적 리소스 핸들러가 NoResourceFoundException 을 던진다 — 제거된 API 포함 404)
    @ExceptionHandler({NoHandlerFoundException.class, NoResourceFoundException.class})
    public ResponseEntity<ErrorResponse> handleNoHandlerFound(
            Exception ex, HttpServletRequest request) {
        String sanitizedPath = inputValidationUtil.sanitizeForLog(request.getRequestURI());

        log.info("리소스를 찾을 수 없음: {}", sanitizedPath);

        return handleSimpleException(request, ErrorCode.RESOURCE_NOT_FOUND, "NOT_FOUND_ERROR");
    }

    /**
     * 응답을 쓰기 전에 클라이언트가 연결을 끊음 (앱 종료·화면 이동). 쓸 곳이 없으니 본문·알림 없이 끝낸다.
     */
    @ExceptionHandler(AsyncRequestNotUsableException.class)
    public ResponseEntity<ErrorResponse> handleClientAbort(AsyncRequestNotUsableException ex, HttpServletRequest request) {
        log.debug("[CLIENT_ABORT] 클라이언트가 연결을 끊음 - path={}", request.getRequestURI());
        return null;
    }

    // ==================== 범용 CustomException 처리 ====================

    /**
     * 코인 부족 - 부족한 코인(shortfall)을 details 에 담아 409
     */
    @ExceptionHandler(InsufficientCoinsException.class)
    public ResponseEntity<ErrorResponse> handleInsufficientCoins(
            InsufficientCoinsException ex, HttpServletRequest request) {
        HttpStatus status = ex.getErrorCode().getHttpStatus();
        ErrorResponse error = ErrorResponse.of(
                status,
                ex.getErrorCode().getCode(),
                ex.getErrorCode().getMessage(),
                request.getRequestURI(),
                null,
                ex.details()
        );

        log.info("[BUSINESS_ERROR] Insufficient coins - path={} shortfall={}", request.getRequestURI(), ex.getShortfall());

        return ResponseEntity.status(status).body(error);
    }

    @ExceptionHandler(CustomException.class)
    public ResponseEntity<ErrorResponse> handleCustomException(CustomException ex, HttpServletRequest request) {
        ErrorCode errorCode = ex.getErrorCode();
        if (errorCode.isServerError()) {
            return handleServerError(ex, request, errorCode);
        }

        log.warn("[BUSINESS_ERROR] Business logic error - path={} code={} message={}",
                request.getRequestURI(), errorCode.getCode(), errorCode.getMessage());

        return respond(request, errorCode, errorCode.getMessage(), null);
    }

    // ==================== 예상치 못한 예외 ====================

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> handleException(Exception ex, HttpServletRequest request) {
        if (isClientAbort(ex)) {
            log.debug("[CLIENT_ABORT] 클라이언트가 연결을 끊음 - path={} exception={}",
                    request.getRequestURI(), ex.getClass().getSimpleName());
            return null;
        }
        // Spring MVC 표준 예외 중 4xx (예: 필수 헤더 누락, Accept 불일치) 는 클라이언트 오류로 응답
        if (ex instanceof org.springframework.web.ErrorResponse springError
                && springError.getStatusCode().is4xxClientError()) {
            return handleSpringClientError(ex, springError.getStatusCode(), request);
        }
        return handleServerError(ex, request, ErrorCode.INTERNAL_SERVER_ERROR);
    }

    // ==================== 공통 처리 메서드 ====================

    /**
     * 서버 오류 (5xx): ERROR 로그 + Discord CRITICAL 알림. 응답에는 내부 정보를 넣지 않는다.
     */
    private ResponseEntity<ErrorResponse> handleServerError(Exception ex, HttpServletRequest request, ErrorCode errorCode) {
        log.error("[UNEXPECTED_ERROR] Server error - path={} code={} exception={}",
                request.getRequestURI(), errorCode.getCode(), ex.getClass().getSimpleName(), ex);

        sendDiscordAlert(ex, request, ErrorSeverity.CRITICAL);

        return respond(request, errorCode, errorCode.getMessage(), null);
    }

    private ResponseEntity<ErrorResponse> handleSpringClientError(
            Exception ex, HttpStatusCode statusCode, HttpServletRequest request) {
        ErrorCode errorCode = switch (statusCode.value()) {
            case 401 -> ErrorCode.UNAUTHORIZED;
            case 403 -> ErrorCode.FORBIDDEN;
            case 404 -> ErrorCode.RESOURCE_NOT_FOUND;
            case 405 -> ErrorCode.METHOD_NOT_ALLOWED;
            case 409 -> ErrorCode.RESOURCE_CONFLICT;
            case 413 -> ErrorCode.FILE_SIZE_EXCEEDED;
            case 415 -> ErrorCode.UNSUPPORTED_MEDIA_TYPE;
            default -> ErrorCode.BAD_REQUEST;
        };
        log.warn("[CLIENT_ERROR] {} - path={} status={}", ex.getClass().getSimpleName(),
                request.getRequestURI(), statusCode.value());
        ErrorResponse error = ErrorResponse.of(HttpStatus.valueOf(statusCode.value()), errorCode.getCode(),
                errorCode.getMessage(), request.getRequestURI(), null);
        return ResponseEntity.status(statusCode).body(error);
    }

    /**
     * Discord 알림 발송 (Optional 의존성). 알림은 비동기라 요청 정보는 이 스레드에서 복사해 넘긴다.
     */
    private void sendDiscordAlert(Exception ex, HttpServletRequest request, ErrorSeverity severity) {
        if (discordAlertService != null) {
            discordAlertService.sendServerErrorAlert(ex, AlertRequest.from(request), severity);
        }
    }

    /**
     * CustomException 계열 예외를 처리하는 템플릿 메서드 (상태는 ErrorCode, 5xx 면 CRITICAL 로 올려 알림)
     */
    private ResponseEntity<ErrorResponse> handleException(
            CustomException ex, HttpServletRequest request,
            ErrorSeverity severity, String category, String logMessage) {

        ErrorCode errorCode = ex.getErrorCode();
        ErrorSeverity effectiveSeverity = errorCode.isServerError() ? ErrorSeverity.CRITICAL : severity;

        MDCUtil.addErrorContext(ex);
        MDCUtil.put("error.severity", effectiveSeverity.name());

        MDCUtil.put("error.category", category);

        Map<String, Object> errorContext = handlerUtils.createErrorContext(ex, request, effectiveSeverity);
        structuredLogger.error(logMessage, ex, errorContext);

        logByLevel(effectiveSeverity, "[{}] {} - path={} code={}",
                category, logMessage, request.getRequestURI(), errorCode.getCode());

        // 서버 오류만 알림 (클라이언트 오류는 사용자 입력 문제라 알리지 않는다)
        if (errorCode.isServerError()) {
            sendDiscordAlert(ex, request, ErrorSeverity.CRITICAL);
        }

        MDCUtil.clearErrorContext();
        return respond(request, errorCode, errorCode.getMessage(), null);
    }

    /**
     * 프레임워크 예외를 처리하는 템플릿 메서드 (클라이언트 오류, 알림 없음)
     */
    private ResponseEntity<ErrorResponse> handleSimpleException(
            HttpServletRequest request, ErrorCode errorCode, String category) {
        return handleSimpleException(request, errorCode, errorCode.getMessage(), category);
    }

    private ResponseEntity<ErrorResponse> handleSimpleException(
            HttpServletRequest request, ErrorCode errorCode, String message, String category) {
        log.warn("[{}] {} - path={}", category, message, request.getRequestURI());
        return respond(request, errorCode, message, null);
    }

    private static ResponseEntity<ErrorResponse> respond(
            HttpServletRequest request, ErrorCode errorCode, String message, Map<String, String> violations) {
        HttpStatus status = errorCode.getHttpStatus();
        ErrorResponse error = ErrorResponse.of(status, errorCode.getCode(), message, request.getRequestURI(), violations);
        return ResponseEntity.status(status).body(error);
    }

    /**
     * 심각도에 따른 로깅 레벨 선택
     */
    private void logByLevel(ErrorSeverity severity, String format, Object... args) {
        switch (severity) {
            case HIGH, CRITICAL -> log.error(format, args);
            case MEDIUM -> log.warn(format, args);
            default -> log.info(format, args);
        }
    }

    /**
     * {@code @ValidImage} 위반이면 파일 오류 코드 (크기 초과 / 형식 오류), 아니면 null
     */
    private static ErrorCode imageErrorCode(ParameterValidationResult result, MessageSourceResolvable error) {
        ConstraintViolation<?> violation;
        try {
            violation = result.unwrap(error, ConstraintViolation.class);
        } catch (IllegalArgumentException notBeanValidation) {
            return null;
        }
        if (violation.getConstraintDescriptor().getAnnotation() instanceof ValidImage annotation
                && violation.getInvalidValue() instanceof MultipartFile file) {
            return ImageValidator.errorCodeFor(file, annotation);
        }
        return null;
    }

    private static String parameterName(ParameterValidationResult result) {
        String name = result.getMethodParameter().getParameterName();
        return name != null ? name : "arg" + result.getMethodParameter().getParameterIndex();
    }

    /** Jackson 경로 → "doses[0].scheduleId" */
    private static String fieldPath(List<JsonMappingException.Reference> path) {
        StringBuilder sb = new StringBuilder();
        for (JsonMappingException.Reference reference : path) {
            if (reference.getFieldName() != null) {
                if (!sb.isEmpty()) {
                    sb.append('.');
                }
                sb.append(reference.getFieldName());
            } else if (reference.getIndex() >= 0) {
                sb.append('[').append(reference.getIndex()).append(']');
            }
        }
        return sb.isEmpty() ? "body" : sb.toString();
    }

    /**
     * 클라이언트가 연결을 끊어 응답을 쓸 수 없는 예외인지 (Tomcat ClientAbortException, Broken pipe 등)
     */
    static boolean isClientAbort(Throwable ex) {
        for (Throwable cause = ex; cause != null; cause = cause.getCause() == cause ? null : cause.getCause()) {
            if (cause instanceof AsyncRequestNotUsableException
                    || cause.getClass().getName().endsWith("ClientAbortException")) {
                return true;
            }
            if (cause instanceof IOException && cause.getMessage() != null) {
                String message = cause.getMessage().toLowerCase(Locale.ROOT);
                if (message.contains("broken pipe") || message.contains("connection reset by peer")) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * 클라이언트 IP 주소 추출 (보안 로깅용)
     */
    private String getClientIp(HttpServletRequest request) {
        return trustedProxyService.resolveClientIp(request).orElse(request.getRemoteAddr());
    }
}

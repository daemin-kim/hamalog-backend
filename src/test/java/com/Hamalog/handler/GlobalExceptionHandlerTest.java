package com.Hamalog.handler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.exception.medication.DuplicateMedicationRecordException;
import com.Hamalog.exception.medication.MedicationRecordNotFoundException;
import com.Hamalog.exception.medication.MedicationScheduleNotFoundException;
import com.Hamalog.exception.member.MemberNotFoundException;
import com.Hamalog.exception.token.TokenException;
import com.Hamalog.exception.validation.InvalidInputException;
import com.Hamalog.logging.StructuredLogger;
import com.Hamalog.security.filter.TrustedProxyService;
import com.Hamalog.security.validation.InputValidationUtil;
import com.Hamalog.service.alert.AlertRequest;
import com.Hamalog.service.alert.DiscordAlertService;
import jakarta.persistence.OptimisticLockException;
import java.io.IOException;
import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.core.MethodParameter;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.validation.BindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("GlobalExceptionHandler 테스트")
class GlobalExceptionHandlerTest {

    private GlobalExceptionHandler globalExceptionHandler;

    @Mock
    private StructuredLogger structuredLogger;

    @Mock
    private ExceptionHandlerUtils handlerUtils;

    @Mock
    private TrustedProxyService trustedProxyService;

    @Mock
    private InputValidationUtil inputValidationUtil;

    @Mock
    private DiscordAlertService discordAlertService;

    private MockHttpServletRequest request;

    /** Discord 알림이 켜진 처리기 */
    private GlobalExceptionHandler alertingHandler;

    @BeforeEach
    void setUp() {
        request = new MockHttpServletRequest();
        request.setRequestURI("/api/test");
        lenient().when(handlerUtils.createErrorContext(any(), any(), any())).thenReturn(Map.of());
        lenient().when(trustedProxyService.resolveClientIp(any())).thenReturn(Optional.empty());
        // DiscordAlertService는 null로 전달 (Optional 의존성)
        globalExceptionHandler = new GlobalExceptionHandler(structuredLogger, handlerUtils, trustedProxyService, inputValidationUtil, null);
        alertingHandler = new GlobalExceptionHandler(
                structuredLogger, handlerUtils, trustedProxyService, inputValidationUtil, discordAlertService);
    }

    @Nested
    @DisplayName("404 Not Found 예외 테스트")
    class NotFoundExceptionTests {

        @Test
        @DisplayName("MedicationRecordNotFoundException 처리 테스트")
        void handleMedicationRecordNotFoundException() {
            // given
            MedicationRecordNotFoundException exception = new MedicationRecordNotFoundException();

            // when
            ResponseEntity<ErrorResponse> response = globalExceptionHandler.handleNotFound(exception, request);

            // then
            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
            assertThat(response.getBody()).isNotNull();
            assertThat(response.getBody().getPath()).isEqualTo("/api/test");
            assertThat(response.getBody().getMessage()).isEqualTo(ErrorCode.MEDICATION_RECORD_NOT_FOUND.getMessage());
            assertThat(response.getBody().getTimestamp()).isNotNull();

            verify(structuredLogger).error(eq("Resource not found"), eq(exception), any(Map.class));
        }

        @Test
        @DisplayName("MedicationScheduleNotFoundException 처리 테스트")
        void handleMedicationScheduleNotFoundException() {
            // given
            MedicationScheduleNotFoundException exception = new MedicationScheduleNotFoundException();

            // when
            ResponseEntity<ErrorResponse> response = globalExceptionHandler.handleNotFound(exception, request);

            // then
            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
            assertThat(response.getBody()).isNotNull();
            assertThat(response.getBody().getCode()).isEqualTo(ErrorCode.MEDICATION_SCHEDULE_NOT_FOUND.getCode());
        }

        @Test
        @DisplayName("MemberNotFoundException 처리 테스트")
        void handleMemberNotFoundException() {
            // given
            MemberNotFoundException exception = new MemberNotFoundException();

            // when
            ResponseEntity<ErrorResponse> response = globalExceptionHandler.handleNotFound(exception, request);

            // then
            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
            assertThat(response.getBody().getCode()).isEqualTo(ErrorCode.MEMBER_NOT_FOUND.getCode());
        }

        @Test
        @DisplayName("없는 경로(NoResourceFoundException, 제거된 API 포함)는 500 이 아니라 404")
        void handleNoResourceFoundException() {
            // given
            NoResourceFoundException exception = new NoResourceFoundException(HttpMethod.POST, "/notification/token", "notification/token");

            // when
            ResponseEntity<ErrorResponse> response = globalExceptionHandler.handleNoHandlerFound(exception, request);

            // then
            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
            assertThat(response.getBody().getCode()).isEqualTo("RESOURCE_NOT_FOUND");
        }
    }

    @Nested
    @DisplayName("400 Bad Request 예외 테스트")
    class BadRequestExceptionTests {

        @Test
        @DisplayName("유효성 검사 예외 처리 테스트")
        void handleValidationException() {
            // given
            List<FieldError> fieldErrors = new ArrayList<>();
            fieldErrors.add(new FieldError("testObject", "testField", "test error message"));

            BindingResult bindingResult = mock(BindingResult.class);
            when(bindingResult.getFieldErrors()).thenReturn(fieldErrors);

            MethodArgumentNotValidException exception = mock(MethodArgumentNotValidException.class);
            when(exception.getBindingResult()).thenReturn(bindingResult);

            // when
            ResponseEntity<ErrorResponse> response = globalExceptionHandler.handleValidation(exception, request);

            // then
            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
            assertThat(response.getBody()).isNotNull();
            assertThat(response.getBody().getPath()).isEqualTo("/api/test");
            assertThat(response.getBody().getTimestamp()).isNotNull();
            assertThat(response.getBody().getViolations())
                    .containsEntry("testField", "test error message");
        }

        @Test
        @DisplayName("InvalidInputException 처리 테스트")
        void handleInvalidInputException() {
            // given
            InvalidInputException exception = new InvalidInputException(ErrorCode.INVALID_INPUT);

            // when
            ResponseEntity<ErrorResponse> response = globalExceptionHandler.handleInvalidInput(exception, request);

            // then
            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
            assertThat(response.getBody()).isNotNull();
            assertThat(response.getBody().getCode()).isEqualTo(ErrorCode.INVALID_INPUT.getCode());

            verify(structuredLogger).error(eq("Input validation failed"), eq(exception), any(Map.class));
        }

    }

    @Nested
    @DisplayName("401 Unauthorized 예외 테스트")
    class UnauthorizedExceptionTests {

        @Test
        @DisplayName("TokenException 처리 테스트")
        void handleTokenException() {
            // given
            TokenException exception = new TokenException(ErrorCode.INVALID_TOKEN);

            // when
            ResponseEntity<ErrorResponse> response = globalExceptionHandler.handleTokenException(exception, request);

            // then
            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
            assertThat(response.getBody().getCode()).isEqualTo(ErrorCode.INVALID_TOKEN.getCode());

            verify(structuredLogger).error(eq("Token error"), eq(exception), any(Map.class));
        }

        @Test
        @DisplayName("AuthenticationException 처리 테스트")
        void handleAuthenticationException() {
            // given
            BadCredentialsException exception = new BadCredentialsException("Invalid credentials");

            // when
            ResponseEntity<ErrorResponse> response = globalExceptionHandler.handleAuth(exception, request);

            // then
            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
            assertThat(response.getBody().getCode()).isEqualTo("UNAUTHORIZED");
        }
    }

    @Nested
    @DisplayName("409 Conflict 예외 테스트")
    class ConflictExceptionTests {

        @Test
        @DisplayName("OptimisticLockException 처리 테스트")
        void handleOptimisticLockException() {
            // given
            OptimisticLockException exception = new OptimisticLockException("Optimistic lock failed");

            // when
            ResponseEntity<ErrorResponse> response = globalExceptionHandler.handleOptimisticLock(exception, request);

            // then
            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
            assertThat(response.getBody().getCode()).isEqualTo(ErrorCode.OPTIMISTIC_LOCK_FAILED.getCode());
            // handleSimpleException은 구조화된 로깅을 하지 않음
        }

        @Test
        @DisplayName("유니크 위반(MySQL 1062) 은 409 RESOURCE_CONFLICT, 알림 없음")
        void handleDataIntegrityViolationException() {
            // given
            DataIntegrityViolationException exception = new DataIntegrityViolationException("Duplicate key",
                    new SQLIntegrityConstraintViolationException("Duplicate entry '1-2' for key 'uk'", "23000", 1062));

            // when
            ResponseEntity<ErrorResponse> response =
                    alertingHandler.handleDataIntegrityViolation(exception, request);

            // then
            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
            assertThat(response.getBody().getCode()).isEqualTo(ErrorCode.RESOURCE_CONFLICT.getCode());
            verifyNoInteractions(discordAlertService);
        }

        @Test
        @DisplayName("유니크 위반(H2 23505) 도 409")
        void handleH2UniqueViolation() {
            DataIntegrityViolationException exception = new DataIntegrityViolationException("unique",
                    new SQLException("Unique index or primary key violation", "23505", 23505));

            ResponseEntity<ErrorResponse> response = globalExceptionHandler.handleDataIntegrityViolation(exception, request);

            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        }

        @Test
        @DisplayName("값이 컬럼보다 김(Data too long) 은 409 가 아니라 500 DATABASE_ERROR + 알림 (서버 버그)")
        void dataTooLongIsServerError() {
            DataIntegrityViolationException exception = new DataIntegrityViolationException("could not execute statement",
                    new SQLException("Data truncation: Data too long for column 'free_content'", "22001", 1406));

            ResponseEntity<ErrorResponse> response = alertingHandler.handleDataIntegrityViolation(exception, request);

            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
            assertThat(response.getBody().getCode()).isEqualTo(ErrorCode.DATABASE_ERROR.getCode());
            verify(discordAlertService).sendServerErrorAlert(eq(exception), any(), eq(ErrorSeverity.CRITICAL));
        }

        @Test
        @DisplayName("FK 위반도 500 (예전에는 원인과 무관하게 409)")
        void foreignKeyViolationIsServerError() {
            DataIntegrityViolationException exception = new DataIntegrityViolationException("fk",
                    new SQLIntegrityConstraintViolationException("Cannot delete or update a parent row", "23000", 1451));

            ResponseEntity<ErrorResponse> response = globalExceptionHandler.handleDataIntegrityViolation(exception, request);

            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    @Nested
    @DisplayName("HTTP 상태는 ErrorCode 하나로, 5xx 만 알림")
    class StatusFromErrorCode {

        @Test
        @DisplayName("서버 오류 코드(INTERNAL_SERVER_ERROR·DATABASE_ERROR·FILE_SAVE_FAIL) 는 500 + CRITICAL 알림 (예전에는 400)")
        void serverErrorCodesAre500WithAlert() {
            for (ErrorCode code : List.of(ErrorCode.INTERNAL_SERVER_ERROR, ErrorCode.DATABASE_ERROR, ErrorCode.FILE_SAVE_FAIL)) {
                CustomException ex = new CustomException(code);

                ResponseEntity<ErrorResponse> response = alertingHandler.handleCustomException(ex, request);

                assertThat(response.getStatusCode()).as(code.name()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
                assertThat(response.getBody().getCode()).isEqualTo(code.getCode());
                verify(discordAlertService).sendServerErrorAlert(eq(ex), any(), eq(ErrorSeverity.CRITICAL));
            }
        }

        @Test
        @DisplayName("파일 오류: 형식 400 · 크기 413 · 없음 404, 알림 없음")
        void fileClientErrors() {
            assertThat(alertingHandler.handleCustomException(ErrorCode.INVALID_FILE_TYPE.toException(), request)
                    .getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
            assertThat(alertingHandler.handleCustomException(ErrorCode.FILE_SIZE_EXCEEDED.toException(), request)
                    .getStatusCode()).isEqualTo(HttpStatus.CONTENT_TOO_LARGE);
            assertThat(alertingHandler.handleCustomException(ErrorCode.FILE_NOT_FOUND.toException(), request)
                    .getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
            verifyNoInteractions(discordAlertService);
        }

        @Test
        @DisplayName("예전 기본값 400 이던 코드도 문서대로 (NOTIFICATION_SETTINGS_NOT_FOUND 404, EXTERNAL_API_TIMEOUT 504)")
        void previouslyDefaultedCodes() {
            assertThat(globalExceptionHandler.handleCustomException(
                    ErrorCode.NOTIFICATION_SETTINGS_NOT_FOUND.toException(), request).getStatusCode())
                    .isEqualTo(HttpStatus.NOT_FOUND);
            assertThat(globalExceptionHandler.handleCustomException(
                    ErrorCode.EXTERNAL_API_TIMEOUT.toException(), request).getStatusCode())
                    .isEqualTo(HttpStatus.GATEWAY_TIMEOUT);
        }

        @Test
        @DisplayName("예상치 못한 예외는 500 + 알림, 알림에는 요청 스레드에서 복사한 경로를 넘긴다")
        void unexpectedException() {
            request.setMethod("PUT");
            RuntimeException ex = new IllegalStateException("boom");

            ResponseEntity<ErrorResponse> response = alertingHandler.handleException(ex, request);

            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
            assertThat(response.getBody().getMessage()).doesNotContain("boom");
            verify(discordAlertService).sendServerErrorAlert(eq(ex),
                    eq(new AlertRequest("PUT", "/api/test", null)), eq(ErrorSeverity.CRITICAL));
        }
    }

    @Nested
    @DisplayName("multipart · 연결 끊김 · Spring 4xx")
    class MultipartAndClientAbort {

        @Test
        @DisplayName("깨진 multipart 는 400 INVALID_MULTIPART, 알림 없음 (예전 500 + CRITICAL)")
        void multipartException() {
            ResponseEntity<ErrorResponse> response = alertingHandler.handleMultipart(
                    new MultipartException("Failed to parse multipart servlet request"), request);

            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
            assertThat(response.getBody().getCode()).isEqualTo("INVALID_MULTIPART");
            verifyNoInteractions(discordAlertService);
        }

        @Test
        @DisplayName("업로드 크기 초과는 413 FILE_SIZE_EXCEEDED, 알림 없음")
        void maxUploadSize() {
            ResponseEntity<ErrorResponse> response = alertingHandler.handleMaxUploadSizeExceeded(
                    new MaxUploadSizeExceededException(5L * 1024 * 1024), request);

            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONTENT_TOO_LARGE);
            assertThat(response.getBody().getCode()).isEqualTo(ErrorCode.FILE_SIZE_EXCEEDED.getCode());
            verifyNoInteractions(discordAlertService);
        }

        @Test
        @DisplayName("클라이언트가 연결을 끊으면 본문·알림 없이 끝낸다")
        void clientAbort() {
            assertThat(alertingHandler.handleClientAbort(new AsyncRequestNotUsableException("closed"), request)).isNull();
            assertThat(alertingHandler.handleException(new RuntimeException(new IOException("Broken pipe")), request))
                    .isNull();
            assertThat(alertingHandler.handleException(new ClientAbortException(), request)).isNull();
            verifyNoInteractions(discordAlertService);
        }

        @Test
        @DisplayName("Spring MVC 의 4xx 예외(필수 헤더 누락 등)는 그 상태로, 알림 없음")
        void springClientErrors() throws Exception {
            MethodParameter parameter = new MethodParameter(
                    GlobalExceptionHandlerTest.class.getDeclaredMethod("setUp"), -1);

            ResponseEntity<ErrorResponse> response = alertingHandler.handleException(
                    new MissingRequestHeaderException("Idempotency-Key", parameter), request);

            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
            assertThat(response.getBody().getCode()).isEqualTo(ErrorCode.BAD_REQUEST.getCode());
            verifyNoInteractions(discordAlertService);
        }
    }

    /** Tomcat 의 org.apache.catalina.connector.ClientAbortException 과 같은 이름 (클래스 이름으로 판별) */
    static class ClientAbortException extends IOException {
    }

    @Nested
    @DisplayName("요청 파라미터 오류 테스트")
    class RequestParameterExceptionTests {

        @Test
        @DisplayName("파라미터 형식 오류(MethodArgumentTypeMismatchException)는 400 INVALID_PARAMETER")
        void handleTypeMismatch() {
            // given
            MethodArgumentTypeMismatchException exception = new MethodArgumentTypeMismatchException(
                    "2025-13-40", java.time.LocalDate.class, "date", null, new IllegalArgumentException());

            // when
            ResponseEntity<ErrorResponse> response =
                    globalExceptionHandler.handleInvalidRequestParameter(exception, request);

            // then
            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
            assertThat(response.getBody().getCode()).isEqualTo(ErrorCode.INVALID_PARAMETER.getCode());
        }

        @Test
        @DisplayName("같은 회차 중복 기록(DuplicateMedicationRecordException)은 409")
        void handleDuplicateMedicationRecord() {
            // when
            ResponseEntity<ErrorResponse> response = globalExceptionHandler.handleCustomException(
                    new DuplicateMedicationRecordException(), request);

            // then
            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
            assertThat(response.getBody().getCode()).isEqualTo(ErrorCode.DUPLICATE_MEDICATION_RECORD.getCode());
        }

        @Test
        @DisplayName("필수 파라미터 누락(MissingServletRequestParameterException)은 400 INVALID_PARAMETER")
        void handleMissingParameter() {
            // given
            MissingServletRequestParameterException exception =
                    new MissingServletRequestParameterException("startDate", "LocalDate");

            // when
            ResponseEntity<ErrorResponse> response =
                    globalExceptionHandler.handleInvalidRequestParameter(exception, request);

            // then
            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
            assertThat(response.getBody().getCode()).isEqualTo(ErrorCode.INVALID_PARAMETER.getCode());
        }
    }

    @Nested
    @DisplayName("ErrorResponse 구조 테스트")
    class ErrorResponseStructureTests {

        @Test
        @DisplayName("ErrorResponse에 timestamp와 traceId가 포함되어야 함")
        void shouldIncludeTimestampAndTraceId() {
            // given
            MedicationRecordNotFoundException exception = new MedicationRecordNotFoundException();

            // when
            ResponseEntity<ErrorResponse> response = globalExceptionHandler.handleNotFound(exception, request);

            // then
            assertThat(response.getBody()).isNotNull();
            assertThat(response.getBody().getTimestamp()).isNotNull();
            // traceId는 MDC에 설정되어 있지 않으면 null일 수 있음
        }
    }
}

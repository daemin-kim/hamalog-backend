package com.Hamalog.controller.export;

import com.Hamalog.handler.ErrorSeverity;
import com.Hamalog.service.alert.AlertRequest;
import com.Hamalog.service.alert.DiscordAlertService;
import com.Hamalog.service.export.ExportStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.io.OutputStream;
import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicBoolean;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;
import org.springframework.web.context.request.async.AsyncWebRequest;
import org.springframework.web.context.request.async.CallableProcessingInterceptor;
import org.springframework.web.context.request.async.WebAsyncManager;
import org.springframework.web.context.request.async.WebAsyncUtils;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

/**
 * 준비된 {@link ExportStream} 을 {@link StreamingResponseBody} 응답으로 내보낸다 (Spring MVC 비동기 요청).
 *
 * <ul>
 *   <li><b>시간 제한</b>: 이 요청만 {@link #STREAM_TIMEOUT}. 전역 비동기 시간 제한(설정이 없으면 Tomcat 기본 30초)은 쓰지 않는다.</li>
 *   <li><b>상태·헤더는 요청 스레드에서 먼저 보낸다</b> (200 + 헤더, 본문은 chunked). Spring Security HeaderWriterFilter 는
 *       응답이 커밋될 때와 필터를 빠져나올 때(finally) 보안 헤더를 쓰는데, 스트리밍 스레드가 커밋하면 두 스레드가 같은 헤더를 동시에
 *       쓴다(MockMvc 에서 ConcurrentModificationException 으로 재현). 요청 스레드에서 커밋하면 헤더는 그때 한 번만 쓰이고
 *       스트리밍 스레드는 본문만 쓴다. 그래서 검증·실행 자리·앞부분 읽기(회원 없음·DB 장애)는 모두 그 전에 끝내 표준 에러가 된다.</li>
 *   <li><b>실행 자리</b>: 스트리밍이 끝나거나 실패하면 바로, 그래도 놓치면 비동기 요청이 끝날 때(시간 초과·연결 오류·작업 거절 포함)
 *       {@link CallableProcessingInterceptor#afterCompletion} 에서 돌려준다.</li>
 *   <li><b>본문 도중 실패</b>: 상태 200 이 이미 나갔으므로 {@link ExportStreamAbortedException} 으로 연결을 끊는다 -
 *       받다 만 파일을 완성본으로 받지 않게. 클라이언트가 먼저 끊은 경우는 조용히 끝낸다.</li>
 *   <li>요청 스레드의 MDC(요청 ID)를 스트리밍 스레드로 옮겨 로그가 같은 요청으로 묶이게 한다.</li>
 * </ul>
 */
@Component
@RequiredArgsConstructor
@Slf4j
class ExportStreamResponder {

    /** 내보내기 요청 하나의 비동기 시간 제한 (보통 몇 초. nginx proxy_read_timeout 60초는 조각 사이 간격이라 무관) */
    static final Duration STREAM_TIMEOUT = Duration.ofMinutes(2);

    private final ObjectProvider<DiscordAlertService> alerts;

    /**
     * @param headers 응답 헤더 (Content-Type·Content-Disposition) - 여기서 바로 보낸다
     * @throws IOException 헤더를 보내기 전에 클라이언트가 끊음
     */
    ResponseEntity<StreamingResponseBody> respond(
            HttpServletRequest request, HttpServletResponse response, ExportStream export, HttpHeaders headers)
            throws IOException {
        try {
            WebAsyncManager asyncManager = WebAsyncUtils.getAsyncManager(request);
            AsyncWebRequest asyncWebRequest = asyncManager.getAsyncWebRequest();
            if (asyncWebRequest != null) {
                asyncWebRequest.setTimeout(STREAM_TIMEOUT.toMillis());
            }
            AtomicBoolean streaming = new AtomicBoolean();
            asyncManager.registerCallableInterceptor(ExportStreamResponder.class.getName(),
                    new CloseOnCompletion(export, response, streaming));
            Map<String, String> mdc = MDC.getCopyOfContextMap();
            AlertRequest alertRequest = AlertRequest.from(request);
            StreamingResponseBody body = out -> {
                streaming.set(true);
                stream(export, response, out, mdc, alertRequest);
            };

            response.setStatus(HttpServletResponse.SC_OK);
            headers.forEach((name, values) -> values.forEach(value -> response.addHeader(name, value)));
            response.flushBuffer();
            // 헤더는 이미 보냈다 - ResponseEntity 에는 다시 싣지 않는다
            return ResponseEntity.ok().body(body);
        } catch (IOException | RuntimeException e) {
            export.close();
            throw e;
        }
    }

    void stream(ExportStream export, HttpServletResponse response, OutputStream out,
                Map<String, String> mdc, AlertRequest alertRequest) throws IOException {
        Map<String, String> previous = MDC.getCopyOfContextMap();
        if (mdc != null) {
            MDC.setContextMap(mdc);
        }
        try {
            export.writeTo(out);
        } catch (IOException | RuntimeException e) {
            if (isClientGone(e)) {
                throw e;
            }
            if (isInterrupted(e)) {
                // 시간 초과로 Spring 이 작업을 끊었다 - 연결은 handleTimeout 이 이미 끊는다. 장애 알림 대상이 아니다
                log.warn("[EXPORT_STREAM_INTERRUPTED] 내보내기 스트리밍이 중단됨 (시간 초과) path={}", alertRequest.describe());
                throw e;
            }
            log.error("[EXPORT_STREAM_FAILED] 응답을 보내기 시작한 뒤 내보내기 실패 - 연결을 끊는다 path={}",
                    alertRequest.describe(), e);
            alerts.ifAvailable(alert -> alert.sendServerErrorAlert(e, alertRequest, ErrorSeverity.CRITICAL));
            throw new ExportStreamAbortedException("내보내기 스트리밍 중단: " + e.getClass().getSimpleName());
        } finally {
            export.close();
            if (previous != null) {
                MDC.setContextMap(previous);
            } else {
                MDC.clear();
            }
        }
    }

    /** 스트리밍 스레드가 끊겼는지 (시간 초과 때 Spring 이 interrupt - DB 커넥션 대기 중이면 SQLException 등으로 감싸여 온다) */
    static boolean isInterrupted(Throwable ex) {
        if (Thread.currentThread().isInterrupted()) {
            return true;
        }
        for (Throwable cause = ex; cause != null; cause = cause.getCause() == cause ? null : cause.getCause()) {
            if (cause instanceof InterruptedException || cause instanceof java.io.InterruptedIOException) {
                return true;
            }
        }
        return false;
    }

    /** 클라이언트가 연결을 끊어 더 쓸 수 없는지 (앱 종료·화면 이동·시간 초과) */
    static boolean isClientGone(Throwable ex) {
        for (Throwable cause = ex; cause != null; cause = cause.getCause() == cause ? null : cause.getCause()) {
            if (cause instanceof AsyncRequestNotUsableException
                    || cause.getClass().getName().endsWith("ClientAbortException")) {
                return true;
            }
            if (cause instanceof IOException && cause.getMessage() != null) {
                String message = cause.getMessage().toLowerCase(Locale.ROOT);
                if (message.contains("broken pipe") || message.contains("connection reset")) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * 비동기 요청이 어떻게 끝나든(정상·시간 초과·연결 오류·작업 거절) 실행 자리를 돌려준다. 시간 초과 때 이미 보내기 시작했으면
     * Spring 기본 처리(503 AsyncRequestTimeoutException - 커밋된 응답에 에러 JSON 을 덧붙이고 정상 종료) 대신 연결을 끊는다.
     */
    record CloseOnCompletion(ExportStream export, HttpServletResponse response, AtomicBoolean streaming)
            implements CallableProcessingInterceptor {

        @Override
        public <T> Object handleTimeout(NativeWebRequest request, Callable<T> task) {
            if (!response.isCommitted()) {
                return RESULT_NONE;
            }
            log.warn("[EXPORT_STREAM_TIMEOUT] 내보내기가 {} 안에 끝나지 않아 연결을 끊는다", STREAM_TIMEOUT);
            return new ExportStreamAbortedException("내보내기 시간 초과");
        }

        /**
         * 스트리밍을 시작하지 못했으면(시간 초과·작업 거절·연결 오류) 여기서 자리를 돌려준다. 이미 시작했으면 스트리밍 스레드가
         * 끝날 때 {@link #stream} 의 finally 가 돌려준다 - 시간 초과 직후 여기서 돌려주면 스레드가 아직 DB 를 읽는 동안
         * 회원당 1개·서버 3개 한도를 넘을 수 있었다 (리뷰). 스레드가 끝내 멈추지 않으면 리스(5분)가 안전망이다.
         */
        @Override
        public <T> void afterCompletion(NativeWebRequest request, Callable<T> task) {
            if (!streaming.get()) {
                export.close();
            }
        }
    }
}

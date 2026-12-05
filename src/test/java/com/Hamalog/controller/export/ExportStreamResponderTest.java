package com.Hamalog.controller.export;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.Hamalog.handler.ErrorSeverity;
import com.Hamalog.service.alert.DiscordAlertService;
import com.Hamalog.service.export.ExportStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.apache.catalina.connector.ClientAbortException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;
import org.springframework.web.context.request.async.AsyncWebRequest;
import org.springframework.web.context.request.async.CallableProcessingInterceptor;
import org.springframework.web.context.request.async.WebAsyncManager;
import org.springframework.web.context.request.async.WebAsyncUtils;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

@DisplayName("내보내기 스트리밍 응답 (시간 제한·자리 반환·중간 실패)")
class ExportStreamResponderTest {

    private final DiscordAlertService alertService = mock(DiscordAlertService.class);
    private final ExportStreamResponder responder = new ExportStreamResponder(
            new StaticListableBeanFactory(Map.of("discordAlertService", alertService))
                    .getBeanProvider(DiscordAlertService.class));
    private final ExportStream export = mock(ExportStream.class);
    private final MockHttpServletRequest request = new MockHttpServletRequest("GET", "/export/my-data/download");
    private final MockHttpServletResponse response = new MockHttpServletResponse();

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    private StreamingResponseBody body() throws IOException {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"x.json\"");
        ResponseEntity<StreamingResponseBody> entity = responder.respond(request, response, export, headers);
        assertThat(entity.getStatusCode().value()).isEqualTo(200);
        // Spring 7 의 HttpHeaders 는 Map 이 아니다
        assertThat(entity.getHeaders().isEmpty()).as("헤더는 이미 보냈다").isTrue();
        return entity.getBody();
    }

    @Test
    @DisplayName("상태 200·헤더를 요청 스레드에서 바로 보낸다 (스트리밍 스레드가 보안 헤더를 같이 쓰지 않게)")
    void sendsHeadersOnRequestThread() throws IOException {
        body();

        assertThat(response.isCommitted()).isTrue();
        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getContentType()).isEqualTo(MediaType.APPLICATION_JSON_VALUE);
        assertThat(response.getHeaders(HttpHeaders.CONTENT_DISPOSITION)).containsExactly("attachment; filename=\"x.json\"");
    }

    @Test
    @DisplayName("이 요청만 비동기 시간 제한 2분, 끝날 때 자리를 돌려주는 인터셉터를 단다")
    void timeoutAndCompletionInterceptor() throws Exception {
        WebAsyncManager asyncManager = WebAsyncUtils.getAsyncManager(request);
        AsyncWebRequest asyncWebRequest = mock(AsyncWebRequest.class);
        asyncManager.setAsyncWebRequest(asyncWebRequest);

        body();

        verify(asyncWebRequest).setTimeout(ExportStreamResponder.STREAM_TIMEOUT.toMillis());
        CallableProcessingInterceptor interceptor = asyncManager.getCallableInterceptor(ExportStreamResponder.class.getName());
        assertThat(interceptor).isNotNull();
        interceptor.afterCompletion(null, null);
        verify(export).close();
    }

    @Test
    @DisplayName("헤더를 보내기 전에 클라이언트가 끊으면 자리를 바로 돌려준다")
    void flushFailureCloses() {
        jakarta.servlet.http.HttpServletResponse gone = new jakarta.servlet.http.HttpServletResponseWrapper(response) {
            @Override
            public void flushBuffer() throws IOException {
                throw new ClientAbortException("gone");
            }
        };
        assertThatThrownBy(() -> responder.respond(request, gone, export, new HttpHeaders()))
                .isInstanceOf(ClientAbortException.class);
        verify(export).close();
    }

    @Test
    @DisplayName("응답을 만들다 실패하면 자리를 바로 돌려준다")
    void respondFailureCloses() {
        assertThatThrownBy(() -> responder.respond(null, response, export, new HttpHeaders()))
                .isInstanceOf(RuntimeException.class);
        verify(export).close();
    }

    @Nested
    @DisplayName("본문 쓰기")
    class Stream {

        @Test
        @DisplayName("성공: 쓰고 자리를 돌려준다, 요청 스레드의 MDC(요청 ID)로 로그를 남긴다")
        void success() throws IOException {
            MDC.put("requestId", "req-1");
            StreamingResponseBody body = body();
            MDC.clear();
            AtomicReference<String> requestIdWhileWriting = new AtomicReference<>();
            doAnswer(invocation -> {
                requestIdWhileWriting.set(MDC.get("requestId"));
                invocation.<OutputStream>getArgument(0).write("{}".getBytes(StandardCharsets.UTF_8));
                return null;
            }).when(export).writeTo(any());
            ByteArrayOutputStream out = new ByteArrayOutputStream();

            body.writeTo(out);

            assertThat(out.toString(StandardCharsets.UTF_8)).isEqualTo("{}");
            assertThat(requestIdWhileWriting.get()).isEqualTo("req-1");
            assertThat(MDC.get("requestId")).as("스트리밍 스레드 MDC 는 원래대로").isNull();
            verify(export).close();
        }

        @Test
        @DisplayName("본문 도중 실패: 연결을 끊는 예외로 바꾸고, 원인은 알림으로 남긴다, 자리 반환")
        void failureAfterCommit() throws IOException {
            StreamingResponseBody body = body();
            IllegalStateException cause = new IllegalStateException("db");
            doThrow(cause).when(export).writeTo(any());

            assertThatThrownBy(() -> body.writeTo(new ByteArrayOutputStream()))
                    .isInstanceOf(ExportStreamAbortedException.class)
                    .hasMessageContaining("IllegalStateException");

            verify(alertService).sendServerErrorAlert(eq(cause), any(), eq(ErrorSeverity.CRITICAL));
            verify(export).close();
        }

        @Test
        @DisplayName("본문 도중 클라이언트가 끊음: 원래 예외 그대로 (조용히), 알림 없음, 자리 반환")
        void clientGoneAfterCommit() throws IOException {
            StreamingResponseBody body = body();
            doThrow(new AsyncRequestNotUsableException("gone")).when(export).writeTo(any());

            assertThatThrownBy(() -> body.writeTo(new ByteArrayOutputStream()))
                    .isInstanceOf(AsyncRequestNotUsableException.class);

            verify(alertService, never()).sendServerErrorAlert(any(), any(), any());
            verify(export).close();
        }
    }

    @Test
    @DisplayName("클라이언트 끊김 판별: Tomcat ClientAbortException·broken pipe·connection reset (원인 사슬 포함)")
    void clientGone() {
        assertThat(ExportStreamResponder.isClientGone(new ClientAbortException())).isTrue();
        assertThat(ExportStreamResponder.isClientGone(new IOException("Broken pipe"))).isTrue();
        assertThat(ExportStreamResponder.isClientGone(
                new RuntimeException(new IOException("Connection reset by peer")))).isTrue();
        assertThat(ExportStreamResponder.isClientGone(new IOException("Stream closed"))).isFalse();
        assertThat(ExportStreamResponder.isClientGone(new IllegalStateException("db"))).isFalse();
    }

    @Test
    @DisplayName("시간 초과: 보내기 전이면 Spring 기본 처리(503), 보낸 뒤면 연결을 끊는 예외를 결과로")
    void timeout() throws Exception {
        ExportStreamResponder.CloseOnCompletion interceptor =
                new ExportStreamResponder.CloseOnCompletion(export, response, new AtomicBoolean());

        assertThat(interceptor.handleTimeout(null, null)).isSameAs(CallableProcessingInterceptor.RESULT_NONE);
        response.setCommitted(true);
        assertThat(interceptor.handleTimeout(null, null)).isInstanceOf(ExportStreamAbortedException.class);
    }

    @Test
    @DisplayName("요청이 끝나도 스트리밍을 시작했으면 자리는 스트리밍 스레드가 끝날 때 돌려준다 (시간 초과 직후 한도 초과 방지, 리뷰)")
    void afterCompletionReleasesOnlyIfStreamingNeverStarted() {
        AtomicBoolean streaming = new AtomicBoolean();
        ExportStreamResponder.CloseOnCompletion interceptor =
                new ExportStreamResponder.CloseOnCompletion(export, response, streaming);

        streaming.set(true);
        interceptor.afterCompletion(null, null);
        org.mockito.Mockito.verify(export, org.mockito.Mockito.never()).close();

        streaming.set(false);
        interceptor.afterCompletion(null, null);
        org.mockito.Mockito.verify(export).close();
    }

    @Test
    @DisplayName("시간 초과로 끊긴 스트리밍(interrupt)은 장애가 아니다 - DB 대기 중이면 감싸여 와도 알아본다")
    void interruptedIsRecognized() {
        assertThat(ExportStreamResponder.isInterrupted(
                new RuntimeException(new java.sql.SQLException("wait", new InterruptedException())))).isTrue();
        assertThat(ExportStreamResponder.isInterrupted(new java.io.InterruptedIOException())).isTrue();
        assertThat(ExportStreamResponder.isInterrupted(new IllegalStateException("db"))).isFalse();
    }
}

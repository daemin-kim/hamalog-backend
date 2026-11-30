package com.Hamalog.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;

import com.Hamalog.domain.member.Member;
import com.Hamalog.service.export.ExportConcurrencyLimiter;
import com.Hamalog.service.export.ExportCsvWriter;
import com.Hamalog.service.export.ExportJsonWriter;
import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 내보내기 스트리밍을 실제 Tomcat·HTTP 로 확인 (MockMvc 로는 연결 끊김·chunked 종료를 볼 수 없다).
 * 본문 쓰기(ExportJsonWriter·ExportCsvWriter)만 가짜로 바꿔 느린·실패하는·끝없는 내보내기를 만든다.
 */
@DisplayName("E2E(HTTP): 내보내기 스트리밍 - 중간 실패·동시 실행 제한·클라이언트 끊김")
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class ExportStreamingHttpTest extends BaseE2ETest {

    private static final byte[] CHUNK = new byte[8 * 1024];

    static {
        Arrays.fill(CHUNK, (byte) 'x');
    }

    @LocalServerPort
    private int port;

    @MockitoBean
    private ExportJsonWriter jsonWriter;

    @MockitoBean
    private ExportCsvWriter csvWriter;

    @Autowired
    private ExportConcurrencyLimiter limiter;

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final CountDownLatch release = new CountDownLatch(1);

    @AfterEach
    void releaseBlockedExports() {
        release.countDown();
    }

    @Test
    @DisplayName("성공: 200 + 파일 헤더 한 번씩 + 보안 헤더, Content-Length 없이 chunked")
    void successHeaders() throws Exception {
        String token = loginToken(testLoginId);
        doAnswer(invocation -> {
            invocation.<OutputStream>getArgument(2).write("{\"meta\":{}}".getBytes(StandardCharsets.UTF_8));
            return null;
        }).when(jsonWriter).write(any(), any(), any());

        HttpResponse<String> response = http.send(get("/export/my-data/download", token), HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).isEqualTo("{\"meta\":{}}");
        assertThat(response.headers().allValues("Content-Type")).containsExactly("application/json");
        assertThat(response.headers().allValues("Content-Disposition"))
                .containsExactly("attachment; filename=\"hamalog-all-records_" + com.Hamalog.config.TestClockConfig.NOW.toLocalDate()
                        + ".json\"");
        assertThat(response.headers().allValues("X-Content-Type-Options")).containsExactly("nosniff");
        assertThat(response.headers().firstValue("Cache-Control")).isPresent();
        assertThat(response.headers().firstValue("Content-Length")).isEmpty();
        assertThat(response.headers().firstValue("Transfer-Encoding")).hasValue("chunked");
        awaitReleased(testMember.getMemberId());
    }

    @Test
    @DisplayName("응답을 보내기 시작한 뒤 실패하면 연결을 끊는다 - 받다 만 파일이 200 완성본으로 오지 않음, 자리는 돌려준다")
    void failureAfterCommitAbortsConnection() throws Exception {
        String token = loginToken(testLoginId);
        doAnswer(invocation -> {
            OutputStream out = invocation.getArgument(2);
            for (int i = 0; i < 25; i++) {
                out.write(CHUNK);
            }
            out.flush();
            throw new IllegalStateException("DB 연결이 끊김 (테스트)");
        }).when(jsonWriter).write(any(), any(), any());

        assertThatThrownBy(() -> http.send(get("/export/my-data/download", token), HttpResponse.BodyHandlers.ofByteArray()))
                .as("chunked 마지막 조각 없이 끊겨 전송 실패")
                .isInstanceOf(IOException.class);
        awaitReleased(testMember.getMemberId());
    }

    @Test
    @DisplayName("앞부분(회원·스케줄)을 읽다 실패하면 응답을 보내기 전이라 표준 500 에러 JSON (첨부 파일 헤더 없이), 자리 반환")
    void failureBeforeCommitIsStandardError() throws Exception {
        String token = loginToken(testLoginId);
        when(jsonWriter.prepare(anyLong(), any())).thenThrow(new IllegalStateException("DB 연결이 끊김 (테스트)"));

        HttpResponse<String> response = http.send(get("/export/my-data/download", token), HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(500);
        assertThat(response.headers().firstValue("Content-Disposition")).as("에러 JSON 이 파일로 받아지지 않게").isEmpty();
        assertThat(objectMapper.readTree(response.body()).get("code").asText()).isEqualTo("INTERNAL_ERROR");
        awaitReleased(testMember.getMemberId());
    }

    @Test
    @DisplayName("같은 회원이 만드는 중이면 429 EXPORT_IN_PROGRESS + Retry-After (JSON·CSV 공통), 끝나면 다시 받을 수 있다")
    void secondExportOfSameMemberIs429() throws Exception {
        String token = loginToken(testLoginId);
        blockJsonUntilReleased();

        CompletableFuture<HttpResponse<byte[]>> first = http.sendAsync(get("/export/my-data", token),
                HttpResponse.BodyHandlers.ofByteArray());
        awaitRunning(testMember.getMemberId());

        HttpResponse<String> second = http.send(get("/export/my-data/download", token), HttpResponse.BodyHandlers.ofString());
        HttpResponse<String> csv = http.send(get("/export/medication-records", token), HttpResponse.BodyHandlers.ofString());

        assertThat(second.statusCode()).isEqualTo(429);
        assertThat(second.headers().firstValue("Retry-After")).hasValue("5");
        assertThat(objectMapper.readTree(second.body()).get("code").asText()).isEqualTo("EXPORT_IN_PROGRESS");
        assertThat(csv.statusCode()).isEqualTo(429);

        release.countDown();
        HttpResponse<byte[]> firstResponse = first.get(10, TimeUnit.SECONDS);
        assertThat(firstResponse.statusCode()).isEqualTo(200);
        assertThat(firstResponse.headers().firstValue("Content-Length")).as("스트리밍 - 길이 없음").isEmpty();
        assertThat(firstResponse.body()).hasSize(CHUNK.length);
        awaitReleased(testMember.getMemberId());
        HttpResponse<byte[]> again = http.send(get("/export/my-data", token), HttpResponse.BodyHandlers.ofByteArray());
        assertThat(again.statusCode()).isEqualTo(200);
    }

    @Test
    @DisplayName("서버 전체 동시 내보내기 한도(3)를 넘으면 503 SERVICE_UNAVAILABLE + Retry-After")
    void globalCapIs503() throws Exception {
        blockJsonUntilReleased();
        List<Member> members = new ArrayList<>();
        List<CompletableFuture<HttpResponse<byte[]>>> running = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            String loginId = "cap" + i + java.util.UUID.randomUUID().toString().substring(0, 6) + "@hamalog.com";
            members.add(createTestMember(loginId, TEST_PASSWORD, TEST_NAME));
            running.add(http.sendAsync(get("/export/my-data", loginToken(loginId)), HttpResponse.BodyHandlers.ofByteArray()));
        }
        for (Member member : members) {
            awaitRunning(member.getMemberId());
        }

        HttpResponse<String> fourth = http.send(get("/export/my-data", loginToken(testLoginId)),
                HttpResponse.BodyHandlers.ofString());

        assertThat(fourth.statusCode()).isEqualTo(503);
        assertThat(fourth.headers().firstValue("Retry-After")).hasValue("10");
        JsonNode body = objectMapper.readTree(fourth.body());
        assertThat(body.get("code").asText()).isEqualTo("SERVICE_UNAVAILABLE");

        release.countDown();
        for (CompletableFuture<HttpResponse<byte[]>> response : running) {
            assertThat(response.get(10, TimeUnit.SECONDS).statusCode()).isEqualTo(200);
        }
        for (Member member : members) {
            awaitReleased(member.getMemberId());
        }
    }

    @Test
    @DisplayName("클라이언트가 받다가 끊으면 쓰기가 실패하고 자리를 돌려준다 (다음 내보내기 가능)")
    void clientAbortReleasesPermit() throws Exception {
        String token = loginToken(testLoginId);
        // 끝없이 쓰는 CSV - 클라이언트가 끊어야만 멈춘다
        doAnswer(invocation -> {
            OutputStream out = invocation.getArgument(1);
            while (true) {
                out.write(CHUNK);
                out.flush();
            }
        }).when(csvWriter).write(any(), any());

        try (Socket socket = new Socket("localhost", port)) {
            socket.getOutputStream().write(("GET /export/medication-records HTTP/1.1\r\nHost: localhost\r\n"
                    + "Authorization: Bearer " + token + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
            socket.getOutputStream().flush();
            InputStream in = socket.getInputStream();
            byte[] head = in.readNBytes(4096);
            assertThat(new String(head, StandardCharsets.ISO_8859_1)).startsWith("HTTP/1.1 200");
            awaitRunning(testMember.getMemberId());
            socket.setSoLinger(true, 0); // RST 로 바로 끊기
        }

        awaitReleased(testMember.getMemberId());
        doAnswer(invocation -> null).when(csvWriter).write(any(), any());
        HttpResponse<String> next = http.send(get("/export/medication-records", token), HttpResponse.BodyHandlers.ofString());
        assertThat(next.statusCode()).isEqualTo(200);
    }

    private void blockJsonUntilReleased() throws IOException {
        doAnswer(invocation -> {
            OutputStream out = invocation.getArgument(2);
            out.write(CHUNK);
            out.flush();
            assertThat(release.await(20, TimeUnit.SECONDS)).isTrue();
            return null;
        }).when(jsonWriter).write(any(), any(), any());
    }

    private HttpRequest get(String path, String token) {
        return HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Authorization", "Bearer " + token)
                .timeout(Duration.ofSeconds(20))
                .GET().build();
    }

    private String loginToken(String loginId) throws Exception {
        return login(loginId, TEST_PASSWORD).token();
    }

    private void awaitRunning(Long memberId) throws InterruptedException {
        await(() -> limiter.isRunning(memberId), "내보내기 시작");
    }

    private void awaitReleased(Long memberId) throws InterruptedException {
        await(() -> !limiter.isRunning(memberId), "내보내기 자리 반환");
    }

    private static void await(java.util.function.BooleanSupplier condition, String what) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() > deadline) {
                throw new AssertionError(what + " 를 10초 안에 보지 못함");
            }
            Thread.sleep(20);
        }
    }
}

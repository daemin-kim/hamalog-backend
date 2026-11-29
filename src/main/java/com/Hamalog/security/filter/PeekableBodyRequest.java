package com.Hamalog.security.filter;

import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.SequenceInputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

/**
 * 요청 본문의 앞부분을 미리 읽어 볼 수 있게 하는 래퍼 (레이트 리밋이 로그인 ID 를 키로 쓰려고).
 *
 * <p>앞 {@code limit} 바이트만 메모리에 담고, 컨트롤러는 담아 둔 앞부분 + 나머지 원래 스트림을 이어서 읽는다.
 * 큰 본문을 통째로 메모리에 올리지 않는다.
 */
final class PeekableBodyRequest extends HttpServletRequestWrapper {

    private final byte[] head;
    private final boolean complete;
    private boolean streamOpened;

    private PeekableBodyRequest(HttpServletRequest request, byte[] head, boolean complete) {
        super(request);
        this.head = head;
        this.complete = complete;
    }

    static PeekableBodyRequest wrap(HttpServletRequest request, int limit) throws IOException {
        InputStream in = request.getInputStream();
        byte[] head = in.readNBytes(limit + 1);
        boolean complete = head.length <= limit;
        return new PeekableBodyRequest(request, head, complete);
    }

    /** 앞부분 전체가 본문 전부일 때만 그 내용, 아니면 null (잘린 JSON 을 해석하지 않는다) */
    byte[] completeBody() {
        return complete ? head : null;
    }

    @Override
    public ServletInputStream getInputStream() throws IOException {
        InputStream source = streamOpened || complete
                ? new ByteArrayInputStream(head)
                : new SequenceInputStream(new ByteArrayInputStream(head), super.getInputStream());
        streamOpened = true;
        return new DelegatingServletInputStream(source, complete);
    }

    @Override
    public BufferedReader getReader() throws IOException {
        String encoding = getCharacterEncoding();
        Charset charset = encoding == null ? StandardCharsets.UTF_8 : Charset.forName(encoding);
        return new BufferedReader(new InputStreamReader(getInputStream(), charset));
    }

    private static final class DelegatingServletInputStream extends ServletInputStream {

        private final InputStream source;
        private final boolean inMemory;
        private boolean finished;

        DelegatingServletInputStream(InputStream source, boolean inMemory) {
            this.source = source;
            this.inMemory = inMemory;
        }

        @Override
        public int read() throws IOException {
            int value = source.read();
            finished = value < 0;
            return value;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            int count = source.read(buffer, offset, length);
            finished = count < 0;
            return count;
        }

        @Override
        public boolean isFinished() {
            return finished;
        }

        @Override
        public boolean isReady() {
            return inMemory || !finished;
        }

        @Override
        public void setReadListener(ReadListener readListener) {
            throw new UnsupportedOperationException("비동기 읽기는 지원하지 않습니다");
        }
    }
}

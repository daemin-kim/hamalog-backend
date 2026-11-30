package com.Hamalog.service.export;

import java.io.IOException;
import java.io.OutputStream;

/**
 * 준비가 끝난 내보내기 하나 - 응답 본문에 쓸 내용과 실행 자리({@link ExportPermit}).
 *
 * <p>검증·자리 잡기는 {@link ExportService} 가 요청 스레드에서 끝냈으므로 {@link #writeTo} 는 바로 본문을 쓴다.
 * 쓰기가 끝나거나 실패하면 {@link #close()} 로 자리를 돌려준다 (여러 번 불러도 된다).
 */
public final class ExportStream implements AutoCloseable {

    /** 본문 쓰기 */
    @FunctionalInterface
    public interface Body {
        void writeTo(OutputStream out) throws IOException;
    }

    private final ExportPermit permit;
    private final Body body;

    ExportStream(ExportPermit permit, Body body) {
        this.permit = permit;
        this.body = body;
    }

    /** 본문을 out 에 쓴다 (out 은 닫지 않는다) */
    public void writeTo(OutputStream out) throws IOException {
        body.writeTo(out);
    }

    /** 실행 자리를 돌려준다 */
    @Override
    public void close() {
        permit.close();
    }

    public boolean isClosed() {
        return permit.isReleased();
    }
}

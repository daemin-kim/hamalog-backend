package com.Hamalog.service.export;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 내보내기 실행 자리 하나 ({@link ExportConcurrencyLimiter#acquire}). 여러 번 닫아도 한 번만 돌려준다
 * (스트리밍 끝·비동기 요청 완료·오류 정리가 모두 닫으므로).
 */
public final class ExportPermit implements AutoCloseable {

    private final AtomicBoolean released = new AtomicBoolean();
    private final Runnable onRelease;

    ExportPermit(Runnable onRelease) {
        this.onRelease = onRelease;
    }

    /** 자리를 돌려준다 (두 번째부터는 아무것도 하지 않음) */
    @Override
    public void close() {
        if (released.compareAndSet(false, true)) {
            onRelease.run();
        }
    }

    public boolean isReleased() {
        return released.get();
    }
}

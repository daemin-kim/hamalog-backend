package com.Hamalog.service.export;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.Hamalog.exception.DetailedCustomException;
import com.Hamalog.exception.ErrorCode;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("내보내기 동시 실행 제한")
class ExportConcurrencyLimiterTest {

    private final AtomicLong nanos = new AtomicLong();
    private final ExportConcurrencyLimiter limiter = new ExportConcurrencyLimiter(2, Duration.ofMinutes(5), nanos::get);

    @Test
    @DisplayName("같은 회원 두 번째는 429 EXPORT_IN_PROGRESS + Retry-After 5, 돌려주면 다시 잡힌다")
    void onePerMember() {
        ExportPermit first = limiter.acquire(1L);

        assertThatThrownBy(() -> limiter.acquire(1L))
                .isInstanceOfSatisfying(DetailedCustomException.class, e -> {
                    assertThat(e.getErrorCode()).isEqualTo(ErrorCode.EXPORT_IN_PROGRESS);
                    assertThat(e.getStatus().value()).isEqualTo(429);
                    assertThat(e.getHeaders()).containsEntry("Retry-After", "5");
                });

        first.close();
        assertThat(limiter.isRunning(1L)).isFalse();
        assertThat(limiter.acquire(1L).isReleased()).isFalse();
    }

    @Test
    @DisplayName("서버 전체 한도를 넘으면 503 SERVICE_UNAVAILABLE + Retry-After 10 (다른 회원이라도)")
    void globalCap() {
        limiter.acquire(1L);
        ExportPermit second = limiter.acquire(2L);

        assertThatThrownBy(() -> limiter.acquire(3L))
                .isInstanceOfSatisfying(DetailedCustomException.class, e -> {
                    assertThat(e.getErrorCode()).isEqualTo(ErrorCode.SERVICE_UNAVAILABLE);
                    assertThat(e.getStatus().value()).isEqualTo(503);
                    assertThat(e.getHeaders()).containsEntry("Retry-After", "10");
                });
        assertThat(limiter.isRunning(3L)).as("거절된 요청은 자리를 잡지 않음").isFalse();

        second.close();
        limiter.acquire(3L);
        assertThat(limiter.runningCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("여러 번 닫아도 한 번만 돌려준다 - 지난 자리를 늦게 닫아도 새로 잡은 자리는 남는다")
    void closeIsIdempotent() {
        ExportPermit first = limiter.acquire(1L);
        first.close();
        ExportPermit second = limiter.acquire(1L);

        first.close();

        assertThat(limiter.isRunning(1L)).isTrue();
        second.close();
        second.close();
        assertThat(limiter.runningCount()).isZero();
    }

    @Test
    @DisplayName("돌려받지 못한 자리는 리스 시간(5분)이 지나면 버린다")
    void expiredLeaseIsDropped() {
        limiter.acquire(1L);
        limiter.acquire(2L);
        nanos.addAndGet(Duration.ofMinutes(5).toNanos());
        assertThatThrownBy(() -> limiter.acquire(1L)).as("아직 5분 안").isInstanceOf(DetailedCustomException.class);

        nanos.addAndGet(1);

        assertThat(limiter.acquire(1L).isReleased()).isFalse();
        assertThat(limiter.runningCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("한도는 1 이상")
    void invalidCap() {
        assertThatThrownBy(() -> new ExportConcurrencyLimiter(0)).isInstanceOf(IllegalArgumentException.class);
    }
}

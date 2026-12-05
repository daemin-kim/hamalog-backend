package com.Hamalog.service.export;

import com.Hamalog.exception.DetailedCustomException;
import com.Hamalog.exception.ErrorCode;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.function.LongSupplier;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 내보내기 동시 실행 제한 (프로세스 안).
 *
 * <ul>
 *   <li>회원당 1개 - 이미 만드는 중이면 {@code 429 EXPORT_IN_PROGRESS} + {@code Retry-After}.</li>
 *   <li>서버 전체 {@code hamalog.export.max-concurrent}개 (기본 3) - 넘으면 {@code 503 SERVICE_UNAVAILABLE} + {@code Retry-After}.
 *       내보내기는 조각(500건)마다 짧은 읽기 트랜잭션으로 DB 커넥션을 잡는다. 운영 커넥션 풀이 5개라 내보내기가 동시에
 *       조각을 읽는 순간에도 다른 요청용으로 2개가 남게 3으로 둔다.</li>
 * </ul>
 *
 * <p>자리는 {@link ExportPermit#close()} 로 돌려준다 (스트리밍이 끝나거나 실패·클라이언트 끊김·비동기 요청 완료 때).
 * 그래도 놓친 자리는 {@link #DEFAULT_LEASE} 가 지나면 버린다 - 비동기 요청 시간 제한(2분)보다 길어, 정상 실행 중인 자리를 뺏지 않는다.
 *
 * <p>인스턴스가 하나라 메모리로 센다. 앱 인스턴스를 늘리면 회원당 1개·전체 한도가 인스턴스마다 따로 걸린다
 * (늘릴 때는 Redis {@code SET key NX PX}(TTL = 리스 시간) 로 회원 잠금을 옮긴다).
 */
@Component
@Slf4j
public class ExportConcurrencyLimiter {

    /** 회원당 1개 초과 - 보통 내보내기는 몇 초 안에 끝난다 */
    static final String RETRY_AFTER_IN_PROGRESS_SECONDS = "5";
    /** 서버 전체 한도 초과 (nginx 503 과 같은 10초) */
    static final String RETRY_AFTER_BUSY_SECONDS = "10";
    /** 돌려받지 못한 자리를 버리는 시간 */
    static final Duration DEFAULT_LEASE = Duration.ofMinutes(5);

    private final int maxConcurrent;
    private final long leaseNanos;
    private final LongSupplier nanoTime;
    /** 회원 ID → 실행 중인 자리 (this 로 잠금) */
    private final Map<Long, Lease> running = new HashMap<>();

    @Autowired
    public ExportConcurrencyLimiter(@Value("${hamalog.export.max-concurrent:3}") int maxConcurrent) {
        this(maxConcurrent, DEFAULT_LEASE, System::nanoTime);
    }

    ExportConcurrencyLimiter(int maxConcurrent, Duration lease, LongSupplier nanoTime) {
        if (maxConcurrent < 1) {
            throw new IllegalArgumentException("hamalog.export.max-concurrent 는 1 이상이어야 합니다: " + maxConcurrent);
        }
        this.maxConcurrent = maxConcurrent;
        this.leaseNanos = lease.toNanos();
        this.nanoTime = nanoTime;
    }

    /**
     * 내보내기 자리를 잡는다.
     *
     * @throws DetailedCustomException 같은 회원이 실행 중이면 429 EXPORT_IN_PROGRESS, 서버 전체 한도면 503 SERVICE_UNAVAILABLE
     *                                 (둘 다 Retry-After 헤더)
     */
    public ExportPermit acquire(Long memberId) {
        Lease lease;
        synchronized (this) {
            long now = nanoTime.getAsLong();
            dropExpired(now);
            if (running.containsKey(memberId)) {
                throw new DetailedCustomException(ErrorCode.EXPORT_IN_PROGRESS, null,
                        Map.of("Retry-After", RETRY_AFTER_IN_PROGRESS_SECONDS));
            }
            if (running.size() >= maxConcurrent) {
                log.warn("[EXPORT_BUSY] 동시 내보내기 한도 {}개가 찼다 - memberId={} 는 503", maxConcurrent, memberId);
                throw new DetailedCustomException(ErrorCode.SERVICE_UNAVAILABLE, null,
                        Map.of("Retry-After", RETRY_AFTER_BUSY_SECONDS));
            }
            lease = new Lease(memberId, now);
            running.put(memberId, lease);
        }
        return new ExportPermit(() -> release(lease));
    }

    /** 회원의 내보내기가 실행 중인지 */
    public synchronized boolean isRunning(Long memberId) {
        return running.containsKey(memberId);
    }

    /** 실행 중인 내보내기 수 */
    public synchronized int runningCount() {
        return running.size();
    }

    private synchronized void release(Lease lease) {
        running.remove(lease.memberId, lease);
    }

    private void dropExpired(long now) {
        running.values().removeIf(lease -> {
            boolean expired = now - lease.startedAt > leaseNanos;
            if (expired) {
                log.warn("[EXPORT_LEASE_EXPIRED] 돌려받지 못한 내보내기 자리를 버린다 - memberId={}", lease.memberId);
            }
            return expired;
        });
    }

    /** 실행 자리 (같은 회원이라도 잡을 때마다 다른 객체 - 지난 자리를 닫아도 새 자리는 남는다) */
    private static final class Lease {
        private final Long memberId;
        private final long startedAt;

        private Lease(Long memberId, long startedAt) {
            this.memberId = memberId;
            this.startedAt = startedAt;
        }
    }
}

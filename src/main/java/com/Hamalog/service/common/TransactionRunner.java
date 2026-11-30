package com.Hamalog.service.common;

import com.Hamalog.exception.DataIntegrityViolations;
import java.util.Optional;
import java.util.function.Supplier;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 단계마다 따로 트랜잭션을 연다 (유니크 제약이 걸린 행의 "없으면 만들기" 동시 요청 처리용).
 *
 * <p>"조회 → 없으면 저장" 을 한 트랜잭션에서 하면 동시 요청 둘이 모두 "없음" 을 보고 저장해 한쪽이 유니크 위반(409)이 된다.
 * 같은 트랜잭션에서 위반을 잡아 다시 읽을 수도 없다 - 예외가 난 트랜잭션은 롤백 전용이 되고,
 * MySQL REPEATABLE READ 는 첫 조회 때 만든 스냅샷을 계속 보여 줘서 다른 요청이 방금 만든 행이 보이지 않는다.
 * 그래서 조회·생성·다시 조회를 각자 짧은 트랜잭션으로 한다.
 *
 * <p>부르는 메서드는 {@code Propagation.SUPPORTS} 로 둔다: 요청(컨트롤러)에서 부르면 바깥 트랜잭션이 없어 단계마다 새로 열리고
 * (바깥 트랜잭션이 커넥션을 쥔 채 커넥션을 하나 더 잡지 않으므로 풀이 마르지 않음), 이미 트랜잭션 안에서 부르면
 * 그 트랜잭션에 참여한다 - 그때는 원자성을 바깥이 책임지므로 위반을 잡지 않고 그대로 던진다.
 *
 * <p>주의: SUPPORTS 범위 안에서 이 러너를 거치지 않고 저장소를 먼저 부르면(트랜잭션 없는 조회), 그 조회가 잡은 커넥션을
 * 범위가 끝날 때까지 쥐고 있어 그 뒤 단계가 커넥션을 하나 더 연다. 조회도 모두 {@link #read(Supplier)} 로 감싸야 '요청 하나에
 * 커넥션 하나'가 지켜진다 (로그인 실패 기록에서 풀 1개로 재현된 사례 - 그래서 이메일 로그인은 바깥 트랜잭션 없이 돈다).
 */
@Component
@Slf4j
public class TransactionRunner {

    private final TransactionTemplate write;
    private final TransactionTemplate read;

    public TransactionRunner(PlatformTransactionManager transactionManager) {
        this.write = new TransactionTemplate(transactionManager);
        this.write.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRED);
        this.read = new TransactionTemplate(transactionManager);
        this.read.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRED);
        this.read.setReadOnly(true);
    }

    /** 쓰기 트랜잭션 (밖에 트랜잭션이 없으면 새로, RuntimeException 이면 롤백) */
    public <T> T write(Supplier<T> work) {
        return write.execute(status -> work.get());
    }

    /** 읽기 전용 트랜잭션 (밖에 트랜잭션이 없으면 새로) */
    public <T> T read(Supplier<T> work) {
        return read.execute(status -> work.get());
    }

    /** 바깥 트랜잭션 안에서 불렸는지 (그러면 단계별 트랜잭션을 따로 열 수 없다) */
    public boolean inOuterTransaction() {
        return TransactionSynchronizationManager.isActualTransactionActive();
    }

    /**
     * 있으면 읽고, 없으면 만든다. 동시에 다른 요청이 먼저 만들어 유니크 위반이 나면 새 트랜잭션에서 다시 읽는다.
     *
     * @param find   조회 (읽기 트랜잭션)
     * @param create 생성 - 저장 시 유니크 위반이 바로 드러나도록 flush 한다 (쓰기 트랜잭션)
     */
    public <T> T findOrCreate(Supplier<Optional<T>> find, Supplier<T> create) {
        if (inOuterTransaction()) {
            return find.get().orElseGet(create);
        }
        Optional<T> existing = read(find);
        if (existing.isPresent()) {
            return existing.get();
        }
        try {
            return write(create);
        } catch (DataIntegrityViolationException e) {
            if (!DataIntegrityViolations.isUniqueViolation(e)) {
                throw e;
            }
            log.info("동시 요청이 먼저 만든 행을 다시 읽음 - {}", e.getMostSpecificCause().getClass().getSimpleName());
            return read(find).orElseThrow(() -> e);
        }
    }
}

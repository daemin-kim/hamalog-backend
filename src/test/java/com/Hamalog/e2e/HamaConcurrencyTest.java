package com.Hamalog.e2e;

import static org.assertj.core.api.Assertions.assertThat;

import com.Hamalog.config.TestClockConfig;
import com.Hamalog.domain.hama.AvatarItem;
import com.Hamalog.domain.hama.AvatarSlot;
import com.Hamalog.domain.hama.CoinLedger;
import com.Hamalog.domain.hama.CoinLedgerType;
import com.Hamalog.domain.hama.MemberWallet;
import com.Hamalog.dto.hama.request.HamaPurchaseRequest;
import com.Hamalog.dto.hama.response.HamaPurchaseResponse;
import com.Hamalog.exception.hama.InsufficientCoinsException;
import com.Hamalog.repository.hama.AvatarItemRepository;
import com.Hamalog.repository.hama.CoinLedgerRepository;
import com.Hamalog.repository.hama.MemberItemRepository;
import com.Hamalog.repository.hama.MemberWalletRepository;
import com.Hamalog.repository.hama.MissionCompletionRepository;
import com.Hamalog.repository.hama.PurchaseRepository;
import com.Hamalog.service.hama.HamaPurchaseService;
import com.Hamalog.service.hama.HamaWalletService;
import com.Hamalog.service.hama.MissionRewardService;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.IntFunction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 코인 동시성 테스트 (실제 트랜잭션, 여러 스레드)
 *
 * 같은 회원의 코인 요청은 지갑 행 잠금으로 한 줄로 처리된다:
 * 잔액이 음수가 되지 않고, 같은 미션·같은 멱등 키는 한 번만 반영된다.
 */
@DisplayName("동시성: 하마씨 코인")
class HamaConcurrencyTest extends BaseE2ETest {

    private static final int THREADS = 6;
    private static final LocalDate TODAY = TestClockConfig.NOW.toLocalDate();

    @Autowired
    private TransactionTemplate transactionTemplate;
    @Autowired
    private HamaWalletService hamaWalletService;
    @Autowired
    private HamaPurchaseService hamaPurchaseService;
    @Autowired
    private MissionRewardService missionRewardService;
    @Autowired
    private MemberWalletRepository memberWalletRepository;
    @Autowired
    private CoinLedgerRepository coinLedgerRepository;
    @Autowired
    private MissionCompletionRepository missionCompletionRepository;
    @Autowired
    private PurchaseRepository purchaseRepository;
    @Autowired
    private MemberItemRepository memberItemRepository;
    @Autowired
    private AvatarItemRepository avatarItemRepository;

    /**
     * 테스트 준비용 코인 지급 (운영 조정과 같은 경로: 지갑 잠금 → 적립 내역)
     */
    private void seedCoins(Long memberId, int coins) {
        transactionTemplate.executeWithoutResult(status -> {
            MemberWallet wallet = hamaWalletService.lockWallet(memberId);
            hamaWalletService.creditMission(wallet, coins, "테스트 지급", null, "TEST:SEED", TestClockConfig.NOW);
        });
    }

    /**
     * 시작 신호에 맞춰 THREADS 개를 동시에 실행하고 결과(또는 예외)를 모은다
     */
    private <T> List<Object> runConcurrently(IntFunction<T> task) throws InterruptedException {
        ExecutorService executor = Executors.newFixedThreadPool(THREADS);
        CountDownLatch ready = new CountDownLatch(THREADS);
        CountDownLatch start = new CountDownLatch(1);
        Queue<Object> results = new ConcurrentLinkedQueue<>();
        for (int i = 0; i < THREADS; i++) {
            int index = i;
            executor.submit(() -> {
                ready.countDown();
                try {
                    start.await();
                    results.add(task.apply(index));
                } catch (Throwable e) {
                    results.add(e);
                }
            });
        }
        ready.await(10, TimeUnit.SECONDS);
        start.countDown();
        executor.shutdown();
        assertThat(executor.awaitTermination(60, TimeUnit.SECONDS)).isTrue();
        return new ArrayList<>(results);
    }

    private int ledgerSum(Long memberId) {
        return coinLedgerRepository.findByMemberIdOrderByCoinLedgerIdDesc(memberId,
                        org.springframework.data.domain.PageRequest.of(0, 100)).stream()
                .mapToInt(CoinLedger::getAmount).sum();
    }

    private List<AvatarItem> paidItems(AvatarSlot slot) {
        return avatarItemRepository.findByActiveTrue().stream()
                .filter(item -> item.getSlot() == slot && !item.isDefaultItem())
                .toList();
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("서로 다른 아이템 구매 6건이 동시에 와도 잔액(25)을 넘겨 쓰지 않는다 → 2건만 성공, 잔액 = 25 - 결제액")
    void concurrentPurchasesNeverOverspend() throws Exception {
        Long memberId = testMember.getMemberId();
        seedCoins(memberId, 25);
        // 얼굴 10코인 × 5개 + 액세서리 15코인 1개 (모두 다른 아이템) → 어떤 순서든 2건만 살 수 있다
        List<AvatarItem> items = new ArrayList<>(paidItems(AvatarSlot.FACE));
        items.add(paidItems(AvatarSlot.ACCESSORY).get(0));
        assertThat(items).hasSize(THREADS);

        List<Object> results = runConcurrently(i -> hamaPurchaseService.purchase(memberId, "concurrent-" + i,
                new HamaPurchaseRequest(List.of(items.get(i).getAvatarItemId()), null)));

        List<HamaPurchaseResponse> succeeded = results.stream()
                .filter(HamaPurchaseResponse.class::isInstance).map(HamaPurchaseResponse.class::cast).toList();
        long insufficient = results.stream().filter(InsufficientCoinsException.class::isInstance).count();
        assertThat(succeeded).hasSize(2);
        assertThat(insufficient).isEqualTo(THREADS - 2);

        int spent = succeeded.stream().mapToInt(HamaPurchaseResponse::totalPrice).sum();
        MemberWallet wallet = memberWalletRepository.findById(memberId).orElseThrow();
        assertThat(wallet.getBalance()).isEqualTo(25 - spent).isGreaterThanOrEqualTo(0);
        assertThat(ledgerSum(memberId)).isEqualTo(wallet.getBalance());
        assertThat(memberItemRepository.findByMemberId(memberId)).hasSize(2);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("같은 Idempotency-Key 구매가 동시에 6번 와도 1번만 차감하고 모두 같은 결과")
    void sameIdempotencyKeyChargesOnce() throws Exception {
        Long memberId = testMember.getMemberId();
        seedCoins(memberId, 30);
        Long faceId = paidItems(AvatarSlot.FACE).get(0).getAvatarItemId();

        List<Object> results = runConcurrently(i -> hamaPurchaseService.purchase(memberId, "double-tap",
                new HamaPurchaseRequest(List.of(faceId), null)));

        assertThat(results).noneMatch(Throwable.class::isInstance);
        assertThat(results).extracting("balance").containsOnly(20);
        assertThat(results).extracting("totalPrice").containsOnly(10);
        assertThat(memberWalletRepository.findById(memberId).orElseThrow().getBalance()).isEqualTo(20);
        assertThat(purchaseRepository.findByMemberIdAndIdempotencyKey(memberId, "double-tap")).isPresent();
        assertThat(coinLedgerRepository.findByMemberIdOrderByCoinLedgerIdDesc(memberId,
                        org.springframework.data.domain.PageRequest.of(0, 100)))
                .filteredOn(ledger -> ledger.getType() == CoinLedgerType.PURCHASE).hasSize(1);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("출석이 동시에 6번 와도 1번만 지급 (5코인)")
    void concurrentAttendancePaysOnce() throws Exception {
        Long memberId = testMember.getMemberId();
        transactionTemplate.executeWithoutResult(status -> hamaWalletService.lockWallet(memberId));

        List<Object> results = runConcurrently(i -> missionRewardService.attend(memberId));

        assertThat(results).noneMatch(Throwable.class::isInstance);
        assertThat(results).extracting("awarded").containsOnlyOnce(true);
        assertThat(memberWalletRepository.findById(memberId).orElseThrow().getBalance()).isEqualTo(5);
        assertThat(missionCompletionRepository.findByMemberIdAndPeriodKey(memberId, TODAY.toString())).hasSize(1);
    }
}

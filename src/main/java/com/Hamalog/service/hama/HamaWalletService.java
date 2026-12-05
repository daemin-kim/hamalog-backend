package com.Hamalog.service.hama;

import com.Hamalog.domain.hama.CoinLedger;
import com.Hamalog.domain.hama.CoinLedgerType;
import com.Hamalog.domain.hama.MemberWallet;
import com.Hamalog.domain.medication.DosePolicy;
import com.Hamalog.repository.hama.CoinLedgerRepository;
import com.Hamalog.repository.hama.MemberWalletRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 코인 지갑 서비스 (잠금 · 적립 · 차감 · 내역)
 *
 * 동시성 규칙: 코인을 바꾸는 요청은 {@link #lockWallet} 으로 회원 지갑 행을 {@code SELECT … FOR UPDATE} 로 잠근 뒤,
 * 그다음에 달성 여부·보유 여부·멱등 키를 확인한다. 이 확인들이 다른 트랜잭션의 커밋 결과를 보도록
 * 호출하는 쓰기 트랜잭션은 READ_COMMITTED 로 연다 (MySQL 기본 REPEATABLE READ 는 잠금 전 스냅샷을 본다).
 *
 * @see MissionRewardService
 * @see HamaPurchaseService
 */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
@Slf4j
public class HamaWalletService {

    private final MemberWalletRepository memberWalletRepository;
    private final CoinLedgerRepository coinLedgerRepository;
    private final Clock clock;

    /**
     * 회원 지갑을 잠근다 (없으면 잔액 0 으로 만든 뒤 잠근다). 트랜잭션이 끝날 때까지 같은 회원의 코인 요청은 기다린다.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public MemberWallet lockWallet(Long memberId) {
        if (!memberWalletRepository.existsById(memberId)) {
            memberWalletRepository.insertIfAbsent(memberId, LocalDateTime.now(clock));
        }
        return memberWalletRepository.findByIdForUpdate(memberId)
                .orElseThrow(() -> new IllegalStateException("코인 지갑을 만들지 못했습니다. memberId=" + memberId));
    }

    /**
     * 미션 적립 (잠근 지갑에만)
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public CoinLedger creditMission(
            MemberWallet wallet, int coins, String title, Long completionId, String idempotencyKey,
            LocalDateTime now) {
        int balanceAfter = wallet.credit(coins, now);
        CoinLedger ledger = coinLedgerRepository.save(CoinLedger.mission(
                wallet.getMemberId(), coins, title, completionId, idempotencyKey, balanceAfter, now));
        log.info("코인 적립 - memberId: {}, coins: {}, balance: {}, key: {}",
                wallet.getMemberId(), coins, balanceAfter, idempotencyKey);
        return ledger;
    }

    /**
     * 구매 차감 (잠근 지갑에만, 잔액 검증은 호출 측에서 먼저)
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public CoinLedger debitPurchase(
            MemberWallet wallet, int price, String title, Long purchaseId, String idempotencyKey,
            LocalDateTime now) {
        int balanceAfter = wallet.debit(price, now);
        CoinLedger ledger = coinLedgerRepository.save(CoinLedger.purchase(
                wallet.getMemberId(), price, title, purchaseId, idempotencyKey, balanceAfter, now));
        log.info("코인 사용 - memberId: {}, price: {}, balance: {}, key: {}",
                wallet.getMemberId(), price, balanceAfter, idempotencyKey);
        return ledger;
    }

    /**
     * 현재 잔액 (지갑이 없으면 0)
     */
    public int getBalance(Long memberId) {
        return memberWalletRepository.findById(memberId).map(MemberWallet::getBalance).orElse(0);
    }

    /** 보상 연출에 한 번에 돌려줄 안 본 보상 최대 개수 (하루 상한 20 이라 미션 보상은 하루에 몇 개뿐) */
    public static final int UNSEEN_REWARDS_LIMIT = 20;

    /**
     * 하마씨 화면을 마지막으로 본 뒤 지급된 미션 보상 (오래된 순, 최대 {@link #UNSEEN_REWARDS_LIMIT}개) - 보상 '+n' 연출용.
     * 비어 있지 않으면 홈 아이콘 점 배지.
     *
     * <p>하마씨 화면을 한 번도 보지 않았으면(봤음 기록 없음) 오늘(04:00 기준 논리적 날짜) 지급된 보상만 - 예전에는 가장 오래된
     * 20개를 돌려줘 몇 달 전 보상의 '+n' 연출이 한꺼번에 나왔다.
     *
     * @param now 현재 시각 (업무 시각)
     */
    public List<CoinLedger> unseenRewards(MemberWallet wallet, LocalDateTime now) {
        if (wallet == null) {
            return List.of();
        }
        PageRequest limit = PageRequest.of(0, UNSEEN_REWARDS_LIMIT);
        if (wallet.getLastSeenLedgerId() == null) {
            LocalDateTime todayStart = DosePolicy.logicalDateOf(now).atTime(DosePolicy.DAY_START);
            return coinLedgerRepository.findByMemberIdAndTypeAndCreatedAtGreaterThanEqualOrderByCoinLedgerIdAsc(
                    wallet.getMemberId(), CoinLedgerType.MISSION, todayStart, limit);
        }
        return coinLedgerRepository.findByMemberIdAndTypeAndCoinLedgerIdGreaterThanOrderByCoinLedgerIdAsc(
                wallet.getMemberId(), CoinLedgerType.MISSION, wallet.getLastSeenLedgerId(), limit);
    }

    /**
     * 하마씨 화면을 봤다고 기록 (점 배지 끄기)
     *
     * @param upToLedgerId 앱이 연출로 보여 준 마지막 보상 내역 ID. null 이면 지금까지 전부.
     *                     GET 과 이 요청 사이에 새로 지급된 보상을 보지도 않고 '봤음'으로 넘기지 않게 한다.
     */
    @Transactional(rollbackFor = {Exception.class}, isolation = Isolation.READ_COMMITTED)
    public void markSeen(Long memberId, Long upToLedgerId) {
        MemberWallet wallet = lockWallet(memberId);
        Long latestLedgerId = coinLedgerRepository.findTopByMemberIdOrderByCoinLedgerIdDesc(memberId)
                .map(CoinLedger::getCoinLedgerId)
                .orElse(null);
        if (latestLedgerId == null) {
            return;
        }
        wallet.markSeen(upToLedgerId == null ? latestLedgerId : Math.min(upToLedgerId, latestLedgerId));
    }
}

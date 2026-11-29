package com.Hamalog.domain.hama;

import jakarta.persistence.*;
import java.time.LocalDateTime;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 코인 내역 (추가만 하고 고치지 않는다)
 *
 * - amount: 적립 +, 사용 −
 * - balanceAfter: 이 내역 반영 후 잔액
 * - idempotencyKey: 회원 안에서 유일 (미션 = MISSION:{코드}:{기간}, 구매 = PURCHASE:{Idempotency-Key}).
 *   같은 지급·결제가 두 번 기록되지 않게 하는 마지막 안전장치다.
 * - title: 내역 화면 표시용 ("오늘 약 기록", "잠옷 세트 구매")
 */
@Entity
@Table(name = "coin_ledger",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_coin_ledger_member_idempotency",
                columnNames = {"member_id", "idempotency_key"}),
        indexes = @Index(name = "idx_coin_ledger_member_id", columnList = "member_id, coin_ledger_id"))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class CoinLedger {

    public static final String REF_MISSION_COMPLETION = "MISSION_COMPLETION";
    public static final String REF_PURCHASE = "PURCHASE";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "coin_ledger_id")
    private Long coinLedgerId;

    @Column(name = "member_id", nullable = false)
    private Long memberId;

    @Column(name = "amount", nullable = false)
    private int amount;

    @Enumerated(EnumType.STRING)
    @Column(name = "type", length = 20, nullable = false)
    private CoinLedgerType type;

    @Column(name = "title", length = 100, nullable = false)
    private String title;

    @Column(name = "ref_type", length = 30)
    private String refType;

    @Column(name = "ref_id")
    private Long refId;

    @Column(name = "idempotency_key", length = 150, nullable = false)
    private String idempotencyKey;

    @Column(name = "balance_after", nullable = false)
    private int balanceAfter;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    private CoinLedger(
            Long memberId,
            int amount,
            CoinLedgerType type,
            String title,
            String refType,
            Long refId,
            String idempotencyKey,
            int balanceAfter,
            LocalDateTime createdAt
    ) {
        this.memberId = memberId;
        this.amount = amount;
        this.type = type;
        this.title = title;
        this.refType = refType;
        this.refId = refId;
        this.idempotencyKey = idempotencyKey;
        this.balanceAfter = balanceAfter;
        this.createdAt = createdAt;
    }

    /**
     * 미션 적립 내역
     */
    public static CoinLedger mission(
            Long memberId, int coins, String title, Long completionId, String idempotencyKey,
            int balanceAfter, LocalDateTime now) {
        return new CoinLedger(memberId, coins, CoinLedgerType.MISSION, title,
                REF_MISSION_COMPLETION, completionId, idempotencyKey, balanceAfter, now);
    }

    /**
     * 구매 사용 내역 (amount 는 음수로 저장)
     */
    public static CoinLedger purchase(
            Long memberId, int price, String title, Long purchaseId, String idempotencyKey,
            int balanceAfter, LocalDateTime now) {
        return new CoinLedger(memberId, -price, CoinLedgerType.PURCHASE, title,
                REF_PURCHASE, purchaseId, idempotencyKey, balanceAfter, now);
    }
}

package com.Hamalog.domain.hama;

import jakarta.persistence.*;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 아이템 구매 (멱등 키당 1건)
 *
 * 같은 Idempotency-Key 로 다시 요청하면 새로 결제하지 않고 이 행의 결과를 그대로 돌려준다.
 */
@Entity
@Table(name = "purchase",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_purchase_member_idempotency",
                columnNames = {"member_id", "idempotency_key"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Purchase {

    public static final int MAX_IDEMPOTENCY_KEY_LENGTH = 100;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "purchase_id")
    private Long purchaseId;

    @Column(name = "member_id", nullable = false)
    private Long memberId;

    @Column(name = "idempotency_key", length = MAX_IDEMPOTENCY_KEY_LENGTH, nullable = false)
    private String idempotencyKey;

    /** 실제로 결제한 아이템 ID (쉼표 구분, 요청 순서) */
    @Column(name = "item_ids", length = 500, nullable = false)
    private String itemIds;

    @Column(name = "total_price", nullable = false)
    private int totalPrice;

    /** 결제 직후 잔액 (재요청 응답용) */
    @Column(name = "balance_after", nullable = false)
    private int balanceAfter;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    public Purchase(
            Long memberId, String idempotencyKey, List<Long> itemIds, int totalPrice, int balanceAfter,
            LocalDateTime now) {
        this.memberId = memberId;
        this.idempotencyKey = idempotencyKey;
        this.itemIds = itemIds.stream().map(String::valueOf).collect(Collectors.joining(","));
        this.totalPrice = totalPrice;
        this.balanceAfter = balanceAfter;
        this.createdAt = now;
    }

    public List<Long> itemIdList() {
        if (itemIds == null || itemIds.isBlank()) {
            return List.of();
        }
        return Arrays.stream(itemIds.split(",")).map(Long::valueOf).toList();
    }

    /**
     * 코인 내역 멱등 키
     */
    public String ledgerKey() {
        return "PURCHASE:" + idempotencyKey;
    }
}

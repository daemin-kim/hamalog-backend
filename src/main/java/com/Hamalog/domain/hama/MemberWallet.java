package com.Hamalog.domain.hama;

import jakarta.persistence.*;
import java.time.LocalDateTime;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 회원 코인 지갑 (회원당 1행)
 *
 * 코인을 바꾸는 모든 요청(미션 지급·구매·착용 저장)은 이 행을 {@code SELECT … FOR UPDATE} 로 잠근 뒤 진행한다.
 * 그래서 같은 회원의 코인 요청은 한 줄로 처리되고, 잔액은 0 아래로 내려가지 않는다.
 * 행은 첫 코인 요청 때 원자적 insert-if-absent 로 만든다 (MemberWalletCustomRepository).
 * 코인은 현금 가치가 없다 (D25).
 */
@Entity
@Table(name = "member_wallet")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class MemberWallet {

    @Id
    @Column(name = "member_id")
    private Long memberId;

    @Column(name = "balance", nullable = false)
    private int balance;

    /** 하마씨 화면을 마지막으로 봤을 때의 마지막 코인 내역 ID (이후 지급된 보상이 있으면 홈 아이콘 점 배지) */
    @Column(name = "last_seen_ledger_id")
    private Long lastSeenLedgerId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @Version
    private Long version;

    public MemberWallet(Long memberId, LocalDateTime now) {
        this.memberId = memberId;
        this.balance = 0;
        this.createdAt = now;
    }

    /**
     * 적립
     *
     * @return 적립 후 잔액
     */
    public int credit(int amount, LocalDateTime now) {
        if (amount <= 0) {
            throw new IllegalArgumentException("적립 코인은 1 이상이어야 합니다.");
        }
        this.balance += amount;
        this.updatedAt = now;
        return balance;
    }

    /**
     * 차감 (잔액보다 많이 차감할 수 없다)
     *
     * @return 차감 후 잔액
     */
    public int debit(int amount, LocalDateTime now) {
        if (amount <= 0) {
            throw new IllegalArgumentException("차감 코인은 1 이상이어야 합니다.");
        }
        if (amount > balance) {
            throw new IllegalStateException("잔액이 부족합니다.");
        }
        this.balance -= amount;
        this.updatedAt = now;
        return balance;
    }

    /**
     * 필요한 코인 대비 부족한 코인 (충분하면 0)
     */
    public int shortfallFor(int amount) {
        return Math.max(0, amount - balance);
    }

    /**
     * 하마씨 화면을 봤다고 기록
     *
     * @param latestLedgerId 지금까지의 마지막 코인 내역 ID (내역이 없으면 null)
     */
    /**
     * 이 내역 ID 까지 봤다고 기록한다. 앞으로만 움직인다 (늦게 도착한 요청이 이미 본 표시를 되돌리지 않게).
     */
    public void markSeen(Long ledgerId) {
        if (ledgerId != null && (this.lastSeenLedgerId == null || ledgerId > this.lastSeenLedgerId)) {
            this.lastSeenLedgerId = ledgerId;
        }
    }
}

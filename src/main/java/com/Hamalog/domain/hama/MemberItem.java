package com.Hamalog.domain.hama;

import jakarta.persistence.*;
import java.time.LocalDateTime;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 회원 보유 아이템
 *
 * 기본 아이템은 모든 회원이 보유한 것으로 보므로 행을 만들지 않는다. 구매한 아이템만 남는다.
 */
@Entity
@Table(name = "member_item",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_member_item_member_item",
                columnNames = {"member_id", "avatar_item_id"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class MemberItem {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "member_item_id")
    private Long memberItemId;

    @Column(name = "member_id", nullable = false)
    private Long memberId;

    @Column(name = "avatar_item_id", nullable = false)
    private Long avatarItemId;

    /** 구매 ID (구매가 아닌 지급이면 null) */
    @Column(name = "purchase_id")
    private Long purchaseId;

    @Column(name = "acquired_at", nullable = false)
    private LocalDateTime acquiredAt;

    public MemberItem(Long memberId, Long avatarItemId, Long purchaseId, LocalDateTime now) {
        this.memberId = memberId;
        this.avatarItemId = avatarItemId;
        this.purchaseId = purchaseId;
        this.acquiredAt = now;
    }
}

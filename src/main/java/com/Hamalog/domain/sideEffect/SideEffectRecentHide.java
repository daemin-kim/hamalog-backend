package com.Hamalog.domain.sideEffect;

import com.Hamalog.domain.member.Member;
import jakarta.persistence.*;
import java.time.LocalDateTime;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * "최근 증상" 목록에서 숨긴 증상 (회원별)
 *
 * 숨긴 시각({@code hiddenAt}) 이전 사용 이력만 최근 목록에서 빠지고, 기록 자체는 그대로 남습니다.
 * 숨긴 뒤 같은 증상을 다시 기록하면 다시 최근 목록에 나타납니다.
 */
@Entity
@Table(name = "side_effect_recent_hide",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_side_effect_recent_hide_member_side_effect",
                columnNames = {"member_id", "side_effect_id"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class SideEffectRecentHide {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "side_effect_recent_hide_id")
    private Long sideEffectRecentHideId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "member_id", nullable = false)
    private Member member;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "side_effect_id", nullable = false)
    private SideEffect sideEffect;

    @Column(name = "hidden_at", nullable = false)
    private LocalDateTime hiddenAt;

    public SideEffectRecentHide(Member member, SideEffect sideEffect, LocalDateTime hiddenAt) {
        this.member = member;
        this.sideEffect = sideEffect;
        this.hiddenAt = hiddenAt;
    }

    /**
     * 다시 숨김 처리 (숨긴 시각 갱신)
     */
    public void hideAgain(LocalDateTime hiddenAt) {
        this.hiddenAt = hiddenAt;
    }

    /**
     * 마지막 사용 시각이 숨긴 이후인지 (= 다시 최근 목록에 보여야 하는지)
     */
    public boolean isUsedAfterHidden(LocalDateTime lastUsedAt) {
        return lastUsedAt != null && lastUsedAt.isAfter(this.hiddenAt);
    }
}

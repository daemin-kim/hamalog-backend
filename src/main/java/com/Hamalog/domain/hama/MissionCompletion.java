package com.Hamalog.domain.hama;

import jakarta.persistence.*;
import java.time.LocalDateTime;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 미션 달성 기록
 *
 * UNIQUE(member_id, mission_code, period_key) 가 "하루 1회 지급"의 근거다.
 * 기록을 지워도 이 행은 남는다 → 코인 회수 없음, 같은 날 다시 채워도 재지급 없음 (D25).
 * coins 는 실제 지급액이다 (하루 상한에 걸리면 정의 보상보다 작거나 0).
 */
@Entity
@Table(name = "mission_completion",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_mission_completion_member_mission_period",
                columnNames = {"member_id", "mission_code", "period_key"}),
        indexes = @Index(name = "idx_mission_completion_member_period", columnList = "member_id, period_key"))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class MissionCompletion {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "mission_completion_id")
    private Long missionCompletionId;

    @Column(name = "member_id", nullable = false)
    private Long memberId;

    @Enumerated(EnumType.STRING)
    @Column(name = "mission_code", length = 40, nullable = false)
    private MissionCode missionCode;

    /** 기간 키 = 논리적 날짜 (04:00 기준, 예: 2026-11-29) */
    @Column(name = "period_key", length = 20, nullable = false)
    private String periodKey;

    @Column(name = "coins", nullable = false)
    private int coins;

    /** 적립 내역 ID (상한에 걸려 0코인이면 null) */
    @Column(name = "ledger_id")
    private Long ledgerId;

    @Column(name = "completed_at", nullable = false)
    private LocalDateTime completedAt;

    public MissionCompletion(Long memberId, MissionCode missionCode, String periodKey, int coins, LocalDateTime now) {
        this.memberId = memberId;
        this.missionCode = missionCode;
        this.periodKey = periodKey;
        this.coins = coins;
        this.completedAt = now;
    }

    public void linkLedger(Long ledgerId) {
        this.ledgerId = ledgerId;
    }
}

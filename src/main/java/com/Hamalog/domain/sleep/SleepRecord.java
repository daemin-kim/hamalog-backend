package com.Hamalog.domain.sleep;

import com.Hamalog.common.time.AppClock;
import com.Hamalog.domain.member.Member;
import jakarta.persistence.*;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 수면 기록
 *
 * - 기록 날짜({@code recordDate}) = 기상 시각이 속한 날 (UX 결정 D14). 회원·날짜당 1건.
 * - 수면 시간은 취침~기상 차이(분)로 저장하고, 평가는 수면 시간에서 계산합니다.
 * - 시각은 분 단위로 잘라 저장합니다 (앱 시간 피커가 5분 단위).
 */
@Entity
@Table(name = "sleep_record",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_sleep_record_member_date",
                columnNames = {"member_id", "record_date"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class SleepRecord {

    /** 최대 수면 시간 (분) */
    public static final int MAX_DURATION_MINUTES = 24 * 60;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "sleep_record_id")
    private Long sleepRecordId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "member_id", nullable = false)
    private Member member;

    @Column(name = "record_date", nullable = false)
    private LocalDate recordDate;

    @Column(name = "sleep_at", nullable = false)
    private LocalDateTime sleepAt;

    @Column(name = "wake_at", nullable = false)
    private LocalDateTime wakeAt;

    @Column(name = "duration_minutes", nullable = false)
    private int durationMinutes;

    /** 개운했나요? true 👍 / false 👎 / null 선택 안 함 */
    @Column(name = "refreshed")
    private Boolean refreshed;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @Version
    private Long version;

    public SleepRecord(Member member, LocalDateTime sleepAt, LocalDateTime wakeAt, Boolean refreshed) {
        this.member = member;
        applyPeriod(sleepAt, wakeAt);
        this.refreshed = refreshed;
    }

    @PrePersist
    protected void onCreate() {
        this.createdAt = AppClock.now();
    }

    @PreUpdate
    protected void onUpdate() {
        this.updatedAt = AppClock.now();
    }

    // ========== 상태 변경 ==========

    /**
     * 취침·기상 시각과 개운함 수정 (전체 교체)
     */
    public void update(LocalDateTime sleepAt, LocalDateTime wakeAt, Boolean refreshed) {
        applyPeriod(sleepAt, wakeAt);
        this.refreshed = refreshed;
    }

    private void applyPeriod(LocalDateTime sleepAt, LocalDateTime wakeAt) {
        if (!isValidPeriod(sleepAt, wakeAt)) {
            throw new IllegalArgumentException("기상 시각은 취침 시각보다 늦고 수면 시간은 24시간 이하여야 합니다");
        }
        this.sleepAt = truncate(sleepAt);
        this.wakeAt = truncate(wakeAt);
        this.recordDate = recordDateOf(wakeAt);
        this.durationMinutes = (int) Duration.between(this.sleepAt, this.wakeAt).toMinutes();
    }

    // ========== 도메인 로직 ==========

    /**
     * 수면 평가 (부족 / 최적 / 과다)
     */
    public SleepEvaluation getEvaluation() {
        return SleepEvaluation.from(this.durationMinutes);
    }

    /**
     * 회원 소유 여부
     */
    public boolean isOwnedBy(Long memberId) {
        return memberId != null && memberId.equals(this.member.getMemberId());
    }

    /**
     * 취침·기상 시각이 유효한지 (분 단위로 1분 이상, 24시간 이하)
     */
    public static boolean isValidPeriod(LocalDateTime sleepAt, LocalDateTime wakeAt) {
        if (sleepAt == null || wakeAt == null) {
            return false;
        }
        long minutes = Duration.between(truncate(sleepAt), truncate(wakeAt)).toMinutes();
        return minutes >= 1 && minutes <= MAX_DURATION_MINUTES;
    }

    /**
     * 기록 날짜 = 기상 시각의 논리적 날짜 (D39: 앱의 하루는 04:00 ~ 다음날 03:59, 04:00 전에 일어나면 전날)
     */
    public static LocalDate recordDateOf(LocalDateTime wakeAt) {
        return com.Hamalog.domain.medication.DosePolicy.logicalDateOf(wakeAt);
    }

    private static LocalDateTime truncate(LocalDateTime dateTime) {
        return dateTime.truncatedTo(ChronoUnit.MINUTES);
    }
}

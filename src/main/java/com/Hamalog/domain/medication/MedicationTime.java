package com.Hamalog.domain.medication;

import jakarta.persistence.*;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class MedicationTime {

    /** 처음부터 없던 시각의 삭제 시각 ({@link #erase()}) - 시작일 허용 범위(오늘 ±1년)보다 훨씬 이르다 */
    public static final LocalDateTime ERASED_AT = LocalDateTime.of(2000, 1, 1, 4, 0);
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "medication_time_id")
    private Long medicationTimeId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "medication_schedule_id", nullable = false)
    private MedicationSchedule medicationSchedule;

    @Column(name = "take_time", nullable = false)
    private LocalTime takeTime;

    /**
     * 삭제 시각 (soft delete) = 이 시각 이후로 예정된 회차가 사라지는 시점.
     * 삭제·수정한 날 회차에 기록이 있으면 다음 논리일 04:00, 없으면 그날 04:00 (MedicationTimeService.retire) 이라
     * 실제 삭제한 순간보다 늦을 수 있다. 그 전 회차와 복약 기록·통계는 그대로 보존한다.
     */
    @Column(name = "deleted_at")
    private LocalDateTime deletedAt;

    /**
     * 삭제·수정으로 끝낼 때({@link #retire}) 그날 회차에 기록이 있었는지 (V39). 그날 안의 [되돌리기]는 이 시각만 받는다
     * (UX D50, {@link MedicationSchedule#acceptsRecord}). 처음부터 없던 시각({@link #erase()})·다시 복용 때 끝낸 시각은 false.
     */
    @Column(name = "ended_with_record", nullable = false)
    private boolean endedWithRecord;

    @Version
    private Long version;

    /**
     * 이 복용 시각이 적용되기 시작하는 논리적 날짜. null 이면 스케줄 시작일부터 적용 - 스케줄을 만든 날 추가한 시각(V36 전에는
     * 그때의 시작일을 넣어 시작일을 앞당기면 앞당긴 날짜에 회차가 없었다)과 예전 데이터.
     * 복용 중에 시각을 새로 추가해도 지난 날짜가 '놓친 회차'로 생기지 않게 한다.
     */
    @Column(name = "effective_from")
    private LocalDate effectiveFrom;

    /**
     * 이 복용 시각이 생긴 시각 (D44 등록 전 회차 판정). V25 전에 만든 시각은 null - 그때는 스케줄 등록 시각과
     * 적용일(effectiveFrom)만으로 판정한다.
     */
    @Column(name = "created_at")
    private LocalDateTime createdAt;

    public MedicationTime(MedicationSchedule medicationSchedule, LocalTime takeTime) {
        this.medicationSchedule = medicationSchedule;
        this.takeTime = takeTime;
    }

    public MedicationTime(MedicationSchedule medicationSchedule, LocalTime takeTime, LocalDate effectiveFrom) {
        this(medicationSchedule, takeTime);
        this.effectiveFrom = effectiveFrom;
    }

    public MedicationTime(MedicationSchedule medicationSchedule, LocalTime takeTime, LocalDate effectiveFrom,
                          LocalDateTime createdAt) {
        this(medicationSchedule, takeTime, effectiveFrom);
        this.createdAt = createdAt;
    }

    /** 논리적 날짜에 이 복용 시각이 적용되는지 */
    public boolean isEffectiveOn(LocalDate logicalDate) {
        return this.effectiveFrom == null || !logicalDate.isBefore(this.effectiveFrom);
    }

    /**
     * 복용 시간 삭제 (soft delete). 이미 삭제된 경우 처음 삭제 시각을 유지한다.
     */
    public void delete(LocalDateTime deletedAt) {
        if (this.deletedAt == null) {
            this.deletedAt = deletedAt;
        }
    }

    /**
     * 삭제·수정으로 끝낸다 (MedicationTimeService.retire). 끝낸 날 회차에 기록이 있었는지도 남긴다 - 그 기록을 취소한 뒤
     * 그날 안의 [되돌리기]는 기록이 있던 시각만 받는다 (UX D50). 이미 끝났으면 처음 값을 그대로 둔다.
     *
     * @param recordedThatDay 끝낸 날(04:00 기준 논리적 날짜) 회차에 기록이 있었는지
     */
    public void retire(LocalDateTime deletedAt, boolean recordedThatDay) {
        if (this.deletedAt == null) {
            this.deletedAt = deletedAt;
            this.endedWithRecord = recordedThatDay;
        }
    }

    /**
     * 끝나는 시각을 앞당긴다 (아직 끝나지 않았으면 그 시각에 끝낸다, 이미 더 일찍 끝났으면 그대로).
     * 다시 복용할 때 쉰 기간의 회차를 없애는 데 쓴다 ({@link MedicationSchedule#resume}).
     */
    public void endNoLaterThan(LocalDateTime endAt) {
        if (this.deletedAt == null || endAt.isBefore(this.deletedAt)) {
            this.deletedAt = endAt;
        }
    }

    public boolean isDeleted() {
        return this.deletedAt != null;
    }

    /**
     * 처음부터 없던 시각으로 지운다 (UX D49: 등록한 날 기록 없는 시각을 지우거나 바꿈) - 삭제 시각을 어떤 시작일보다도 이른
     * {@link #ERASED_AT} 으로 둬서 나중에 시작일을 앞당겨도 회차가 생기지 않는다 (리뷰: 시작일·오늘 04:00 이면 앞당긴 날에 되살아났다)
     */
    public void erase() {
        if (this.deletedAt == null) {
            this.deletedAt = ERASED_AT;
        }
    }

    /** {@link #erase()} 로 지운, 회차가 하나도 없던 시각인지 */
    public boolean isErased() {
        return ERASED_AT.equals(this.deletedAt);
    }

    /**
     * 주어진 일시에 이미 삭제된 상태인지 확인
     * 예정 일시가 삭제 시각 이후인 회차는 존재하지 않는 회차로 본다.
     */
    public boolean isDeletedAt(LocalDateTime dateTime) {
        return this.deletedAt != null && !dateTime.isBefore(this.deletedAt);
    }
}

package com.Hamalog.domain.medication;

import jakarta.persistence.*;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(
        name = "medication_record",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_medication_record_time_date",
                columnNames = {"medication_time_id", "scheduled_date"}
        ),
        // 스케줄별 회차 기록 (회차 진행·내보내기, V24)
        indexes = @Index(name = "idx_medication_record_schedule_date", columnList = "medication_schedule_id, scheduled_date")
)
@Getter
@NoArgsConstructor
public class MedicationRecord {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "medication_record_id")
    private Long medicationRecordId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "medication_schedule_id", nullable = false)
    private MedicationSchedule medicationSchedule;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "medication_time_id", nullable = false)
    private MedicationTime medicationTime;

    /**
     * 복용 회차의 논리적 날짜 (하루 = 04:00 ~ 다음날 04:00)
     * 복용 시각 + 이 날짜가 하나의 회차이며, 회차당 기록은 1건이다.
     * V6 이전 기록 중 날짜를 알 수 없는 것은 NULL 로 남아 있어 DB 에서는 NULL 을 허용한다.
     */
    @Column(name = "scheduled_date")
    private LocalDate scheduledDate;

    @Column(name = "is_take_medication", nullable = false)
    private Boolean isTakeMedication;

    /**
     * 실제 복용 시각. 컬럼이 초 단위(DATETIME, V1)라 초 아래는 버리고 넣는다 - MySQL 은 TIME_TRUNCATE_FRACTIONAL 로 버려 저장하므로,
     * 그대로 두면 저장 직후 응답(09:10:00.789)과 다시 읽은 값(09:10:00)이 달랐다.
     */
    @Column(name = "real_take_time")
    private LocalDateTime realTakeTime;

    @Version
    @Column(name = "version")
    private Long version;

    // 지연 복용 판단 기준 (분)
    private static final int DELAYED_THRESHOLD_MINUTES = 30;

    public MedicationRecord(
            MedicationSchedule medicationSchedule,
            MedicationTime medicationTime,
            LocalDate scheduledDate,
            Boolean isTakeMedication,
            LocalDateTime realTakeTime
    ) {
        this.medicationSchedule = medicationSchedule;
        this.medicationTime = medicationTime;
        this.scheduledDate = scheduledDate;
        this.isTakeMedication = isTakeMedication;
        this.realTakeTime = toSeconds(realTakeTime);
    }

    // ========== 도메인 로직 (비즈니스 규칙) ==========

    /**
     * 복용 완료 여부 확인
     * @return 복용했으면 true
     */
    public boolean isTaken() {
        return Boolean.TRUE.equals(this.isTakeMedication);
    }

    /**
     * 복용 미완료 여부 확인
     * @return 복용하지 않았으면 true
     */
    public boolean isSkipped() {
        return Boolean.FALSE.equals(this.isTakeMedication);
    }

    /**
     * 지연 복용 여부 확인
     * 예정 시간보다 30분 이상 늦게 복용한 경우 지연으로 판단
     * @return 지연 복용이면 true
     */
    public boolean isDelayed() {
        if (!isTaken() || this.realTakeTime == null || this.medicationTime == null) {
            return false;
        }

        LocalTime scheduledTime = this.medicationTime.getTakeTime();
        LocalTime actualTime = this.realTakeTime.toLocalTime();

        long delayMinutes = Duration.between(scheduledTime, actualTime).toMinutes();
        return delayMinutes > DELAYED_THRESHOLD_MINUTES;
    }

    /**
     * 조기 복용 여부 확인
     * 예정 시간보다 30분 이상 일찍 복용한 경우
     * @return 조기 복용이면 true
     */
    public boolean isEarly() {
        if (!isTaken() || this.realTakeTime == null || this.medicationTime == null) {
            return false;
        }

        LocalTime scheduledTime = this.medicationTime.getTakeTime();
        LocalTime actualTime = this.realTakeTime.toLocalTime();

        long earlyMinutes = Duration.between(actualTime, scheduledTime).toMinutes();
        return earlyMinutes > DELAYED_THRESHOLD_MINUTES;
    }

    /**
     * 정시 복용 여부 확인
     * 예정 시간 전후 30분 이내에 복용한 경우
     * @return 정시 복용이면 true
     */
    public boolean isOnTime() {
        return isTaken() && !isDelayed() && !isEarly();
    }

    /**
     * 복용 시간 차이 계산 (분 단위)
     * 양수: 지연, 음수: 조기
     * @return 예정 시간과 실제 복용 시간의 차이 (분)
     */
    public long getTimeDifferenceMinutes() {
        if (this.realTakeTime == null || this.medicationTime == null) {
            return 0;
        }

        LocalTime scheduledTime = this.medicationTime.getTakeTime();
        LocalTime actualTime = this.realTakeTime.toLocalTime();

        return Duration.between(scheduledTime, actualTime).toMinutes();
    }

    /**
     * 실제 복용 시간이 기록되었는지 확인
     * @return 실제 복용 시간이 있으면 true
     */
    public boolean hasRealTakeTime() {
        return this.realTakeTime != null;
    }

    // ========== 상태 변경 메서드 ==========

    public void update(
            Boolean isTakeMedication,
            LocalDateTime realTakeTime
    ) {
        this.isTakeMedication = isTakeMedication;
        this.realTakeTime = toSeconds(realTakeTime);
    }

    /**
     * 복용 완료로 상태 변경
     * @param takeTime 실제 복용 시간
     */
    public void markAsTaken(LocalDateTime takeTime) {
        this.isTakeMedication = true;
        this.realTakeTime = toSeconds(takeTime);
    }

    private static LocalDateTime toSeconds(LocalDateTime dateTime) {
        return dateTime == null ? null : dateTime.truncatedTo(ChronoUnit.SECONDS);
    }

    /**
     * 복용 미완료로 상태 변경
     */
    public void markAsSkipped() {
        this.isTakeMedication = false;
        this.realTakeTime = null;
    }
}

package com.Hamalog.domain.medication;

import jakarta.persistence.*;
import java.time.LocalDateTime;
import java.time.LocalTime;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class MedicationTime {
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
     * 삭제 시각 (soft delete)
     * 삭제 이후 예정 회차는 만들지 않고, 삭제 전 회차와 그 복약 기록·통계는 그대로 보존한다.
     */
    @Column(name = "deleted_at")
    private LocalDateTime deletedAt;

    @Version
    private Long version;

    public MedicationTime(MedicationSchedule medicationSchedule, LocalTime takeTime) {
        this.medicationSchedule = medicationSchedule;
        this.takeTime = takeTime;
    }

    public void updateTime(LocalTime takeTime) {
        this.takeTime = takeTime;
    }

    /**
     * 복용 시간 삭제 (soft delete). 이미 삭제된 경우 처음 삭제 시각을 유지한다.
     */
    public void delete(LocalDateTime deletedAt) {
        if (this.deletedAt == null) {
            this.deletedAt = deletedAt;
        }
    }

    public boolean isDeleted() {
        return this.deletedAt != null;
    }

    /**
     * 주어진 일시에 이미 삭제된 상태인지 확인
     * 예정 일시가 삭제 시각 이후인 회차는 존재하지 않는 회차로 본다.
     */
    public boolean isDeletedAt(LocalDateTime dateTime) {
        return this.deletedAt != null && !dateTime.isBefore(this.deletedAt);
    }
}

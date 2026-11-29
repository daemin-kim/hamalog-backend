package com.Hamalog.domain.medication;

import com.Hamalog.domain.idClass.MedicationScheduleMedicationScheduleGroupId;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 스케줄 ↔ 그룹 연결. 한 스케줄은 그룹 0~1개 (hamalog-app ux/screens/account-extras.md §3-1, gaps G-I6) —
 * medication_schedule_id 유니크로 DB 에서도 막는다.
 */
@Entity
@Table(name = "medication_schedule_medication_schedule_group",
        uniqueConstraints = @UniqueConstraint(name = "uk_schedule_group_link_schedule",
                columnNames = "medication_schedule_id"))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@IdClass(MedicationScheduleMedicationScheduleGroupId.class)
@EqualsAndHashCode(of = {"medicationScheduleId", "medicationScheduleGroupId"})
public class MedicationScheduleMedicationScheduleGroup {
    @Id
    @Column(name = "medication_schedule_id")
    private Long medicationScheduleId;

    @Id
    @Column(name = "medication_schedule_group_id")
    private Long medicationScheduleGroupId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "medication_schedule_id", insertable = false, updatable = false)
    private MedicationSchedule medicationSchedule;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "medication_schedule_group_id", insertable = false, updatable = false)
    private MedicationScheduleGroup medicationScheduleGroup;

    /**
     * 스케줄-그룹 연결 생성자
     * 애그리게이트 루트(MedicationScheduleGroup)를 통해서만 호출되어야 함
     */
    public MedicationScheduleMedicationScheduleGroup(
            Long medicationScheduleId,
            Long medicationScheduleGroupId,
            MedicationSchedule medicationSchedule,
            MedicationScheduleGroup medicationScheduleGroup
    ) {
        this.medicationScheduleId = medicationScheduleId;
        this.medicationScheduleGroupId = medicationScheduleGroupId;
        this.medicationSchedule = medicationSchedule;
        this.medicationScheduleGroup = medicationScheduleGroup;
    }
}

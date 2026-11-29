package com.Hamalog.domain.medication;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Comparator;

/**
 * 복용 회차 (스케줄 × 복용 시각 × 논리적 날짜)
 *
 * 저장하지 않는 계산값이다. 기록(record)이 없으면 상태는 예정 시각과 현재 시각으로 정해진다.
 *
 * @param schedule  복약 스케줄
 * @param time      복용 시각
 * @param date      논리적 날짜 (04:00 기준)
 * @param plannedAt 예정 일시 (04:00 이전 복용 시각은 다음 날짜)
 * @param slot      홈 화면 시간대
 * @param record    해당 회차의 복약 기록 (없으면 null)
 * @param status    회차 상태
 */
public record MedicationDose(
        MedicationSchedule schedule,
        MedicationTime time,
        LocalDate date,
        LocalDateTime plannedAt,
        DoseSlot slot,
        MedicationRecord record,
        DoseStatus status
) {

    /**
     * 화면 정렬 순서: 예정 일시 → 약 이름 → 스케줄 ID → 복용 시각 ID
     */
    public static final Comparator<MedicationDose> DISPLAY_ORDER = Comparator
            .comparing(MedicationDose::plannedAt)
            .thenComparing(dose -> dose.schedule().getName(), Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(dose -> dose.schedule().getMedicationScheduleId(),
                    Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(dose -> dose.time().getMedicationTimeId(), Comparator.nullsLast(Comparator.naturalOrder()));

    /**
     * 기록하지 않은 등록 전 회차 (D44 - 미션·이행률 판정에서 빠짐)
     */
    public boolean isBeforeRegistration() {
        return status == DoseStatus.BEFORE_REGISTRATION;
    }

    public static MedicationDose of(
            MedicationSchedule schedule,
            MedicationTime time,
            LocalDate date,
            MedicationRecord record,
            DosePolicy policy,
            LocalDateTime now
    ) {
        LocalDateTime plannedAt = DosePolicy.plannedAt(date, time.getTakeTime());
        return new MedicationDose(
                schedule,
                time,
                date,
                plannedAt,
                DoseSlot.of(time.getTakeTime()),
                record,
                policy.resolveStatus(plannedAt, record, now, schedule.registeredAt(time))
        );
    }
}

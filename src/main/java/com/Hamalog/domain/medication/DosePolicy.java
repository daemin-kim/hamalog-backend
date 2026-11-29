package com.Hamalog.domain.medication;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

/**
 * 복용 회차 시간 규칙 (순수 도메인 로직)
 *
 * 복용 회차(dose) = (복용 시각, 논리적 날짜) 이다.
 * 논리적 날짜 D 의 범위는 [D 04:00, D+1 04:00) 이므로, 04:00 이전 복용 시각은 전날 저녁 회차로 본다.
 * 예) 01:00 복용 시각의 D 회차 예정 일시는 D+1 01:00 이다.
 *
 * 상태 판정 기준은 예정 시각 + 복용 인정 시간(기본 2시간)이며, 경계값(정확히 +2시간)은 시간 안으로 본다.
 */
public final class DosePolicy {

    /** 논리적 하루가 시작되는 시각 */
    public static final LocalTime DAY_START = LocalTime.of(4, 0);

    /** 기본 복용 인정 시간 */
    public static final Duration DEFAULT_GRACE_PERIOD = Duration.ofHours(2);

    private final Duration gracePeriod;

    public DosePolicy(Duration gracePeriod) {
        if (gracePeriod == null || gracePeriod.isNegative()) {
            throw new IllegalArgumentException("복용 인정 시간은 0 이상이어야 합니다.");
        }
        this.gracePeriod = gracePeriod;
    }

    public static DosePolicy defaultPolicy() {
        return new DosePolicy(DEFAULT_GRACE_PERIOD);
    }

    public Duration getGracePeriod() {
        return gracePeriod;
    }

    /**
     * 일시가 속한 논리적 날짜 (04:00 이전이면 전날)
     */
    public static LocalDate logicalDateOf(LocalDateTime dateTime) {
        if (dateTime.toLocalTime().isBefore(DAY_START)) {
            return dateTime.toLocalDate().minusDays(1);
        }
        return dateTime.toLocalDate();
    }

    /**
     * 논리적 날짜의 복용 시각을 실제 예정 일시로 변환 (04:00 이전 시각은 다음 날짜로 넘어감)
     */
    public static LocalDateTime plannedAt(LocalDate logicalDate, LocalTime takeTime) {
        LocalDate calendarDate = takeTime.isBefore(DAY_START) ? logicalDate.plusDays(1) : logicalDate;
        return LocalDateTime.of(calendarDate, takeTime);
    }

    /**
     * 복용 회차 상태 판정
     *
     * @param plannedAt 예정 일시
     * @param record    해당 회차의 복약 기록 (없으면 null)
     * @param now       현재 일시
     */
    public DoseStatus resolveStatus(LocalDateTime plannedAt, MedicationRecord record, LocalDateTime now) {
        return resolveStatus(plannedAt, record, now, null);
    }

    /**
     * 복용 회차 상태 판정 (D44: 등록 전에 예정된 회차는 기록이 없으면 BEFORE_REGISTRATION)
     *
     * @param registeredAt 그 복용 시각이 생긴(스케줄을 등록한) 시각 - 모르면 null
     */
    public DoseStatus resolveStatus(
            LocalDateTime plannedAt, MedicationRecord record, LocalDateTime now, LocalDateTime registeredAt) {
        LocalDateTime deadline = plannedAt.plus(gracePeriod);

        if (record == null && registeredAt != null && plannedAt.isBefore(registeredAt)) {
            return DoseStatus.BEFORE_REGISTRATION;
        }

        if (record != null) {
            if (!record.isTaken()) {
                return DoseStatus.SKIPPED;
            }
            LocalDateTime takenAt = record.getRealTakeTime();
            // 복용 시각이 없는 과거 기록은 늦게 먹었는지 알 수 없으므로 TAKEN 으로 본다
            return takenAt != null && takenAt.isAfter(deadline) ? DoseStatus.TAKEN_LATE : DoseStatus.TAKEN;
        }

        if (now.isBefore(plannedAt)) {
            return DoseStatus.UPCOMING;
        }
        return now.isAfter(deadline) ? DoseStatus.MISSED : DoseStatus.DUE;
    }
}

package com.Hamalog.dto.medication.request;

import com.Hamalog.domain.medication.AlarmType;
import com.Hamalog.validation.MaxGraphemes;
import jakarta.validation.constraints.*;
import java.time.LocalDate;

public record MedicationScheduleCreateRequest(
        @NotNull(message = "{medicationSchedule.memberId.notNull}") Long memberId,
        @NotBlank(message = "{medicationSchedule.name.notBlank}") @MaxGraphemes(value = 20, message = "{medicationSchedule.name.size}") String name,
        @MaxGraphemes(value = 20, message = "{medicationSchedule.hospitalName.size}") String hospitalName,
        LocalDate prescriptionDate,
        @MaxGraphemes(value = 200, message = "{medicationSchedule.memo.size}") String memo,
        @NotNull(message = "{medicationSchedule.startOfAd.notNull}") LocalDate startOfAd,
        @NotNull(message = "{medicationSchedule.prescriptionDays.notNull}") @Min(value = 1, message = "{medicationSchedule.prescriptionDays.min}") Integer prescriptionDays,
        @NotNull(message = "{medicationSchedule.perDay.notNull}") @Min(value = 1, message = "{medicationSchedule.perDay.min}") Integer perDay,
        @NotNull(message = "{medicationSchedule.alarmType.notNull}") AlarmType alarmType,
        /** (선택) '기존 약에서 가져오기' — 내 다른 스케줄의 사진을 복사해 붙인다. image 파트를 함께 보내면 image 가 우선 */
        Long copyImageFromScheduleId
) {
    public MedicationScheduleCreateRequest(Long memberId, String name, String hospitalName, LocalDate prescriptionDate,
                                           String memo, LocalDate startOfAd, Integer prescriptionDays, Integer perDay,
                                           AlarmType alarmType) {
        this(memberId, name, hospitalName, prescriptionDate, memo, startOfAd, prescriptionDays, perDay, alarmType, null);
    }
}

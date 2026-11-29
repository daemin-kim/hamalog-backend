package com.Hamalog.dto.medication.request;

import com.Hamalog.domain.medication.AlarmType;
import com.Hamalog.validation.MaxGraphemes;
import jakarta.validation.constraints.*;
import java.time.LocalDate;

public record MedicationScheduleUpdateRequest(
        @NotBlank @MaxGraphemes(value = 20, message = "{medicationSchedule.name.size}") String name,
        @MaxGraphemes(value = 20, message = "{medicationSchedule.hospitalName.size}") String hospitalName,
        LocalDate prescriptionDate,
        @MaxGraphemes(value = 200, message = "{medicationSchedule.memo.size}") String memo,
        /** 바꿀 때만 오늘(04:00 기준) 앞뒤 1년 안인지 본다 - 넘으면 400 INVALID_START_DATE (서비스 검증) */
        @NotNull(message = "{medicationSchedule.startOfAd.notNull}") LocalDate startOfAd,
        @NotNull(message = "{medicationSchedule.prescriptionDays.notNull}")
        @Min(value = 1, message = "{medicationSchedule.prescriptionDays.range}")
        @Max(value = 365, message = "{medicationSchedule.prescriptionDays.range}")
        Integer prescriptionDays,
        @NotNull @Min(1) Integer perDay,
        @NotNull AlarmType alarmType
) {}

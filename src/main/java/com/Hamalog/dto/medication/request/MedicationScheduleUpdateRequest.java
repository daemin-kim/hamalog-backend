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
        @NotNull LocalDate startOfAd,
        @NotNull @Min(1) Integer prescriptionDays,
        @NotNull @Min(1) Integer perDay,
        @NotNull AlarmType alarmType
) {}

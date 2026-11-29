package com.Hamalog.dto.medication.request;

import com.Hamalog.domain.medication.AlarmType;
import com.Hamalog.validation.MaxGraphemes;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;
import java.time.LocalDate;

/**
 * 복약 스케줄 등록 요청 (multipart 의 data 파트). 회원은 토큰으로 정한다.
 *
 * @param memberId (옛 앱 호환, 생략 권장) 보내면 로그인한 회원과 같아야 하고(다르면 403) 값은 쓰지 않는다
 */
public record MedicationScheduleCreateRequest(
        @Schema(description = "(옛 앱 호환, 생략 권장) 회원은 토큰으로 정한다. 보내면 로그인한 회원 ID 와 같아야 함 (다르면 403)",
                example = "1", nullable = true, deprecated = true)
        Long memberId,
        @NotBlank(message = "{medicationSchedule.name.notBlank}") @MaxGraphemes(value = 20, message = "{medicationSchedule.name.size}") String name,
        @MaxGraphemes(value = 20, message = "{medicationSchedule.hospitalName.size}") String hospitalName,
        LocalDate prescriptionDate,
        @MaxGraphemes(value = 200, message = "{medicationSchedule.memo.size}") String memo,
        /** 오늘(04:00 기준) 앞뒤 1년 안 - 넘으면 400 INVALID_START_DATE (서비스 검증) */
        @NotNull(message = "{medicationSchedule.startOfAd.notNull}") LocalDate startOfAd,
        @NotNull(message = "{medicationSchedule.prescriptionDays.notNull}")
        @Min(value = 1, message = "{medicationSchedule.prescriptionDays.range}")
        @Max(value = 365, message = "{medicationSchedule.prescriptionDays.range}")
        Integer prescriptionDays,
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

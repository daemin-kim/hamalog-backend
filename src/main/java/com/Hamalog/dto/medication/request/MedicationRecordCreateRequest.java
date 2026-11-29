package com.Hamalog.dto.medication.request;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Schema(description = "복약 기록 생성 요청")
public record MedicationRecordCreateRequest(
        @Schema(description = "복약 스케줄 ID", example = "101")
        Long medicationScheduleId,

        @Schema(description = "복약 시간 ID", example = "2")
        Long medicationTimeId,

        @Schema(description = "복용 여부", example = "true")
        Boolean isTakeMedication,

        @Schema(description = "실제 복용 시간", example = "2025-08-11T20:00:15")
        LocalDateTime realTakeTime,

        @Schema(description = "복용 회차 날짜 (선택, 04:00 기준 논리적 날짜). "
                + "생략 시 실제 복용 시간의 논리적 날짜, 그것도 없으면 오늘. 미래 날짜는 400, "
                + "같은 복약 시간·날짜에 기록이 이미 있으면 409",
                example = "2025-08-11")
        LocalDate scheduledDate
) {}

package com.Hamalog.dto.sleep.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDateTime;

/**
 * 수면 기록 생성 요청
 *
 * 기록 날짜는 기상 시각의 날짜로 서버가 정합니다 (같은 날짜에 이미 있으면 409).
 */
@Schema(description = "수면 기록 생성 요청")
public record SleepRecordCreateRequest(
        @NotNull(message = "{sleepRecord.sleepAt.notNull}")
        @Schema(description = "취침 시각 (분 단위, 초는 버림)", example = "2026-11-28T23:40",
                requiredMode = Schema.RequiredMode.REQUIRED)
        LocalDateTime sleepAt,

        @NotNull(message = "{sleepRecord.wakeAt.notNull}")
        @Schema(description = "기상 시각. 취침보다 늦고 24시간 이내. 이 날짜가 기록 날짜", example = "2026-11-29T07:30",
                requiredMode = Schema.RequiredMode.REQUIRED)
        LocalDateTime wakeAt,

        @Schema(description = "개운했나요? true 👍 / false 👎 / null 선택 안 함", example = "true", nullable = true)
        Boolean refreshed
) {}

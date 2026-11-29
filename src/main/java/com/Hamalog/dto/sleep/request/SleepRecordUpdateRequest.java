package com.Hamalog.dto.sleep.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDateTime;

/**
 * 수면 기록 수정 요청 (전체 교체)
 *
 * 기상 날짜가 바뀌면 기록 날짜도 바뀝니다. 바뀐 날짜에 다른 기록이 있으면 409.
 */
@Schema(description = "수면 기록 수정 요청 (전체 교체 - refreshed 를 생략하면 null 로 지워짐)")
public record SleepRecordUpdateRequest(
        @NotNull(message = "{sleepRecord.sleepAt.notNull}")
        @Schema(description = "취침 시각", example = "2026-11-28T23:40", requiredMode = Schema.RequiredMode.REQUIRED)
        LocalDateTime sleepAt,

        @NotNull(message = "{sleepRecord.wakeAt.notNull}")
        @Schema(description = "기상 시각", example = "2026-11-29T07:30", requiredMode = Schema.RequiredMode.REQUIRED)
        LocalDateTime wakeAt,

        @Schema(description = "개운했나요? true 👍 / false 👎 / null 선택 안 함", example = "false", nullable = true)
        Boolean refreshed
) {}

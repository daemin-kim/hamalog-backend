package com.Hamalog.dto.home.response;

import com.Hamalog.domain.diary.DiaryPreview;
import com.Hamalog.domain.diary.DiaryType;
import com.Hamalog.domain.diary.MoodDiary;
import com.Hamalog.domain.diary.MoodType;
import com.Hamalog.dto.sideEffect.response.SideEffectRecordResponse.SideEffectDetailResponse;
import com.Hamalog.dto.sleep.response.SleepRecordResponse;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Schema(description = "하루 로그 응답 (그날의 증상·수면·마음 일기 기록 모음)")
public record DailyLogResponse(
        @Schema(description = "조회 날짜 (04:00 ~ 다음날 04:00 기준 논리적 날짜)", example = "2026-11-29")
        LocalDate date,

        @ArraySchema(arraySchema = @Schema(description = "그날 증상 기록 (기록 시각 오름차순). 없으면 빈 배열"))
        List<SymptomLog> symptoms,

        @Schema(description = "그날(기상 날짜) 수면 기록. 없으면 null", nullable = true)
        SleepRecordResponse sleep,

        @Schema(description = "그날 마음 일기. 없으면 null", nullable = true)
        DiaryLog diary
) {
    @Schema(description = "증상 기록 1건")
    public record SymptomLog(
            @Schema(description = "증상 기록 ID", example = "31")
            Long recordId,

            @Schema(description = "기록 시각", example = "2026-11-29T09:12:00")
            LocalDateTime createdAt,

            @ArraySchema(arraySchema = @Schema(description = "기록한 증상 (심각도 높은 순 → 증상 ID 순)"))
            List<SideEffectDetailResponse> items
    ) {
    }

    @Schema(description = "마음 일기 요약")
    public record DiaryLog(
            @Schema(description = "마음 일기 ID", example = "7")
            Long moodDiaryId,

            @Schema(description = "기분", example = "PEACEFUL")
            MoodType moodType,

            @Schema(description = "일기 형식 (MOOD_ONLY = 기분만 기록)", example = "FREE_FORM")
            DiaryType diaryType,

            @Schema(description = "내용 첫 줄 (최대 40자, 넘으면 … 로 자름). 기분만 기록했으면 null",
                    example = "산책하고 와서 기분이 좋아졌다", nullable = true)
            String preview
    ) {
        public static DiaryLog from(MoodDiary diary) {
            return new DiaryLog(diary.getMoodDiaryId(), diary.getMoodType(), diary.getDiaryType(),
                    DiaryPreview.of(diary));
        }
    }
}

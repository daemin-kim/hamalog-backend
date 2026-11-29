package com.Hamalog.dto.medication.response;

import com.Hamalog.domain.medication.DoseStatus;
import com.Hamalog.domain.medication.MedicationDose;
import com.Hamalog.domain.medication.MedicationRecord;
import com.Hamalog.domain.medication.MedicationSchedule;
import com.Hamalog.dto.hama.response.MissionRewardResponse;
import com.Hamalog.dto.medication.projection.ScheduleGroupProjection;
import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDateTime;
import java.util.List;

@Schema(description = "복용 회차 (스케줄 × 복용 시각 × 날짜)")
public record DoseResponse(
        @Schema(description = "복약 스케줄 ID", example = "101")
        Long scheduleId,

        @Schema(description = "복용 시각 ID", example = "2")
        Long timeId,

        @Schema(description = "약 이름", example = "혈압약")
        String name,

        @Schema(description = "메모", example = "식후 30분", nullable = true)
        String memo,

        @Schema(description = "약 사진 등록 여부", example = "true")
        boolean hasImage,

        @Schema(description = "예정 일시 (04:00 이전 복용 시각은 다음 날짜)", example = "2026-11-29T09:00:00")
        LocalDateTime plannedAt,

        @Schema(description = "회차 상태 (서버 계산)", example = "TAKEN")
        DoseStatus status,

        @Schema(description = "복약 기록 ID (기록 없으면 null)", example = "503", nullable = true)
        Long recordId,

        @Schema(description = "복용 시각 (TAKEN·TAKEN_LATE 일 때만)", example = "2026-11-29T09:10:00", nullable = true)
        LocalDateTime takenAt,

        @Schema(description = "이 스케줄의 누적 복용 횟수", example = "12")
        long takenCount,

        @Schema(description = "이 회차의 순번 (1부터, 기록과 무관 — 홈 '(doseIndex/totalCount)')", example = "13")
        int doseIndex,

        @Schema(description = "처방 전체 회차 수 (처방 일수 × 현재 복용 시각 수)", example = "28")
        int totalCount,

        @Schema(description = "약이 속한 복약 그룹 (없으면 null)", nullable = true)
        DoseGroupResponse group,

        @JsonInclude(JsonInclude.Include.NON_NULL)
        @Schema(description = "이번 기록으로 지급된 미션 보상 (PUT 기록 응답에만 포함, 없으면 빈 배열). "
                + "하루 목록의 회차에는 없음", nullable = true)
        List<MissionRewardResponse> rewards
) {
    public static DoseResponse from(MedicationDose dose, long takenCount) {
        return from(dose, takenCount, null);
    }

    /**
     * @param group 약의 복약 그룹 (없으면 null). 하루 목록은 스케줄 ID 로 한 번에 조회해 넘긴다
     */
    public static DoseResponse from(MedicationDose dose, long takenCount, ScheduleGroupProjection group) {
        MedicationSchedule schedule = dose.schedule();
        MedicationRecord record = dose.record();
        return new DoseResponse(
                schedule.getMedicationScheduleId(),
                dose.time().getMedicationTimeId(),
                schedule.getName(),
                schedule.getMemo(),
                schedule.hasImage(),
                dose.plannedAt(),
                dose.status(),
                record != null ? record.getMedicationRecordId() : null,
                record != null && dose.status().isTaken() ? record.getRealTakeTime() : null,
                takenCount,
                schedule.doseIndexOf(dose.date(), dose.time()),
                schedule.getTotalDoseCount(),
                DoseGroupResponse.from(group),
                null
        );
    }

    /**
     * 기록 응답: 지급된 미션 보상을 붙인다
     */
    public DoseResponse withRewards(List<MissionRewardResponse> rewards) {
        return new DoseResponse(scheduleId, timeId, name, memo, hasImage, plannedAt, status, recordId, takenAt,
                takenCount, doseIndex, totalCount, group, List.copyOf(rewards));
    }
}

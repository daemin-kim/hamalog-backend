package com.Hamalog.dto.medication.response;

import com.Hamalog.domain.medication.DoseStatus;
import com.Hamalog.domain.medication.MedicationDose;
import com.Hamalog.domain.medication.MedicationRecord;
import com.Hamalog.domain.medication.MedicationSchedule;
import com.Hamalog.domain.medication.ScheduleDoseProgress;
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

        @Schema(description = "사진 버전 (스케줄 응답의 imageVersion 과 같은 값, 사진을 바꿀 때마다 달라짐) - 이미지 캐시 키. 사진 없으면 null",
                example = "f18fa579-c0c7-4058-b033-17ce3ba59591.png", nullable = true)
        String imageVersion,

        @Schema(description = "예정 일시 (04:00 이전 복용 시각은 다음 날짜)", example = "2026-11-29T09:00:00")
        LocalDateTime plannedAt,

        @Schema(description = "회차 상태 (서버 계산)", example = "TAKEN")
        DoseStatus status,

        @Schema(description = "등록하기 전에 예정됐던 회차인지 (D44, 기록 여부와 무관). "
                + "true 인데 기록이 없으면 status 는 BEFORE_REGISTRATION — 기록을 지우면 이 상태로 돌아간다", example = "false")
        boolean beforeRegistration,

        @Schema(description = "복약 기록 ID (기록 없으면 null)", example = "503", nullable = true)
        Long recordId,

        @Schema(description = "복용 시각 (TAKEN·TAKEN_LATE 일 때만)", example = "2026-11-29T09:10:00", nullable = true)
        LocalDateTime takenAt,

        @Schema(description = "이 스케줄의 누적 복용 횟수 (회차가 있는 기록만, ≤ totalCount)", example = "12")
        long takenCount,

        @Schema(description = "이 회차의 순번 (1부터 — 홈 '(doseIndex/totalCount)', 기록 여부와 무관 - 등록 전 회차 포함, UX D22)",
                example = "13")
        int doseIndex,

        @Schema(description = "처방 전체 회차 수 (복약 기간의 실제 회차, 기록 여부와 무관 - 등록 전 회차 포함, UX D22)", example = "28")
        int totalCount,

        @Schema(description = "약이 속한 복약 그룹 (없으면 null)", nullable = true)
        DoseGroupResponse group,

        @JsonInclude(JsonInclude.Include.NON_NULL)
        @Schema(description = "이번 기록으로 지급된 미션 보상 (PUT 기록 응답에만 포함, 없으면 빈 배열). "
                + "하루 목록의 회차에는 없음", nullable = true)
        List<MissionRewardResponse> rewards
) {
    /**
     * @param progress 스케줄 진행 (누적 복용·전체 회차·순번). null 이면 기록 없이 계산
     * @param group    약의 복약 그룹 (없으면 null). 하루 목록은 스케줄 ID 로 한 번에 조회해 넘긴다
     */
    public static DoseResponse from(MedicationDose dose, ScheduleDoseProgress progress, ScheduleGroupProjection group) {
        MedicationSchedule schedule = dose.schedule();
        MedicationRecord record = dose.record();
        ScheduleDoseProgress counts = progress != null ? progress : ScheduleDoseProgress.of(schedule, List.of());
        return new DoseResponse(
                schedule.getMedicationScheduleId(),
                dose.time().getMedicationTimeId(),
                schedule.getName(),
                schedule.getMemo(),
                schedule.hasImage(),
                schedule.hasImage() ? schedule.getImagePath() : null,
                dose.plannedAt(),
                dose.status(),
                schedule.isBeforeRegistration(dose.time(), dose.date()),
                record != null ? record.getMedicationRecordId() : null,
                record != null && dose.status().isTaken() ? record.getRealTakeTime() : null,
                counts.takenCount(),
                counts.indexOf(dose.date(), dose.time()),
                counts.totalCount(),
                DoseGroupResponse.from(group),
                null
        );
    }

    /**
     * 기록 응답: 지급된 미션 보상을 붙인다
     */
    public DoseResponse withRewards(List<MissionRewardResponse> rewards) {
        return new DoseResponse(scheduleId, timeId, name, memo, hasImage, imageVersion, plannedAt, status, beforeRegistration, recordId,
                takenAt,
                takenCount, doseIndex, totalCount, group, List.copyOf(rewards));
    }
}

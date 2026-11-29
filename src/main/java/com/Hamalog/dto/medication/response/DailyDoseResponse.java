package com.Hamalog.dto.medication.response;

import com.Hamalog.domain.medication.DoseSlot;
import com.Hamalog.domain.medication.DoseTally;
import com.Hamalog.domain.medication.MedicationDose;
import com.Hamalog.domain.medication.ScheduleDoseProgress;
import com.Hamalog.dto.hama.response.MissionRewardResponse;
import com.Hamalog.dto.medication.projection.ScheduleGroupProjection;
import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

@Schema(description = "하루 복용 회차 응답")
public record DailyDoseResponse(
        @Schema(description = "조회한 날짜 (04:00 ~ 다음날 04:00 기준 논리적 날짜)", example = "2026-11-29")
        LocalDate date,

        @Schema(description = "그날 회차 요약")
        DoseSummary summary,

        @ArraySchema(arraySchema = @Schema(
                description = "시간대별 회차. MORNING, LUNCH, EVENING 순서로 항상 3개이며 회차가 없으면 doses 가 빈 배열"))
        List<SlotDoses> slots,

        @JsonInclude(JsonInclude.Include.NON_NULL)
        @Schema(description = "이번 기록으로 지급된 미션 보상 (POST /batch 응답에만 포함, 없으면 빈 배열). "
                + "GET 조회에는 없음", nullable = true)
        List<MissionRewardResponse> rewards
) {
    @Schema(description = "하루 회차 요약")
    public record DoseSummary(
            @Schema(description = "그날 전체 회차 수 (UPCOMING·DUE 포함, 기록하지 않은 BEFORE_REGISTRATION 제외)", example = "6")
            int scheduled,

            @Schema(description = "복용 회차 수 (TAKEN + TAKEN_LATE)", example = "4")
            int taken,

            @Schema(description = "건너뜀 회차 수 (SKIPPED)", example = "0")
            int skipped,

            @Schema(description = "놓친 회차 수 (MISSED)", example = "1")
            int missed,

            @Schema(description = "이행률 (%) = taken / (taken + skipped + missed), 분모 0 이면 0.0", example = "80.0")
            double rate,

            @Schema(description = "기록하지 않은 등록 전 회차 수 (BEFORE_REGISTRATION, 위 모든 수에서 빠짐 - D44)", example = "2")
            int beforeRegistration
    ) {
        public static DoseSummary of(List<MedicationDose> doses) {
            DoseTally tally = DoseTally.of(doses);
            int beforeRegistration = (int) doses.stream().filter(MedicationDose::isBeforeRegistration).count();
            return new DoseSummary(tally.scheduled(), tally.takenTotal(), tally.skipped(), tally.missed(), tally.rate(),
                    beforeRegistration);
        }
    }

    @Schema(description = "시간대별 회차 목록 (예정 일시 → 약 이름 순)")
    public record SlotDoses(
            @Schema(description = "시간대 (MORNING 04:00–10:59, LUNCH 11:00–16:59, EVENING 17:00–03:59)",
                    example = "MORNING")
            DoseSlot slot,

            @Schema(description = "이 시간대 회차 요약 (위 summary 와 같은 규칙 - 시간대 카드 진행 '아침 1/2' 용, "
                    + "기록하지 않은 등록 전 회차는 scheduled 에서 빠짐, UX D44·QA-027)")
            DoseSummary summary,

            @Schema(description = "회차 목록")
            List<DoseResponse> doses
    ) {
    }

    /**
     * 하루 회차 목록으로 응답 생성
     *
     * @param date     논리적 날짜
     * @param doses    그날 회차 (화면 정렬 순)
     * @param progress 스케줄 ID → 진행 (누적 복용·전체 회차·순번)
     * @param groups   스케줄 ID → 복약 그룹 (그룹 없는 약은 없음)
     */
    public static DailyDoseResponse of(LocalDate date, List<MedicationDose> doses, Map<Long, ScheduleDoseProgress> progress,
                                       Map<Long, ScheduleGroupProjection> groups) {
        List<SlotDoses> slots = Arrays.stream(DoseSlot.values())
                .map(slot -> {
                    List<MedicationDose> slotDoses = doses.stream()
                            .filter(dose -> dose.slot() == slot)
                            .sorted(MedicationDose.DISPLAY_ORDER)
                            .toList();
                    return new SlotDoses(slot, DoseSummary.of(slotDoses), slotDoses.stream()
                            .map(dose -> DoseResponse.from(
                                    dose,
                                    progress.get(dose.schedule().getMedicationScheduleId()),
                                    groups.get(dose.schedule().getMedicationScheduleId())))
                            .toList());
                })
                .toList();
        return new DailyDoseResponse(date, DoseSummary.of(doses), slots, null);
    }

    /**
     * 일괄 기록 응답: 지급된 미션 보상을 붙인다
     */
    public DailyDoseResponse withRewards(List<MissionRewardResponse> rewards) {
        return new DailyDoseResponse(date, summary, slots, List.copyOf(rewards));
    }
}

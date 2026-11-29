package com.Hamalog.dto.medication.response;

import com.Hamalog.domain.medication.MedicationGroupColor;
import com.Hamalog.domain.medication.MedicationScheduleGroup;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDateTime;

public record MedicationScheduleGroupResponse(
    @Schema(description = "그룹 ID", example = "3")
    Long groupId,
    Long memberId,
    @Schema(description = "그룹 이름", example = "영양제")
    String name,
    String description,
    @Schema(description = "그룹 색 키 (앱 토큰 category.{소문자 키})", example = "GREEN")
    MedicationGroupColor color,
    @Schema(description = "그룹에 넣은 약 수 (복용을 끝낸 약 포함)", example = "3")
    long scheduleCount,
    @Schema(description = "그중 복용 중인 약 수", example = "2")
    long activeScheduleCount,
    LocalDateTime createdAt
) {
    public static MedicationScheduleGroupResponse from(MedicationScheduleGroup group, long scheduleCount,
                                                       long activeScheduleCount) {
        return new MedicationScheduleGroupResponse(
            group.getMedicationScheduleGroupId(),
            group.getMember().getMemberId(),
            group.getName(),
            group.getDescription(),
            group.getColor(),
            scheduleCount,
            activeScheduleCount,
            group.getCreatedAt()
        );
    }
}

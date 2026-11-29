package com.Hamalog.dto.medication.response;

import com.Hamalog.domain.medication.MedicationGroupColor;
import com.Hamalog.dto.medication.projection.ScheduleGroupProjection;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 회차의 약이 속한 복약 그룹 (홈 약 줄의 색 점·그룹 이름)
 */
@Schema(description = "약이 속한 복약 그룹 (없으면 group 자체가 null)")
public record DoseGroupResponse(
        @Schema(description = "그룹 ID", example = "3")
        Long groupId,

        @Schema(description = "그룹 이름", example = "영양제")
        String name,

        @Schema(description = "그룹 색 키 (앱 토큰 category.{key})", example = "green")
        MedicationGroupColor color
) {
    public static DoseGroupResponse from(ScheduleGroupProjection group) {
        return group == null ? null : new DoseGroupResponse(group.groupId(), group.groupName(), group.groupColor());
    }
}

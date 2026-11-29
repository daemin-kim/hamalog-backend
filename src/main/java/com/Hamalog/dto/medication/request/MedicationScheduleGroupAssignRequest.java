package com.Hamalog.dto.medication.request;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 약(스케줄)의 그룹 지정 (PUT /medication-schedule/{id}/group). 한 약은 그룹 0~1개.
 *
 * @param groupId 넣을 내 그룹 ID. null 이면 그룹에서 뺀다
 */
public record MedicationScheduleGroupAssignRequest(
    @Schema(description = "넣을 내 그룹 ID. null 이면 그룹에서 뺀다 (다른 그룹에 있었으면 옮겨진다)", example = "3",
            nullable = true)
    Long groupId
) {}

package com.Hamalog.dto.medication.projection;

import com.Hamalog.domain.medication.MedicationGroupColor;

/**
 * 스케줄이 속한 복약 그룹 (스케줄 응답의 groupId·groupName·groupColor)
 *
 * @param scheduleId 복약 스케줄 ID
 * @param groupId    그룹 ID
 * @param groupName  그룹 이름
 * @param groupColor 그룹 색 키
 */
public record ScheduleGroupProjection(Long scheduleId, Long groupId, String groupName, MedicationGroupColor groupColor) {
}

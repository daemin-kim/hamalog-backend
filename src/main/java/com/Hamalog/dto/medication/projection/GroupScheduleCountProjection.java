package com.Hamalog.dto.medication.projection;

/**
 * 그룹별 약 개수
 *
 * @param groupId             그룹 ID
 * @param scheduleCount       그룹에 넣은 약 수 (복용을 끝낸 약 포함)
 * @param activeScheduleCount 그중 복용 중인 약 수
 */
public record GroupScheduleCountProjection(Long groupId, Long scheduleCount, Long activeScheduleCount) {
}

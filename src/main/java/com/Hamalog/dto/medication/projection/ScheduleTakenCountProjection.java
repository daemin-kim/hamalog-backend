package com.Hamalog.dto.medication.projection;

/**
 * 스케줄별 누적 복용 횟수 조회 결과
 *
 * @param scheduleId 복약 스케줄 ID
 * @param takenCount 복용 완료 기록 수
 */
public record ScheduleTakenCountProjection(Long scheduleId, Long takenCount) {
}

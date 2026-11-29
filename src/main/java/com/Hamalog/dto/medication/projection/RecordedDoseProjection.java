package com.Hamalog.dto.medication.projection;

import java.time.LocalDate;

/**
 * 회차 기록 (전체 회차·누적 복용 횟수 계산용 - 엔티티를 올리지 않고 필요한 값만)
 *
 * @param scheduleId    복약 스케줄 ID
 * @param timeId        복용 시각 ID
 * @param scheduledDate 회차의 논리적 날짜
 * @param taken         복용했으면 true (안 먹음 기록은 false)
 */
public record RecordedDoseProjection(Long scheduleId, Long timeId, LocalDate scheduledDate, Boolean taken) {
}

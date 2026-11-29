package com.Hamalog.dto.medication.projection;

import java.time.LocalDate;

/**
 * 복용 완료 기록의 회차 (누적 복용 횟수 계산용)
 *
 * @param scheduleId    복약 스케줄 ID
 * @param timeId        복용 시각 ID
 * @param scheduledDate 회차의 논리적 날짜
 */
public record TakenDoseProjection(Long scheduleId, Long timeId, LocalDate scheduledDate) {
}

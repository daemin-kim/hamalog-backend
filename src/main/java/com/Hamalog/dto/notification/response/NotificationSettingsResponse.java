package com.Hamalog.dto.notification.response;

import com.Hamalog.domain.notification.NotificationSettings;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDateTime;
import java.time.LocalTime;

/**
 * 알림 설정 응답 DTO
 * 앱은 이 값으로 기기 로컬 알림을 예약한다. 기록 알림 시각은 꺼져 있어도 마지막 값(처음엔 기본값)이 들어 있다.
 */
@Schema(description = "알림 설정 (발송은 기기 로컬 알림, 서버는 기기 간 동기화용으로 저장)")
public record NotificationSettingsResponse(
        @Schema(description = "알림 설정 ID", example = "1")
        Long notificationSettingsId,

        @Schema(description = "회원 ID", example = "1")
        Long memberId,

        @Schema(description = "복용 시간 알림 전체 켜기·끄기 (기본 켬). 꺼져 있으면 앱은 리마인드·약 이름 값과 상관없이 "
                + "복약 알림을 예약하지 않는다", example = "true")
        boolean doseAlarmEnabled,

        @Schema(description = "복약 리마인드: 복용 시간에 기록하지 않으면 30분 뒤 한 번 더 알림 (기본 켬)", example = "true")
        boolean medicationReminderEnabled,

        @Schema(description = "알림에 약 이름 보이기 (기본 끔 — 끄면 시각과 약 개수만)", example = "false")
        boolean showMedicationName,

        @Schema(description = "일기 작성 알림 (기본 끔)", example = "false")
        boolean diaryReminderEnabled,

        @Schema(description = "일기 작성 알림 시각 (기본 21:00)", example = "21:00:00")
        LocalTime diaryReminderTime,

        @Schema(description = "증상 기록 알림 (기본 끔)", example = "false")
        boolean symptomReminderEnabled,

        @Schema(description = "증상 기록 알림 시각 (기본 20:00)", example = "20:00:00")
        LocalTime symptomReminderTime,

        @Schema(description = "수면 시간 기록 알림 (기본 끔)", example = "false")
        boolean sleepReminderEnabled,

        @Schema(description = "수면 시간 기록 알림 시각 (기본 09:00)", example = "09:00:00")
        LocalTime sleepReminderTime,

        @Schema(description = "생성 시각", example = "2026-11-29T10:00:00")
        LocalDateTime createdAt,

        @Schema(description = "마지막 수정 시각 (수정한 적 없으면 null)", nullable = true)
        LocalDateTime updatedAt
) {
    /**
     * Entity → DTO 변환 팩토리 메서드
     */
    public static NotificationSettingsResponse from(NotificationSettings entity) {
        return new NotificationSettingsResponse(
                entity.getNotificationSettingsId(),
                entity.getMember().getMemberId(),
                entity.isDoseAlarmEnabled(),
                entity.isMedicationReminderEnabled(),
                entity.isShowMedicationName(),
                entity.isDiaryReminderEnabled(),
                entity.getDiaryReminderTime(),
                entity.isSymptomReminderEnabled(),
                entity.getSymptomReminderTime(),
                entity.isSleepReminderEnabled(),
                entity.getSleepReminderTime(),
                entity.getCreatedAt(),
                entity.getUpdatedAt()
        );
    }
}

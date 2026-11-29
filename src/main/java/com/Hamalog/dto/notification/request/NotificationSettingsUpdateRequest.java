package com.Hamalog.dto.notification.request;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalTime;

/**
 * 알림 설정 수정 요청 (PUT /notification/settings). 바꾸지 않을 항목은 null(생략)로 보낸다.
 * 시각은 "HH:mm" 또는 "HH:mm:ss".
 */
@Schema(description = "알림 설정 수정 요청 — 바꿀 값만 보낸다")
public record NotificationSettingsUpdateRequest(
        @Schema(description = "복용 시간 알림 전체 켜기·끄기", example = "true")
        Boolean doseAlarmEnabled,

        @Schema(description = "복약 리마인드: 복용 시간에 기록하지 않으면 30분 뒤 한 번 더 알림", example = "true")
        Boolean medicationReminderEnabled,

        @Schema(description = "알림에 약 이름 보이기 (끄면 시각과 약 개수만)", example = "false")
        Boolean showMedicationName,

        @Schema(description = "일기 작성 알림 켜기", example = "true")
        Boolean diaryReminderEnabled,

        @Schema(description = "일기 작성 알림 시각 (HH:mm)", example = "21:00")
        LocalTime diaryReminderTime,

        @Schema(description = "증상 기록 알림 켜기", example = "false")
        Boolean symptomReminderEnabled,

        @Schema(description = "증상 기록 알림 시각 (HH:mm)", example = "20:00")
        LocalTime symptomReminderTime,

        @Schema(description = "수면 시간 기록 알림 켜기", example = "false")
        Boolean sleepReminderEnabled,

        @Schema(description = "수면 시간 기록 알림 시각 (HH:mm)", example = "09:00")
        LocalTime sleepReminderTime
) {}

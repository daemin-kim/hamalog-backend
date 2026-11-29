package com.Hamalog.service.notification;

import com.Hamalog.domain.events.notification.NotificationSettingsUpdated;
import com.Hamalog.logging.StructuredLogger;
import com.Hamalog.logging.events.AuditEvent;
import com.Hamalog.logging.events.BusinessEvent;
import java.util.HashMap;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * 알림 설정 이벤트 핸들러
 * 설정 변경을 감사·비즈니스 로그로 남긴다 (비동기). 알림 예약은 앱이 기기에서 하므로 서버 후속 작업은 없다.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class NotificationSettingsEventHandler {

    private final StructuredLogger structuredLogger;

    /**
     * 알림 설정 변경 시 감사·비즈니스 로깅 (비동기)
     */
    @Async("eventExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void handleAsyncProcessing(NotificationSettingsUpdated event) {
        log.debug("Async processing for NotificationSettingsUpdated: memberId={}", event.getMemberId());

        try {
            // 감사 로그 기록
            AuditEvent auditEvent = AuditEvent.builder()
                    .userId(event.getMemberLoginId())
                    .operation("NOTIFICATION_SETTINGS_UPDATED")
                    .entityType("NotificationSettings")
                    .entityId(event.getNotificationSettingsId().toString())
                    .details("DoseAlarm: " + event.getDoseAlarmEnabled() +
                            ", MedicationReminder: " + event.getMedicationReminderEnabled() +
                            ", DiaryReminder: " + event.getDiaryReminderEnabled() +
                            ", SymptomReminder: " + event.getSymptomReminderEnabled() +
                            ", SleepReminder: " + event.getSleepReminderEnabled())
                    .build();
            structuredLogger.audit(auditEvent);

            // 비즈니스 이벤트 로깅
            Map<String, Object> metadata = new HashMap<>();
            metadata.put("doseAlarmEnabled", String.valueOf(event.getDoseAlarmEnabled()));
            metadata.put("medicationReminderEnabled", String.valueOf(event.getMedicationReminderEnabled()));
            metadata.put("showMedicationName", String.valueOf(event.getShowMedicationName()));
            metadata.put("diaryReminderEnabled", String.valueOf(event.getDiaryReminderEnabled()));
            metadata.put("diaryReminderTime", String.valueOf(event.getDiaryReminderTime()));
            metadata.put("symptomReminderEnabled", String.valueOf(event.getSymptomReminderEnabled()));
            metadata.put("symptomReminderTime", String.valueOf(event.getSymptomReminderTime()));
            metadata.put("sleepReminderEnabled", String.valueOf(event.getSleepReminderEnabled()));
            metadata.put("sleepReminderTime", String.valueOf(event.getSleepReminderTime()));

            BusinessEvent businessEvent = BusinessEvent.builder()
                    .eventType("NOTIFICATION_SETTINGS_UPDATED")
                    .userId(event.getMemberLoginId())
                    .entity("NotificationSettings")
                    .action("UPDATED")
                    .result("SUCCESS")
                    .metadata(metadata)
                    .build();

            structuredLogger.business(businessEvent);

            log.info("Completed async processing for NotificationSettingsUpdated: memberId={}",
                    event.getMemberId());

        } catch (Exception e) {
            log.error("Failed async processing for NotificationSettingsUpdated: memberId={}",
                    event.getMemberId(), e);
        }
    }
}

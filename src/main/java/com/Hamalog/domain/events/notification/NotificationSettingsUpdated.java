package com.Hamalog.domain.events.notification;

import com.Hamalog.domain.events.DomainEvent;
import com.Hamalog.domain.notification.NotificationSettings;
import java.time.LocalTime;
import lombok.Getter;

/**
 * 알림 설정 변경 이벤트
 * 알림 설정이 변경될 때 발행되어 이벤트 저장소 기록과 감사·비즈니스 로깅에 사용된다.
 * (발송은 앱의 기기 로컬 알림이라 서버에서 다시 예약할 것은 없다)
 */
@Getter
public class NotificationSettingsUpdated extends DomainEvent {

    private final Long notificationSettingsId;
    private final Long memberId;
    private final String memberLoginId;
    private final Boolean doseAlarmEnabled;
    private final Boolean medicationReminderEnabled;
    private final Boolean showMedicationName;
    private final Boolean diaryReminderEnabled;
    private final LocalTime diaryReminderTime;
    private final Boolean symptomReminderEnabled;
    private final LocalTime symptomReminderTime;
    private final Boolean sleepReminderEnabled;
    private final LocalTime sleepReminderTime;

    public NotificationSettingsUpdated(NotificationSettings settings, Long memberId, String memberLoginId) {
        super();
        this.notificationSettingsId = settings.getNotificationSettingsId();
        this.memberId = memberId;
        this.memberLoginId = memberLoginId;
        this.doseAlarmEnabled = settings.isDoseAlarmEnabled();
        this.medicationReminderEnabled = settings.isMedicationReminderEnabled();
        this.showMedicationName = settings.isShowMedicationName();
        this.diaryReminderEnabled = settings.isDiaryReminderEnabled();
        this.diaryReminderTime = settings.getDiaryReminderTime();
        this.symptomReminderEnabled = settings.isSymptomReminderEnabled();
        this.symptomReminderTime = settings.getSymptomReminderTime();
        this.sleepReminderEnabled = settings.isSleepReminderEnabled();
        this.sleepReminderTime = settings.getSleepReminderTime();
    }

    @Override
    public String getAggregateId() {
        return memberId.toString();
    }

    @Override
    public String toString() {
        return String.format(
                "NotificationSettingsUpdated{memberId=%d, doseAlarm=%s, medicationReminder=%s, diary=%s, symptom=%s, "
                        + "sleep=%s, occurredOn=%s}",
                memberId, doseAlarmEnabled, medicationReminderEnabled, diaryReminderEnabled, symptomReminderEnabled,
                sleepReminderEnabled, getOccurredOn()
        );
    }
}

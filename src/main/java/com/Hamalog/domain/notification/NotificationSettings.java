package com.Hamalog.domain.notification;

import com.Hamalog.common.time.AppClock;
import com.Hamalog.domain.member.Member;
import jakarta.persistence.*;
import java.time.LocalDateTime;
import java.time.LocalTime;
import lombok.*;

/**
 * 알림 설정 엔티티
 *
 * 알림은 앱이 기기 로컬 알림(expo-notifications)으로 예약·발송하고, 서버는 회원의 여러 기기가
 * 같은 설정을 쓰도록 값만 저장한다 (ux/decisions.md D3·D40, ux/gaps.md G17).
 * 복용 시간 알림의 시각은 스케줄의 복용 시간을 그대로 쓰므로 여기엔 켜기·끄기만 있다.
 * 항목 사이 의존(복용 시간 알림을 끄면 리마인드·약 이름 토글 비활성)은 앱이 처리하고, 서버는 각 값을 그대로 둔다.
 */
@Entity
@Table(name = "notification_settings")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class NotificationSettings {

    /** 일기 작성 알림 기본 시각 (D3) */
    public static final LocalTime DEFAULT_DIARY_REMINDER_TIME = LocalTime.of(21, 0);

    /** 증상 기록 알림 기본 시각 (D3) */
    public static final LocalTime DEFAULT_SYMPTOM_REMINDER_TIME = LocalTime.of(20, 0);

    /** 수면 기록 알림 기본 시각 (D3) */
    public static final LocalTime DEFAULT_SLEEP_REMINDER_TIME = LocalTime.of(9, 0);

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "notification_settings_id")
    private Long notificationSettingsId;

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "member_id", nullable = false, unique = true)
    private Member member;

    // 복용 시간 알림 전체 켜기·끄기 (D40) — 끄면 앱이 복용 시간 알림·리마인드를 모두 취소
    @Column(name = "dose_alarm_enabled", nullable = false)
    private boolean doseAlarmEnabled;

    // 복약 리마인드: 복용 시간에 기록하지 않으면 30분 뒤 한 번 더 알림
    @Column(name = "medication_reminder_enabled", nullable = false)
    private boolean medicationReminderEnabled;

    // 알림(잠금화면 포함)에 약 이름 보이기 — 끄면 시각과 약 개수만
    @Column(name = "show_medication_name", nullable = false)
    private boolean showMedicationName;

    // 일기 작성 알림
    @Column(name = "diary_reminder_enabled", nullable = false)
    private boolean diaryReminderEnabled;

    @Column(name = "diary_reminder_time", nullable = false)
    private LocalTime diaryReminderTime;

    // 증상 기록 알림
    @Column(name = "symptom_reminder_enabled", nullable = false)
    private boolean symptomReminderEnabled;

    @Column(name = "symptom_reminder_time", nullable = false)
    private LocalTime symptomReminderTime;

    // 수면 시간 기록 알림
    @Column(name = "sleep_reminder_enabled", nullable = false)
    private boolean sleepReminderEnabled;

    @Column(name = "sleep_reminder_time", nullable = false)
    private LocalTime sleepReminderTime;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @Version
    @Column(name = "version")
    private Long version;

    /**
     * 새 알림 설정 생성 (기본값: 복용 시간 알림·리마인드 켬, 약 이름 숨김, 기록 알림 끔 + D3 기본 시각)
     */
    public NotificationSettings(Member member) {
        this.member = member;
        this.doseAlarmEnabled = true;
        this.medicationReminderEnabled = true;
        this.showMedicationName = false;
        this.diaryReminderEnabled = false;
        this.diaryReminderTime = DEFAULT_DIARY_REMINDER_TIME;
        this.symptomReminderEnabled = false;
        this.symptomReminderTime = DEFAULT_SYMPTOM_REMINDER_TIME;
        this.sleepReminderEnabled = false;
        this.sleepReminderTime = DEFAULT_SLEEP_REMINDER_TIME;
        this.createdAt = AppClock.now();
    }

    /**
     * 알림 설정 부분 수정 — null 인 값은 바꾸지 않는다.
     * 알림을 꺼도 시각은 남겨 두어 다시 켤 때 이전 시각으로 열 수 있다.
     */
    public void updateSettings(
            Boolean doseAlarmEnabled,
            Boolean medicationReminderEnabled,
            Boolean showMedicationName,
            Boolean diaryReminderEnabled,
            LocalTime diaryReminderTime,
            Boolean symptomReminderEnabled,
            LocalTime symptomReminderTime,
            Boolean sleepReminderEnabled,
            LocalTime sleepReminderTime
    ) {
        if (doseAlarmEnabled != null) {
            this.doseAlarmEnabled = doseAlarmEnabled;
        }
        if (medicationReminderEnabled != null) {
            this.medicationReminderEnabled = medicationReminderEnabled;
        }
        if (showMedicationName != null) {
            this.showMedicationName = showMedicationName;
        }
        if (diaryReminderEnabled != null) {
            this.diaryReminderEnabled = diaryReminderEnabled;
        }
        if (diaryReminderTime != null) {
            this.diaryReminderTime = diaryReminderTime;
        }
        if (symptomReminderEnabled != null) {
            this.symptomReminderEnabled = symptomReminderEnabled;
        }
        if (symptomReminderTime != null) {
            this.symptomReminderTime = symptomReminderTime;
        }
        if (sleepReminderEnabled != null) {
            this.sleepReminderEnabled = sleepReminderEnabled;
        }
        if (sleepReminderTime != null) {
            this.sleepReminderTime = sleepReminderTime;
        }
        this.updatedAt = AppClock.now();
    }
}

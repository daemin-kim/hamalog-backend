package com.Hamalog.dto.export;

import com.Hamalog.dto.notification.response.NotificationSettingsResponse;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

/**
 * 내 데이터 전체 내보내기 (개인정보 이동권 - 형식 2.0).
 * 기간 제한·건수 제한 없이 회원의 모든 기록을 담는다. 목록은 오래된 것부터.
 */
public record ExportDataResponse(
    ExportMeta meta,
    MemberExportData member,
    ConsentExportData consent,
    NotificationSettingsResponse notificationSettings,
    List<MedicationScheduleExportData> medicationSchedules,
    List<MedicationGroupExportData> medicationGroups,
    List<MedicationRecordExportData> medicationRecords,
    List<MoodDiaryExportData> moodDiaries,
    List<SideEffectRecordExportData> sideEffectRecords,
    List<CustomSideEffectExportData> customSideEffects,
    List<SleepRecordExportData> sleepRecords
) {
    public record ExportMeta(
        LocalDateTime exportedAt,
        String format,
        String version
    ) {}

    public record MemberExportData(
        Long memberId,
        String loginId,
        String accountType,
        String name,
        String nickName,
        String phoneNumber,
        LocalDate birth,
        String email,
        LocalDateTime createdAt
    ) {}

    /** 약관·선택 동의 시각 (동의하지 않은 항목은 null) */
    public record ConsentExportData(
        String termsVersion,
        LocalDateTime termsAgreedAt,
        LocalDateTime ageOver14AgreedAt,
        LocalDateTime termsOfServiceAgreedAt,
        LocalDateTime privacyPolicyAgreedAt,
        LocalDateTime sensitiveInfoAgreedAt,
        LocalDateTime nightNotificationAgreedAt,
        LocalDateTime marketingAgreedAt,
        LocalDateTime marketingThirdPartyAgreedAt
    ) {}

    public record MedicationScheduleExportData(
        Long scheduleId,
        String name,
        String hospitalName,
        LocalDate prescriptionDate,
        String memo,
        LocalDate startOfAd,
        Integer prescriptionDays,
        Integer perDay,
        String alarmType,
        Boolean isActive,
        LocalDateTime finishedAt,
        LocalDateTime createdAt,
        boolean hasImage,
        Long groupId,
        List<MedicationTimeExportData> times
    ) {}

    /** 복용 시각 (삭제·변경된 시각도 포함 - 지난 기록이 가리킨다) */
    public record MedicationTimeExportData(
        Long timeId,
        LocalTime takeTime,
        LocalDate effectiveFrom,
        LocalDateTime deletedAt,
        LocalDateTime createdAt
    ) {}

    public record MedicationGroupExportData(
        Long groupId,
        String name,
        String description,
        String color,
        LocalDateTime createdAt,
        List<Long> scheduleIds
    ) {}

    /**
     * 복약 기록 (회차 날짜 기준)
     *
     * @param status 회차 상태 (TAKEN·TAKEN_LATE·SKIPPED, 회차 날짜를 모르는 예전 기록은 null)
     */
    public record MedicationRecordExportData(
        Long recordId,
        Long scheduleId,
        String medicationName,
        Long timeId,
        LocalDate scheduledDate,
        LocalDateTime plannedAt,
        String status,
        Boolean isTakeMedication,
        LocalDateTime realTakeTime
    ) {}

    /**
     * @param content 예전 형식과 같은 본문 (자유 형식 내용 또는 템플릿 답변을 줄바꿈으로 이은 것)
     */
    public record MoodDiaryExportData(
        Long diaryId,
        LocalDate diaryDate,
        String moodType,
        String diaryType,
        String content,
        String templateAnswer1,
        String templateAnswer2,
        String templateAnswer3,
        String templateAnswer4,
        String freeContent,
        LocalDateTime createdAt
    ) {}

    /**
     * @param sideEffects 예전 형식과 같은 "이름(심각도: n)" 목록
     */
    public record SideEffectRecordExportData(
        Long recordId,
        LocalDateTime createdAt,
        List<String> sideEffects,
        Long linkedScheduleId,
        List<SideEffectItemExportData> items
    ) {}

    public record SideEffectItemExportData(
        Long sideEffectId,
        String name,
        String category,
        boolean custom,
        Integer degree
    ) {}

    /** 직접 입력한 증상 */
    public record CustomSideEffectExportData(
        Long sideEffectId,
        String name,
        LocalDateTime createdAt
    ) {}

    public record SleepRecordExportData(
        Long recordId,
        LocalDate recordDate,
        LocalDateTime sleepAt,
        LocalDateTime wakeAt,
        int durationMinutes,
        Boolean refreshed
    ) {}
}

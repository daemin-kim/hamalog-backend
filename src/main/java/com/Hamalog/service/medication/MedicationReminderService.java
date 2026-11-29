package com.Hamalog.service.medication;

import com.Hamalog.domain.medication.DosePolicy;
import com.Hamalog.domain.medication.DoseStatus;
import com.Hamalog.repository.medication.MedicationRecordRepository;
import com.Hamalog.service.notification.FcmPushService;
import com.Hamalog.service.queue.QueuedNotificationService;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 복약 리마인더 서비스
 * 복약 미완료 확인 및 알림 발송
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
@Slf4j
public class MedicationReminderService {

    private final MedicationRecordRepository recordRepository;
    private final MedicationDoseReader medicationDoseReader;
    private final FcmPushService fcmPushService;
    private final QueuedNotificationService queuedNotificationService;
    private final Clock clock;

    /**
     * 복약 미완료 건 확인 및 알림 발송
     * 로그인 시 호출되어 오늘 복약 미완료 건을 확인합니다.
     */
    @Async("eventExecutor")
    public void checkAndNotifyMissedMedications(Long memberId) {
        try {
            int missedCount = countTodayMissedMedications(memberId);

            if (missedCount > 0) {
                log.info("Found {} missed medications for memberId: {}", missedCount, memberId);
                fcmPushService.sendMissedMedicationReminder(memberId, missedCount);
            }
        } catch (Exception e) {
            log.error("Failed to check missed medications for memberId: {}", memberId, e);
        }
    }

    /**
     * 오늘 놓친 복용 회차 수 (MISSED: 기록 없이 예정 시각 + 인정 시간 경과)
     * 하루 회차 조회·통계와 같은 회차 계산을 사용한다. 오늘은 04:00 기준 논리적 날짜다.
     */
    public int countTodayMissedMedications(Long memberId) {
        LocalDateTime now = LocalDateTime.now(clock);
        LocalDate today = DosePolicy.logicalDateOf(now);

        return (int) medicationDoseReader.readDoses(memberId, today, today, now).stream()
                .filter(dose -> dose.status() == DoseStatus.MISSED)
                .count();
    }

    /**
     * 복용 1시간 후 부작용 기록 권유 알림 예약
     * Redis Stream 메시지 큐를 통해 비동기로 처리됩니다.
     */
    @Async("eventExecutor")
    public void scheduleSideEffectRecordReminder(Long memberId, Long scheduleId, LocalDateTime takeTime) {
        try {
            LocalDateTime reminderTime = takeTime.plusHours(1);

            if (reminderTime.isAfter(LocalDateTime.now(clock))) {
                log.info("Scheduling side effect reminder for memberId: {} at {}", memberId, reminderTime);

                // 메시지 큐를 통해 부작용 기록 권유 알림 발송
                queuedNotificationService.sendSideEffectRecordReminder(
                        memberId,
                        "약 복용 1시간이 지났습니다. 혹시 부작용이 있다면 기록해주세요."
                );
            }
        } catch (Exception e) {
            log.error("Failed to schedule side effect reminder for memberId: {}", memberId, e);
        }
    }

    /**
     * 연속 복약 일수 계산
     */
    public int calculateConsecutiveMedicationDays(Long memberId, Long scheduleId) {
        LocalDate today = LocalDate.now(clock);
        int consecutiveDays = 0;

        for (int i = 0; i < 365; i++) {
            LocalDate date = today.minusDays(i);
            LocalDateTime startOfDay = date.atStartOfDay();
            LocalDateTime endOfDay = date.atTime(23, 59, 59);

            // 해당 날짜에 복약 기록이 있는지 확인
            long recordCount = recordRepository.countTakenByMemberIdAndDateRange(
                    memberId, startOfDay, endOfDay);

            if (recordCount > 0) {
                consecutiveDays++;
            } else {
                break; // 연속이 끊기면 종료
            }
        }

        return consecutiveDays;
    }
}

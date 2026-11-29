package com.Hamalog.service.medication;

import static com.Hamalog.service.medication.MedicationDoseFixtures.clockAt;
import static com.Hamalog.service.medication.MedicationDoseFixtures.member;
import static com.Hamalog.service.medication.MedicationDoseFixtures.record;
import static com.Hamalog.service.medication.MedicationDoseFixtures.schedule;
import static com.Hamalog.service.medication.MedicationDoseFixtures.time;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.Hamalog.domain.medication.DosePolicy;
import com.Hamalog.domain.medication.MedicationSchedule;
import com.Hamalog.domain.medication.MedicationTime;
import com.Hamalog.repository.medication.MedicationRecordRepository;
import com.Hamalog.repository.medication.MedicationScheduleRepository;
import com.Hamalog.service.notification.FcmPushService;
import com.Hamalog.service.queue.QueuedNotificationService;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("MedicationReminderService 테스트")
class MedicationReminderServiceTest {

    private static final Long MEMBER_ID = 1L;
    private static final LocalDate TODAY = LocalDate.of(2026, 11, 29);

    @Mock
    private MedicationScheduleRepository medicationScheduleRepository;

    @Mock
    private MedicationRecordRepository medicationRecordRepository;

    @Mock
    private FcmPushService fcmPushService;

    @Mock
    private QueuedNotificationService queuedNotificationService;

    private MedicationSchedule schedule;
    private MedicationTime morning;

    @BeforeEach
    void setUp() {
        schedule = schedule(101L, member(MEMBER_ID), "혈압약", TODAY.minusDays(3), 30);
        morning = time(schedule, 11L, LocalTime.of(8, 0));
        time(schedule, 12L, LocalTime.of(10, 30));
        time(schedule, 13L, LocalTime.of(20, 0));
    }

    private MedicationReminderService serviceAt(LocalDateTime now) {
        MedicationDoseReader reader = new MedicationDoseReader(
                medicationScheduleRepository, medicationRecordRepository, DosePolicy.defaultPolicy());
        return new MedicationReminderService(
                medicationRecordRepository, reader, fcmPushService, queuedNotificationService, clockAt(now));
    }

    @Nested
    @DisplayName("오늘 놓친 회차 수")
    class CountTodayMissed {

        @Test
        @DisplayName("기록 없이 예정 + 2시간이 지난 회차만 센다 (복용·아직 인정 시간 안·예정 전 회차 제외)")
        void countsOnlyMissed() {
            // given: 12:00 - 08:00 복용, 10:30 은 12:30 까지 DUE, 20:00 은 UPCOMING
            when(medicationScheduleRepository.findDoseTargetsWithTimesByMemberId(MEMBER_ID)).thenReturn(List.of(schedule));
            when(medicationRecordRepository.findByMemberIdAndScheduledDateBetween(MEMBER_ID, TODAY, TODAY))
                    .thenReturn(List.of(record(1L, schedule, morning, TODAY, true, TODAY.atTime(8, 5))));

            // when & then
            assertThat(serviceAt(TODAY.atTime(12, 0)).countTodayMissedMedications(MEMBER_ID)).isZero();
            assertThat(serviceAt(TODAY.atTime(12, 31)).countTodayMissedMedications(MEMBER_ID)).isEqualTo(1);
        }

        @Test
        @DisplayName("회원의 오늘 회차 중 놓친 회차 수로 알림을 보낸다")
        void notifiesMissedCount() {
            // given: 23:00 - 08:00, 10:30 기록 없음 → 2회 놓침, 20:00 은 22:00 경과로 놓침
            when(medicationScheduleRepository.findDoseTargetsWithTimesByMemberId(MEMBER_ID)).thenReturn(List.of(schedule));
            when(medicationRecordRepository.findByMemberIdAndScheduledDateBetween(MEMBER_ID, TODAY, TODAY))
                    .thenReturn(List.of());

            // when
            serviceAt(TODAY.atTime(23, 0)).checkAndNotifyMissedMedications(MEMBER_ID);

            // then
            verify(fcmPushService).sendMissedMedicationReminder(MEMBER_ID, 3);
        }

        @Test
        @DisplayName("놓친 회차가 없으면 알림을 보내지 않는다")
        void noNotificationWhenNothingMissed() {
            // given
            when(medicationScheduleRepository.findDoseTargetsWithTimesByMemberId(MEMBER_ID)).thenReturn(List.of());

            // when
            serviceAt(TODAY.atTime(23, 0)).checkAndNotifyMissedMedications(MEMBER_ID);

            // then
            verify(fcmPushService, never()).sendMissedMedicationReminder(anyLong(), anyInt());
        }
    }
}

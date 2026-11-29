package com.Hamalog.service.export;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import com.Hamalog.domain.diary.MoodDiary;
import com.Hamalog.domain.diary.MoodType;
import com.Hamalog.domain.medication.AlarmType;
import com.Hamalog.domain.medication.DosePolicy;
import com.Hamalog.domain.medication.MedicationRecord;
import com.Hamalog.domain.medication.MedicationSchedule;
import com.Hamalog.domain.medication.MedicationTime;
import com.Hamalog.domain.member.Member;
import com.Hamalog.domain.sideEffect.SideEffectRecord;
import com.Hamalog.domain.sleep.SleepRecord;
import com.Hamalog.dto.export.ExportDataResponse;
import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.repository.diary.MoodDiaryRepository;
import com.Hamalog.repository.medication.MedicationRecordRepository;
import com.Hamalog.repository.medication.MedicationScheduleGroupRepository;
import com.Hamalog.repository.medication.MedicationScheduleMedicationScheduleGroupRepository;
import com.Hamalog.repository.medication.MedicationScheduleRepository;
import com.Hamalog.repository.member.MemberConsentRepository;
import com.Hamalog.repository.member.MemberRepository;
import com.Hamalog.repository.notification.NotificationSettingsRepository;
import com.Hamalog.repository.sideEffect.SideEffectRecordRepository;
import com.Hamalog.repository.sideEffect.SideEffectRepository;
import com.Hamalog.repository.sideEffect.SideEffectSideEffectRecordRepository;
import com.Hamalog.repository.sleep.SleepRecordRepository;
import com.Hamalog.service.medication.MedicationDoseReader;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.SliceImpl;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * 내 데이터 내보내기 (개인정보 이동권) - 현재 시각 2026-11-29 12:00
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("ExportService 테스트")
class ExportServiceTest {

    private static final Long MEMBER_ID = 1L;
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 29, 12, 0);
    private static final ZoneId ZONE = ZoneId.of("Asia/Seoul");

    @Mock private MemberRepository memberRepository;
    @Mock private MedicationScheduleRepository scheduleRepository;
    @Mock private MedicationRecordRepository recordRepository;
    @Mock private MoodDiaryRepository moodDiaryRepository;
    @Mock private SideEffectRecordRepository sideEffectRecordRepository;
    @Mock private SideEffectSideEffectRecordRepository sideEffectSideEffectRecordRepository;
    @Mock private SideEffectRepository sideEffectRepository;
    @Mock private SleepRecordRepository sleepRecordRepository;
    @Mock private MemberConsentRepository memberConsentRepository;
    @Mock private NotificationSettingsRepository notificationSettingsRepository;
    @Mock private MedicationScheduleGroupRepository groupRepository;
    @Mock private MedicationScheduleMedicationScheduleGroupRepository groupLinkRepository;

    private ExportService exportService;
    private Member member;
    private MedicationSchedule schedule;
    private MedicationTime morning;
    private MedicationTime lateNight;

    @BeforeEach
    void setUp() {
        ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules()
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        MedicationDoseReader reader = new MedicationDoseReader(scheduleRepository, recordRepository, DosePolicy.defaultPolicy());
        exportService = new ExportService(memberRepository, scheduleRepository, recordRepository, moodDiaryRepository,
                sideEffectRecordRepository, sideEffectSideEffectRecordRepository, sideEffectRepository, sleepRecordRepository,
                memberConsentRepository, notificationSettingsRepository, groupRepository, groupLinkRepository, reader,
                DosePolicy.defaultPolicy(), objectMapper, Clock.fixed(NOW.atZone(ZONE).toInstant(), ZONE));

        member = Member.builder().loginId("me@hamalog.com").password("x").name("하마").nickName("하마씨")
                .phoneNumber("01012345678").birth(LocalDate.of(1990, 1, 1)).build();
        ReflectionTestUtils.setField(member, "memberId", MEMBER_ID);
        schedule = new MedicationSchedule(member, "수면제, 저녁", null, null, null, LocalDate.of(2026, 11, 20), 30, 2,
                AlarmType.SOUND);
        ReflectionTestUtils.setField(schedule, "medicationScheduleId", 10L);
        morning = schedule.addMedicationTime(LocalTime.of(9, 0));
        ReflectionTestUtils.setField(morning, "medicationTimeId", 100L);
        lateNight = schedule.addMedicationTime(LocalTime.of(1, 0));
        ReflectionTestUtils.setField(lateNight, "medicationTimeId", 101L);

        when(memberRepository.findById(MEMBER_ID)).thenReturn(Optional.of(member));
        when(scheduleRepository.findAllWithTimesByMemberId(MEMBER_ID)).thenReturn(List.of(schedule));
        when(scheduleRepository.findDoseTargetsWithTimesByMemberId(MEMBER_ID)).thenReturn(List.of(schedule));
        when(recordRepository.findForExportByMemberId(eq(MEMBER_ID), any())).thenReturn(new SliceImpl<>(List.of()));
        when(moodDiaryRepository.findByMember_MemberIdOrderByDiaryDateAsc(eq(MEMBER_ID), any()))
                .thenReturn(new SliceImpl<>(List.of()));
        when(sideEffectRecordRepository.findByMember_MemberIdOrderByCreatedAtAsc(eq(MEMBER_ID), any()))
                .thenReturn(new SliceImpl<>(List.of()));
        when(sleepRecordRepository.findByMember_MemberIdOrderByRecordDateAsc(eq(MEMBER_ID), any()))
                .thenReturn(new SliceImpl<>(List.of()));
        when(groupLinkRepository.findGroupsByScheduleIds(anyCollection())).thenReturn(List.of());
        when(groupRepository.findByMember_MemberIdOrderByCreatedAtDesc(MEMBER_ID)).thenReturn(List.of());
        when(sideEffectRepository.findByMember_MemberIdOrderByCreatedAtDesc(MEMBER_ID)).thenReturn(List.of());
        when(memberConsentRepository.findByMember_MemberId(MEMBER_ID)).thenReturn(Optional.empty());
        when(notificationSettingsRepository.findByMember_MemberId(MEMBER_ID)).thenReturn(Optional.empty());
    }

    private MedicationRecord record(long id, MedicationTime time, LocalDate date, boolean taken, LocalDateTime takenAt) {
        MedicationRecord record = new MedicationRecord(schedule, time, date, taken, takenAt);
        ReflectionTestUtils.setField(record, "medicationRecordId", id);
        return record;
    }

    @Nested
    @DisplayName("JSON 전체 내보내기")
    class ExportAll {

        @Test
        @DisplayName("회원이 없으면 MEMBER_NOT_FOUND 그대로 (JSON 다운로드도 500 으로 감싸지 않음)")
        void memberNotFound() {
            when(memberRepository.findById(MEMBER_ID)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> exportService.exportAllData(MEMBER_ID))
                    .isInstanceOf(CustomException.class).extracting("errorCode").isEqualTo(ErrorCode.MEMBER_NOT_FOUND);
            assertThatThrownBy(() -> exportService.exportAsJson(MEMBER_ID))
                    .isInstanceOf(CustomException.class).extracting("errorCode").isEqualTo(ErrorCode.MEMBER_NOT_FOUND);
        }

        @Test
        @DisplayName("복약 기록에 회차 날짜·예정 시각·상태(안 먹음 포함), 스케줄에 복용 시각(삭제된 시각 포함)")
        void recordsWithStatus() {
            lateNight.delete(LocalDateTime.of(2026, 11, 28, 4, 0));
            when(recordRepository.findForExportByMemberId(eq(MEMBER_ID), any())).thenReturn(new SliceImpl<>(List.of(
                    record(1L, morning, LocalDate.of(2026, 11, 27), true, LocalDateTime.of(2026, 11, 27, 12, 30)),
                    record(2L, morning, LocalDate.of(2026, 11, 28), false, null))));

            ExportDataResponse data = exportService.exportAllData(MEMBER_ID);

            assertThat(data.meta().version()).isEqualTo("2.0");
            assertThat(data.member().loginId()).isEqualTo("me@hamalog.com");
            assertThat(data.medicationRecords()).extracting("recordId", "status", "plannedAt").containsExactly(
                    org.assertj.core.groups.Tuple.tuple(1L, "TAKEN_LATE", LocalDateTime.of(2026, 11, 27, 9, 0)),
                    org.assertj.core.groups.Tuple.tuple(2L, "SKIPPED", LocalDateTime.of(2026, 11, 28, 9, 0)));
            assertThat(data.medicationSchedules()).singleElement().satisfies(s -> {
                assertThat(s.times()).extracting("timeId").containsExactly(100L, 101L);
                assertThat(s.times().get(1).deletedAt()).isEqualTo(LocalDateTime.of(2026, 11, 28, 4, 0));
            });
        }

        @Test
        @DisplayName("기간·건수 제한 없이 나눠 읽는다 (일기 1년·증상 1000건 제한 제거), 수면 기록 포함")
        void pagedWithoutLimits() {
            List<MoodDiary> firstPage = new ArrayList<>();
            for (int i = 0; i < ExportService.PAGE_SIZE; i++) {
                MoodDiary diary = MoodDiary.createMoodOnlyType(member, LocalDate.of(2020, 1, 1).plusDays(i), MoodType.HAPPY);
                ReflectionTestUtils.setField(diary, "moodDiaryId", (long) i);
                firstPage.add(diary);
            }
            MoodDiary old = MoodDiary.createFreeFormType(member, LocalDate.of(2024, 1, 1), MoodType.SAD, "2년 전 일기");
            ReflectionTestUtils.setField(old, "moodDiaryId", 9999L);
            Pageable first = PageRequest.of(0, ExportService.PAGE_SIZE);
            when(moodDiaryRepository.findByMember_MemberIdOrderByDiaryDateAsc(MEMBER_ID, first))
                    .thenReturn(new SliceImpl<>(firstPage, first, true));
            when(moodDiaryRepository.findByMember_MemberIdOrderByDiaryDateAsc(MEMBER_ID, first.next()))
                    .thenReturn(new SliceImpl<>(List.of(old), first.next(), false));

            List<SideEffectRecord> symptoms = new ArrayList<>();
            for (int i = 0; i < 3; i++) {
                SideEffectRecord symptom = SideEffectRecord.builder().member(member)
                        .createdAt(LocalDateTime.of(2019, 1, 1, 9, 0).plusDays(i)).build();
                ReflectionTestUtils.setField(symptom, "sideEffectRecordId", (long) i + 1);
                symptoms.add(symptom);
            }
            when(sideEffectRecordRepository.findByMember_MemberIdOrderByCreatedAtAsc(eq(MEMBER_ID), any()))
                    .thenReturn(new SliceImpl<>(symptoms));
            when(sideEffectSideEffectRecordRepository.findByRecordIdsWithSideEffect(any())).thenReturn(List.of());
            SleepRecord sleep = mockSleep();
            when(sleepRecordRepository.findByMember_MemberIdOrderByRecordDateAsc(eq(MEMBER_ID), any()))
                    .thenReturn(new SliceImpl<>(List.of(sleep)));

            ExportDataResponse data = exportService.exportAllData(MEMBER_ID);

            assertThat(data.moodDiaries()).hasSize(ExportService.PAGE_SIZE + 1);
            assertThat(data.moodDiaries().get(ExportService.PAGE_SIZE).freeContent()).isEqualTo("2년 전 일기");
            assertThat(data.sideEffectRecords()).hasSize(3);
            assertThat(data.sleepRecords()).singleElement().satisfies(s -> assertThat(s.durationMinutes()).isEqualTo(470));
        }

        @Test
        @DisplayName("JSON 다운로드는 날짜를 ISO 문자열로 (앱 응답과 같은 ObjectMapper)")
        void jsonUsesIsoDates() {
            String json = exportService.exportAsJson(MEMBER_ID);

            assertThat(json).contains("\"version\" : \"2.0\"").contains("\"exportedAt\" : \"2026-11-29T12:00:00\"");
        }

        private SleepRecord mockSleep() {
            SleepRecord sleep = org.mockito.Mockito.mock(SleepRecord.class);
            when(sleep.getSleepRecordId()).thenReturn(1L);
            when(sleep.getRecordDate()).thenReturn(LocalDate.of(2026, 11, 29));
            when(sleep.getSleepAt()).thenReturn(LocalDateTime.of(2026, 11, 28, 23, 40));
            when(sleep.getWakeAt()).thenReturn(LocalDateTime.of(2026, 11, 29, 7, 30));
            when(sleep.getDurationMinutes()).thenReturn(470);
            return sleep;
        }
    }

    @Nested
    @DisplayName("진료용 CSV")
    class Csv {

        @Test
        @DisplayName("회차 날짜(04:00 기준) 기준, 안 먹음·놓침 포함, 날짜·예정 시각 순, 아직 안 온 회차 제외")
        void dosesByLogicalDate() {
            // 11-27 새벽 1시 회차(= 11-28 01:10 에 먹음)는 실제 복용 날짜(11-28)가 아니라 회차 날짜 11-27 로
            MedicationRecord lateNightTaken = record(1L, lateNight, LocalDate.of(2026, 11, 27), true,
                    LocalDateTime.of(2026, 11, 28, 1, 10));
            MedicationRecord morningSkipped = record(2L, morning, LocalDate.of(2026, 11, 28), false, null);
            when(recordRepository.findByMemberIdAndScheduledDateBetween(MEMBER_ID, LocalDate.of(2026, 11, 27),
                    LocalDate.of(2026, 11, 29))).thenReturn(List.of(lateNightTaken, morningSkipped));

            String csv = exportService.exportMedicationRecordsAsCsv(MEMBER_ID, LocalDate.of(2026, 11, 27),
                    LocalDate.of(2026, 12, 31));

            assertThat(csv.split("\n")).containsExactly(
                    "날짜,예정 시각,약 이름,상태,복용 시각",
                    "2026-11-27,09:00,\"수면제, 저녁\",놓침,",
                    "2026-11-27,01:00,\"수면제, 저녁\",복용,2026-11-28 01:10:00",
                    "2026-11-28,09:00,\"수면제, 저녁\",안 먹음,",
                    "2026-11-28,01:00,\"수면제, 저녁\",놓침,",
                    "2026-11-29,09:00,\"수면제, 저녁\",놓침,");
        }

        @Test
        @DisplayName("시작일이 종료일보다 늦으면 400 INVALID_QUERY_RANGE, 미래 기간이면 헤더만")
        void range() {
            assertThatThrownBy(() -> exportService.exportMedicationRecordsAsCsv(
                    MEMBER_ID, LocalDate.of(2026, 11, 29), LocalDate.of(2026, 11, 1)))
                    .extracting("errorCode").isEqualTo(ErrorCode.INVALID_QUERY_RANGE);
            assertThat(exportService.exportMedicationRecordsAsCsv(
                    MEMBER_ID, LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31))).isEqualTo(ExportService.CSV_HEADER);
        }
    }
}

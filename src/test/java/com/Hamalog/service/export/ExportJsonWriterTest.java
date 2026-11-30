package com.Hamalog.service.export;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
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
import com.Hamalog.service.common.TransactionRunner;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Arrays;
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
import org.springframework.transaction.PlatformTransactionManager;

/**
 * 전체 내보내기 JSON 스트리밍 - 현재 시각 2026-11-29 12:00
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("ExportJsonWriter 테스트")
class ExportJsonWriterTest {

    private static final Long MEMBER_ID = 1L;
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 29, 12, 0);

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

    private final PlatformTransactionManager transactionManager = mock(PlatformTransactionManager.class);
    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules()
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    private ExportJsonWriter writer;
    private Member member;
    private MedicationSchedule schedule;
    private MedicationTime morning;
    private MedicationTime lateNight;

    @BeforeEach
    void setUp() {
        writer = new ExportJsonWriter(memberRepository, scheduleRepository, recordRepository, moodDiaryRepository,
                sideEffectRecordRepository, sideEffectSideEffectRecordRepository, sideEffectRepository, sleepRecordRepository,
                memberConsentRepository, notificationSettingsRepository, groupRepository, groupLinkRepository,
                DosePolicy.defaultPolicy(), new TransactionRunner(transactionManager), objectMapper);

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

    private JsonNode export(JsonLayout layout) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        writer.write(writer.prepare(MEMBER_ID, NOW), layout, out);
        return objectMapper.readTree(out.toByteArray());
    }

    @Nested
    @DisplayName("내용 (예전 형식 2.0 그대로)")
    class Content {

        @Test
        @DisplayName("회원이 없으면 앞부분을 읽을 때(응답을 보내기 전) MEMBER_NOT_FOUND")
        void memberNotFound() {
            when(memberRepository.findById(MEMBER_ID)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> writer.prepare(MEMBER_ID, NOW))
                    .isInstanceOf(CustomException.class).extracting("errorCode").isEqualTo(ErrorCode.MEMBER_NOT_FOUND);
        }

        @Test
        @DisplayName("복약 기록에 회차 날짜·예정 시각·상태(안 먹음 포함), 스케줄에 복용 시각(삭제된 시각 포함)")
        void recordsWithStatus() throws IOException {
            lateNight.delete(LocalDateTime.of(2026, 11, 28, 4, 0));
            when(recordRepository.findForExportByMemberId(eq(MEMBER_ID), any())).thenReturn(new SliceImpl<>(List.of(
                    record(1L, morning, LocalDate.of(2026, 11, 27), true, LocalDateTime.of(2026, 11, 27, 12, 30)),
                    record(2L, morning, LocalDate.of(2026, 11, 28), false, null),
                    record(3L, morning, null, true, LocalDateTime.of(2025, 1, 1, 9, 0)))));

            JsonNode data = export(JsonLayout.COMPACT);

            assertThat(data.at("/meta/version").asText()).isEqualTo("2.0");
            assertThat(data.at("/meta/exportedAt").asText()).isEqualTo("2026-11-29T12:00:00");
            assertThat(data.at("/member/loginId").asText()).isEqualTo("me@hamalog.com");
            assertThat(data.get("consent").isNull()).isTrue();
            JsonNode records = data.get("medicationRecords");
            assertThat(records).hasSize(3);
            assertThat(records.get(0).get("status").asText()).isEqualTo("TAKEN_LATE");
            assertThat(records.get(0).get("plannedAt").asText()).isEqualTo("2026-11-27T09:00:00");
            assertThat(records.get(0).get("medicationName").asText()).isEqualTo("수면제, 저녁");
            assertThat(records.get(1).get("status").asText()).isEqualTo("SKIPPED");
            assertThat(records.get(2).get("status").isNull()).as("회차 날짜를 모르는 예전 기록").isTrue();
            JsonNode times = data.at("/medicationSchedules/0/times");
            assertThat(times.findValuesAsText("timeId")).containsExactly("100", "101");
            assertThat(times.get(1).get("deletedAt").asText()).isEqualTo("2026-11-28T04:00:00");
        }

        @Test
        @DisplayName("기간·건수 제한 없이 나눠 읽는다 (일기 1년·증상 1000건 제한 없음), 수면 기록 포함")
        void pagedWithoutLimits() throws IOException {
            List<MoodDiary> firstPage = new ArrayList<>();
            for (int i = 0; i < ExportJsonWriter.PAGE_SIZE; i++) {
                MoodDiary diary = MoodDiary.createMoodOnlyType(member, LocalDate.of(2020, 1, 1).plusDays(i), MoodType.HAPPY);
                ReflectionTestUtils.setField(diary, "moodDiaryId", (long) i);
                firstPage.add(diary);
            }
            MoodDiary old = MoodDiary.createFreeFormType(member, LocalDate.of(2024, 1, 1), MoodType.SAD, "2년 전 일기");
            ReflectionTestUtils.setField(old, "moodDiaryId", 9999L);
            Pageable first = PageRequest.of(0, ExportJsonWriter.PAGE_SIZE);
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

            JsonNode data = export(JsonLayout.PRETTY);

            assertThat(data.get("moodDiaries")).hasSize(ExportJsonWriter.PAGE_SIZE + 1);
            assertThat(data.at("/moodDiaries/" + ExportJsonWriter.PAGE_SIZE + "/freeContent").asText()).isEqualTo("2년 전 일기");
            assertThat(data.get("sideEffectRecords")).hasSize(3);
            assertThat(data.at("/sleepRecords/0/durationMinutes").asInt()).isEqualTo(470);
        }

        @Test
        @DisplayName("최상위 필드는 ExportDataResponse 와 같은 이름·순서, 들여쓴 파일은 날짜가 ISO 문자열")
        void sameTopLevelFieldsAsResponseRecord() throws IOException {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            writer.write(writer.prepare(MEMBER_ID, NOW), JsonLayout.PRETTY, out);
            String json = out.toString(StandardCharsets.UTF_8);

            List<String> fields = new ArrayList<>();
            objectMapper.readTree(json).fieldNames().forEachRemaining(fields::add);
            assertThat(fields).containsExactly(Arrays.stream(ExportDataResponse.class.getRecordComponents())
                    .map(java.lang.reflect.RecordComponent::getName).toArray(String[]::new));
            assertThat(json).contains("\"version\" : \"2.0\"").contains("\"exportedAt\" : \"2026-11-29T12:00:00\"");
        }

        private SleepRecord mockSleep() {
            SleepRecord sleep = mock(SleepRecord.class);
            when(sleep.getSleepRecordId()).thenReturn(1L);
            when(sleep.getRecordDate()).thenReturn(LocalDate.of(2026, 11, 29));
            when(sleep.getSleepAt()).thenReturn(LocalDateTime.of(2026, 11, 28, 23, 40));
            when(sleep.getWakeAt()).thenReturn(LocalDateTime.of(2026, 11, 29, 7, 30));
            when(sleep.getDurationMinutes()).thenReturn(470);
            return sleep;
        }
    }

    @Nested
    @DisplayName("메모리 - 큰 회원을 한 번에 올리지 않는다")
    class Streaming {

        private static final int RECORDS = 20_000;
        /** 복약 기록 한 줄은 120바이트를 넘는다 (한 줄 JSON 기준) */
        private static final int MIN_ROW_BYTES = 120;
        /** 생성기·문자 인코더 버퍼 (이만큼은 아직 out 에 안 갔을 수 있다) */
        private static final int BUFFERED = 16 * 1024;

        @Test
        @DisplayName("복약 기록 2만 건: 500건 조각 40번을 조각마다 트랜잭션 하나로 읽고, 다음 조각을 읽기 전에 앞 조각을 이미 내보냈다")
        void twentyThousandRecordsStreamSliceBySlice() throws IOException {
            CountingOutputStream out = new CountingOutputStream();
            List<Long> bytesWhenSliceRequested = new ArrayList<>();
            when(recordRepository.findForExportByMemberId(eq(MEMBER_ID), any())).thenAnswer(invocation -> {
                Pageable page = invocation.getArgument(1);
                bytesWhenSliceRequested.add(out.count);
                return syntheticSlice(page);
            });

            writer.write(writer.prepare(MEMBER_ID, NOW), JsonLayout.COMPACT, out);

            int slices = RECORDS / ExportJsonWriter.PAGE_SIZE;
            assertThat(bytesWhenSliceRequested).hasSize(slices);
            for (int k = 1; k < slices; k++) {
                assertThat(bytesWhenSliceRequested.get(k))
                        .as("조각 %d 을 읽을 때 앞 조각 %d개(%d건)는 이미 스트림으로 나갔다", k, k, k * ExportJsonWriter.PAGE_SIZE)
                        .isGreaterThan((long) k * ExportJsonWriter.PAGE_SIZE * MIN_ROW_BYTES - BUFFERED);
            }
            // 처음(회원·스케줄) 1 + 기록 40 + 일기·증상·수면 각 1 + 직접 입력 증상 1
            verify(transactionManager, times(1 + slices + 3 + 1)).getTransaction(any());
            assertThat(out.count).isGreaterThan((long) RECORDS * MIN_ROW_BYTES);
        }

        @Test
        @DisplayName("중간에 실패하면 JSON 을 닫아 주지 않는다 (받다 만 파일이 올바른 JSON 으로 보이지 않게)")
        void failureLeavesJsonUnterminated() {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            when(recordRepository.findForExportByMemberId(eq(MEMBER_ID), any())).thenAnswer(invocation -> {
                Pageable page = invocation.getArgument(1);
                if (page.getPageNumber() == 3) {
                    throw new IllegalStateException("DB 오류");
                }
                return syntheticSlice(page);
            });

            ExportJsonWriter.Head head = writer.prepare(MEMBER_ID, NOW);
            assertThatThrownBy(() -> writer.write(head, JsonLayout.PRETTY, out))
                    .isInstanceOf(IllegalStateException.class);
            assertThatThrownBy(() -> objectMapper.readTree(out.toByteArray()))
                    .as("끝나지 않은 JSON").isInstanceOf(IOException.class);
        }

        private SliceImpl<MedicationRecord> syntheticSlice(Pageable page) {
            List<MedicationRecord> slice = new ArrayList<>(page.getPageSize());
            for (int i = 0; i < page.getPageSize(); i++) {
                long id = page.getOffset() + i + 1;
                LocalDate date = LocalDate.of(2000, 1, 1).plusDays(id / 2);
                slice.add(record(id, id % 2 == 0 ? morning : lateNight, date, id % 3 != 0,
                        id % 3 != 0 ? date.atTime(9, 5) : null));
            }
            boolean hasNext = page.getOffset() + page.getPageSize() < RECORDS;
            return new SliceImpl<>(slice, page, hasNext);
        }
    }

    /** 쓴 바이트만 센다 (내용은 버림) */
    private static final class CountingOutputStream extends OutputStream {
        private long count;

        @Override
        public void write(int b) {
            count++;
        }

        @Override
        public void write(byte[] b, int off, int len) {
            count += len;
        }
    }
}

package com.Hamalog.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.Hamalog.config.TestClockConfig;
import com.Hamalog.domain.diary.MoodDiary;
import com.Hamalog.domain.diary.MoodType;
import com.Hamalog.domain.medication.DosePolicy;
import com.Hamalog.domain.medication.MedicationRecord;
import com.Hamalog.domain.medication.MedicationSchedule;
import com.Hamalog.domain.medication.MedicationTime;
import com.Hamalog.domain.member.Member;
import com.Hamalog.domain.notification.NotificationSettings;
import com.Hamalog.domain.sideEffect.SideEffect;
import com.Hamalog.domain.sideEffect.SideEffectRecord;
import com.Hamalog.domain.sideEffect.SideEffectSideEffectRecord;
import com.Hamalog.domain.sleep.SleepRecord;
import com.Hamalog.dto.export.ExportDataResponse;
import com.Hamalog.repository.diary.MoodDiaryRepository;
import com.Hamalog.repository.medication.MedicationRecordRepository;
import com.Hamalog.repository.medication.MedicationScheduleGroupRepository;
import com.Hamalog.repository.medication.MedicationScheduleMedicationScheduleGroupRepository;
import com.Hamalog.repository.medication.MedicationScheduleRepository;
import com.Hamalog.repository.member.MemberConsentRepository;
import com.Hamalog.repository.notification.NotificationSettingsRepository;
import com.Hamalog.repository.sideEffect.SideEffectRecordRepository;
import com.Hamalog.repository.sideEffect.SideEffectRepository;
import com.Hamalog.repository.sideEffect.SideEffectSideEffectRecordRepository;
import com.Hamalog.repository.sleep.SleepRecordRepository;
import com.Hamalog.service.medication.MedicationDoseReader;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.mock.http.MockHttpOutputMessage;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerAdapter;

/**
 * 골든 테스트: 스트리밍 내보내기가 예전(전부 메모리에 올리던) 구현과 바이트까지 같은 응답을 준다.
 *
 * <p>여러 달(약 4개월)치 기록 - 스케줄 4개(새벽 시각·지운 시각·끝낸 스케줄·쉼표와 수식 문자가 든 이름·이모지), 그룹, 복약 기록
 * 500건 넘게(조각 경계를 넘음, 회차 날짜를 모르는 예전 기록 포함), 마음 일기 세 종류(이모지·따옴표·줄바꿈), 증상 기록(직접 입력
 * 증상·연결 스케줄), 수면, 동의·알림 설정. 예전 구현은 {@link LegacyExportReference} (스트리밍 전 코드 그대로).
 * {@code scripts/verify-mysql-migrations.sh} 의 MySQL E2E 에서도 돈다.
 */
@DisplayName("E2E: 내보내기 골든 - 스트리밍 응답 = 예전 응답 (바이트 단위)")
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class ExportGoldenE2ETest extends RecordE2ESupport {

    private static final byte[] BOM = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};

    @Autowired private MedicationScheduleRepository scheduleRepository;
    @Autowired private MedicationRecordRepository recordRepository;
    @Autowired private MoodDiaryRepository moodDiaryRepository;
    @Autowired private SideEffectRecordRepository sideEffectRecordRepository;
    @Autowired private SideEffectSideEffectRecordRepository sideEffectItemRepository;
    @Autowired private SideEffectRepository sideEffectRepository;
    @Autowired private SleepRecordRepository sleepRecordRepository;
    @Autowired private MemberConsentRepository memberConsentRepository;
    @Autowired private NotificationSettingsRepository notificationSettingsRepository;
    @Autowired private MedicationScheduleGroupRepository groupRepository;
    @Autowired private MedicationScheduleMedicationScheduleGroupRepository groupLinkRepository;
    @Autowired private MedicationDoseReader medicationDoseReader;
    @Autowired private DosePolicy dosePolicy;
    @Autowired private Clock clock;
    /** 앱이 실제로 쓰는 HTTP 변환기 (Spring Boot 4 는 JSON 변환기를 빈으로 두지 않는다) */
    @Autowired private RequestMappingHandlerAdapter handlerAdapter;
    @Autowired private PlatformTransactionManager transactionManager;

    private LegacyExportReference legacy;
    private TransactionTemplate readOnly;
    private TransactionTemplate write;

    @BeforeEach
    void seedHistory() throws Exception {
        legacy = new LegacyExportReference(memberRepository, scheduleRepository, recordRepository, moodDiaryRepository,
                sideEffectRecordRepository, sideEffectItemRepository, sideEffectRepository, sleepRecordRepository,
                memberConsentRepository, notificationSettingsRepository, groupRepository, groupLinkRepository,
                medicationDoseReader, dosePolicy, objectMapper, clock);
        readOnly = new TransactionTemplate(transactionManager);
        readOnly.setReadOnly(true);
        write = new TransactionTemplate(transactionManager);

        loginAsTestMember();
        long pressure = createSchedule(TODAY.minusDays(120), 150, "혈압약");
        addTime(pressure, "08:00");
        addTime(pressure, "20:00");
        long sleeping = createSchedule(TODAY.minusDays(90), 120, "=수면제, \\\"저녁\\\"");
        addTime(sleeping, "01:00");
        long removedTime = addTime(sleeping, "22:30");
        long vitamin = createSchedule(TODAY.minusDays(60), 30, "비타민 D 😀");
        addTime(vitamin, "09:00");
        long supplement = createSchedule(TODAY.minusDays(70), 90, "유산균");
        addTime(supplement, "07:30");
        addTime(supplement, "12:30");
        addTime(supplement, "18:30");
        mockMvc.perform(delete("/medication-time/{id}", removedTime).header("Authorization", bearerToken()))
                .andExpect(status().is2xxSuccessful());
        mockMvc.perform(post("/medication-group").header("Authorization", bearerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("name", "병원 처방약",
                                "scheduleIds", List.of(pressure, sleeping)))))
                .andExpect(status().isCreated());
        mockMvc.perform(post("/side-effect/custom").header("Authorization", bearerToken())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"손톱 깨짐\"}"))
                .andExpect(status().isCreated());
        mockMvc.perform(post("/side-effect/custom").header("Authorization", bearerToken())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"=입마름\"}"))
                .andExpect(status().isCreated());

        write.executeWithoutResult(status -> seedRecords(vitamin));
    }

    private void seedRecords(long finishedScheduleId) {
        Member member = memberRepository.findById(testMember.getMemberId()).orElseThrow();
        List<MedicationRecord> records = new ArrayList<>();
        MedicationSchedule pressureSchedule = null;
        for (MedicationSchedule schedule : scheduleRepository.findAllWithTimesByMemberId(member.getMemberId())) {
            if (schedule.getMedicationScheduleId() == finishedScheduleId) {
                schedule.finish(TODAY.minusDays(40).atTime(21, 0));
            }
            if (schedule.getName().equals("혈압약")) {
                pressureSchedule = schedule;
            }
            for (MedicationTime time : schedule.getMedicationTimes()) {
                LocalDate end = schedule.getEndDate().isAfter(TODAY) ? TODAY : schedule.getEndDate();
                for (LocalDate date = schedule.getStartOfAd(); !date.isAfter(end); date = date.plusDays(1)) {
                    int day = date.getDayOfYear() + time.getMedicationTimeId().intValue();
                    if (day % 7 == 0) {
                        continue; // 기록 없음 (놓침)
                    }
                    LocalDateTime planned = DosePolicy.plannedAt(date, time.getTakeTime());
                    if (time.isDeletedAt(planned)) {
                        continue;
                    }
                    if (day % 5 == 0) {
                        records.add(new MedicationRecord(schedule, time, date, false, null));
                    } else {
                        // 대부분 제때, 가끔 3시간 늦게 (TAKEN_LATE)
                        LocalDateTime takenAt = planned.plusMinutes(day % 11 == 0 ? 180 : 10).plusSeconds(day % 60);
                        if (!takenAt.isAfter(TestClockConfig.NOW)) {
                            records.add(new MedicationRecord(schedule, time, date, true, takenAt));
                        }
                    }
                }
            }
        }
        // 회차 날짜를 모르는 아주 예전 기록 (상태 null)
        MedicationTime firstTime = pressureSchedule.getMedicationTimes().get(0);
        records.add(new MedicationRecord(pressureSchedule, firstTime, null, true, TODAY.minusDays(200).atTime(8, 5)));
        recordRepository.saveAll(records);
        assertThat(records).as("복약 기록이 조각(500건) 경계를 넘는다").hasSizeGreaterThan(500);

        List<MoodDiary> diaries = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            LocalDate date = TODAY.minusDays(110).plusDays(i);
            MoodType mood = MoodType.values()[i % MoodType.values().length];
            diaries.add(switch (i % 3) {
                case 0 -> MoodDiary.createFreeFormType(member, date, mood, "오늘 기분 😊\n\"좋음\", 약은 =잘 먹음 " + i);
                case 1 -> MoodDiary.createTemplateType(member, date, mood, "답 " + i, null, "세 번째\t답", "🙂");
                default -> MoodDiary.createMoodOnlyType(member, date, mood);
            });
        }
        moodDiaryRepository.saveAll(diaries);

        List<SideEffect> customs = sideEffectRepository.findByMember_MemberIdOrderByCreatedAtDesc(member.getMemberId());
        SideEffect headache = sideEffectRepository.findByCodeIn(List.of("HEADACHE")).get(0);
        SideEffect dizziness = sideEffectRepository.findByCodeIn(List.of("DIZZINESS")).get(0);
        for (int i = 0; i < 40; i++) {
            SideEffectRecord symptom = sideEffectRecordRepository.save(SideEffectRecord.builder()
                    .member(member)
                    .linkedMedicationSchedule(i % 4 == 0 ? pressureSchedule : null)
                    .createdAt(TODAY.minusDays(100).atTime(9, 0).plusDays(i * 2L).plusMinutes(i))
                    .build());
            List<SideEffect> items = i % 3 == 0 ? List.of(headache, customs.get(i % customs.size()))
                    : i % 3 == 1 ? List.of(dizziness) : List.of();
            int degree = 1;
            for (SideEffect item : items) {
                sideEffectItemRepository.save(SideEffectSideEffectRecord.builder()
                        .sideEffectRecordId(symptom.getSideEffectRecordId())
                        .sideEffectId(item.getSideEffectId())
                        .sideEffectRecord(symptom)
                        .sideEffect(item)
                        .degree(degree++ + i % 3)
                        .build());
            }
        }

        List<SleepRecord> sleeps = new ArrayList<>();
        for (int i = 0; i < 90; i++) {
            LocalDateTime sleepAt = TODAY.minusDays(90).plusDays(i).atTime(23, 10).plusMinutes(i % 50);
            sleeps.add(new SleepRecord(member, sleepAt, sleepAt.plusHours(7).plusMinutes(i % 40), i % 4 == 0 ? null : i % 2 == 0));
        }
        sleepRecordRepository.saveAll(sleeps);

        if (notificationSettingsRepository.findByMember_MemberId(member.getMemberId()).isEmpty()) {
            notificationSettingsRepository.save(new NotificationSettings(member));
        }
    }

    @Test
    @DisplayName("GET /export/my-data = 예전 JSON 변환기 출력 (한 줄 JSON, 바이트 동일)")
    void compactJsonIsByteIdentical() throws Exception {
        MockHttpOutputMessage expected = new MockHttpOutputMessage();
        jsonConverter().write(legacyData(), MediaType.APPLICATION_JSON, expected);

        MockHttpServletResponse actual = export(get("/export/my-data"));

        assertThat(actual.getContentType()).isEqualTo(MediaType.APPLICATION_JSON_VALUE);
        assertSameBytes(actual.getContentAsByteArray(), expected.getBodyAsBytes());
        // 운영(Jackson 2 UTF-8 생성기)과 같게 이모지(BMP 밖 문자)는 \\uD83D\\uDE00 처럼 이스케이프한다.
        // 위 비교는 같은 버전의 Jackson 끼리라 Jackson 을 바꿔도 통과하므로 바이트 모양을 따로 고정한다
        String compact = new String(actual.getContentAsByteArray(), StandardCharsets.UTF_8);
        assertThat(compact).contains("비타민 D \\uD83D\\uDE00").contains("\\uD83D\\uDE42");
        assertThat(compact.codePoints().filter(cp -> cp > 0xFFFF).count()).as("이스케이프하지 않은 이모지").isZero();
        assertThat(objectMapper.readTree(actual.getContentAsByteArray()).get("medicationRecords").size())
                .isGreaterThan(500);
    }

    @Test
    @DisplayName("GET /export/my-data/download = 예전 들여쓴 JSON 파일 (바이트 동일), 같은 파일 이름")
    void prettyJsonFileIsByteIdentical() throws Exception {
        byte[] expected = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(legacyData())
                .getBytes(StandardCharsets.UTF_8);

        MockHttpServletResponse actual = export(get("/export/my-data/download"));

        assertThat(actual.getContentType()).isEqualTo(MediaType.APPLICATION_JSON_VALUE);
        assertThat(actual.getHeader("Content-Disposition"))
                .isEqualTo("attachment; filename=\"hamalog-all-records_" + TODAY + ".json\"");
        assertSameBytes(actual.getContentAsByteArray(), expected);
        // 들여쓴 파일은 예전처럼 문자 기반 생성기 - 이모지를 그대로 쓴다
        String pretty = new String(actual.getContentAsByteArray(), StandardCharsets.UTF_8);
        assertThat(pretty).contains("비타민 D 😀").doesNotContain("\\uD83D");
    }

    @Test
    @DisplayName("GET /export/medication-records = 예전 CSV (BOM·머리글·수식 이스케이프·순서, 바이트 동일) - 4개월·1년·미래 끝 날")
    void csvIsByteIdentical() throws Exception {
        for (LocalDate[] range : List.of(
                new LocalDate[]{TODAY.minusDays(120), TODAY},
                new LocalDate[]{TODAY.minusDays(365), TODAY},
                new LocalDate[]{TODAY.minusDays(30), TODAY.plusDays(20)},
                new LocalDate[]{TODAY.plusDays(1), TODAY.plusDays(5)})) {
            String legacyCsv = readOnly.execute(status ->
                    legacy.exportMedicationRecordsAsCsv(testMember.getMemberId(), range[0], range[1]));
            byte[] expected = withBom(legacyCsv.getBytes(StandardCharsets.UTF_8));

            MockHttpServletResponse actual = export(get("/export/medication-records")
                    .param("startDate", range[0].toString()).param("endDate", range[1].toString()));

            assertThat(actual.getContentType()).isEqualTo("text/csv;charset=UTF-8");
            assertThat(actual.getHeader("Content-Disposition")).isEqualTo(
                    "attachment; filename=\"hamalog-medication-records_" + range[0] + "_" + range[1] + ".csv\"");
            assertSameBytes(actual.getContentAsByteArray(), expected);
        }
        String fourMonths = exportCsv(TODAY.minusDays(120), TODAY);
        assertThat(fourMonths.lines().count()).as("여러 달치 회차").isGreaterThan(500);
        assertThat(fourMonths).contains("\"'=수면제, \"\"저녁\"\"\"");
    }

    @SuppressWarnings("unchecked")
    private HttpMessageConverter<Object> jsonConverter() {
        return (HttpMessageConverter<Object>) handlerAdapter.getMessageConverters().stream()
                .filter(c -> c.canWrite(ExportDataResponse.class, MediaType.APPLICATION_JSON))
                .findFirst()
                .orElseThrow();
    }

    private ExportDataResponse legacyData() {
        return readOnly.execute(status -> legacy.exportAllData(testMember.getMemberId()));
    }

    private MockHttpServletResponse export(
            org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request) throws Exception {
        return completed(mockMvc.perform(request.header("Authorization", bearerToken())).andReturn())
                .andExpect(status().isOk())
                .andReturn().getResponse();
    }

    private static byte[] withBom(byte[] body) {
        byte[] bytes = new byte[BOM.length + body.length];
        System.arraycopy(BOM, 0, bytes, 0, BOM.length);
        System.arraycopy(body, 0, bytes, BOM.length, body.length);
        return bytes;
    }

    /** 바이트 비교 - 다르면 처음 다른 곳 앞뒤를 글자로 보여 준다 */
    private static void assertSameBytes(byte[] actual, byte[] expected) {
        int mismatch = java.util.Arrays.mismatch(actual, expected);
        if (mismatch >= 0) {
            int from = Math.max(0, mismatch - 80);
            String near = new String(actual, from, Math.min(actual.length, mismatch + 80) - from, StandardCharsets.UTF_8);
            String expectedNear = new String(expected, from, Math.min(expected.length, mismatch + 80) - from,
                    StandardCharsets.UTF_8);
            assertThat(near).as("바이트 %d 에서 다름 (길이 %d / 예전 %d)", mismatch, actual.length, expected.length)
                    .isEqualTo(expectedNear);
        }
        assertThat(actual).hasSize(expected.length).isEqualTo(expected);
    }
}

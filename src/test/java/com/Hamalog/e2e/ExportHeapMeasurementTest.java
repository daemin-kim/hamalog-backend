package com.Hamalog.e2e;

import static org.assertj.core.api.Assertions.assertThat;

import com.Hamalog.config.TestClockConfig;
import com.Hamalog.domain.diary.MoodDiary;
import com.Hamalog.domain.diary.MoodType;
import com.Hamalog.domain.medication.AlarmType;
import com.Hamalog.domain.medication.DosePolicy;
import com.Hamalog.domain.medication.MedicationDose;
import com.Hamalog.domain.medication.MedicationSchedule;
import com.Hamalog.domain.medication.MedicationTime;
import com.Hamalog.domain.member.Member;
import com.Hamalog.domain.sideEffect.SideEffectRecord;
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
import com.Hamalog.service.export.ExportCsvWriter;
import com.Hamalog.service.export.ExportJsonWriter;
import com.Hamalog.service.export.JsonLayout;
import com.Hamalog.service.medication.MedicationDoseReader;
import java.io.OutputStream;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryMXBean;
import java.nio.charset.StandardCharsets;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 측정용 (평소 테스트에서는 건너뜀): 큰 회원(복약 기록 2만 건)을 예전 방식과 스트리밍으로 내보낼 때 힙에 남는(살아 있는) 크기.
 *
 * <p>{@code EXPORT_HEAP_MEASURE=true ./gradlew test --tests '*ExportHeapMeasurementTest' --no-daemon} 로 돌리고 표준 출력의
 * {@code [EXPORT_HEAP]} 줄을 본다. 측정점마다 System.gc() 뒤 사용 중인 힙 - 기준선(같은 JVM·컨텍스트). 예전 방식은 응답 DTO 전체 +
 * 문자열 + 바이트 배열이 한꺼번에 살아 있고, 스트리밍은 조각(500건) 하나와 버퍼만 산다.
 */
@DisplayName("측정: 큰 회원 내보내기의 힙 사용 (예전 vs 스트리밍)")
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@EnabledIfEnvironmentVariable(named = "EXPORT_HEAP_MEASURE", matches = "true")
class ExportHeapMeasurementTest extends BaseE2ETest {

    private static final int SCHEDULES = 10;
    private static final int TIMES_PER_SCHEDULE = 5;
    private static final int DAYS = 400;
    private static final LocalDate TODAY = TestClockConfig.NOW.toLocalDate();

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
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private ExportJsonWriter jsonWriter;
    @Autowired private ExportCsvWriter csvWriter;

    private final MemoryMXBean memory = ManagementFactory.getMemoryMXBean();

    @Test
    @DisplayName("복약 기록 2만 건 + 일기·수면·증상 각 300건")
    void measure() throws Exception {
        Long memberId = testMember.getMemberId();
        int records = seed(memberId);
        LegacyExportReference legacy = new LegacyExportReference(memberRepository, scheduleRepository, recordRepository,
                moodDiaryRepository, sideEffectRecordRepository, sideEffectItemRepository, sideEffectRepository,
                sleepRecordRepository, memberConsentRepository, notificationSettingsRepository, groupRepository,
                groupLinkRepository, medicationDoseReader, dosePolicy, objectMapper, clock);
        TransactionTemplate readOnly = new TransactionTemplate(transactionManager);
        readOnly.setReadOnly(true);
        LocalDateTime now = LocalDateTime.now(clock);

        // 워밍업 (클래스 로딩·JIT 를 측정에서 뺀다)
        readOnly.execute(status -> legacy.exportAllData(memberId));
        jsonWriter.write(jsonWriter.prepare(memberId, now), JsonLayout.PRETTY, OutputStream.nullOutputStream());

        // ===== 예전: DTO 전체 → 들여쓴 문자열 → UTF-8 바이트 (GET /export/my-data/download) =====
        long baseline = retained();
        long allocatedBefore = allocated();
        ExportDataResponse data = readOnly.execute(status -> legacy.exportAllData(memberId));
        long oldDto = retained() - baseline;
        String json = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(data);
        long oldDtoAndString = retained() - baseline;
        data = null;
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        long oldStringAndBytes = retained() - baseline;
        long oldAllocated = allocated() - allocatedBefore;
        int jsonBytes = bytes.length;
        assertThat(data).isNull();
        json = null;
        bytes = null;

        // ===== 스트리밍 =====
        baseline = retained();
        allocatedBefore = allocated();
        SamplingOutputStream out = new SamplingOutputStream(baseline, 256 * 1024);
        jsonWriter.write(jsonWriter.prepare(memberId, now), JsonLayout.PRETTY, out);
        long newAllocated = allocated() - allocatedBefore;
        assertThat(out.count).isEqualTo(jsonBytes);

        // ===== CSV 366일 (하루 회차 50개) =====
        LocalDate from = TODAY.minusDays(365);
        // 워밍업 (CSV 경로의 클래스 로딩·캐시)
        readOnly.execute(status -> legacy.exportMedicationRecordsAsCsv(memberId, from, TODAY));
        csvWriter.write(csvWriter.prepare(memberId, from, TODAY, now), OutputStream.nullOutputStream());
        baseline = retained();
        List<MedicationDose> doses = readOnly.execute(status -> medicationDoseReader.readDoses(memberId, from, TODAY, now));
        long oldCsvDoses = retained() - baseline;
        int doseCount = doses.size();
        doses = null;
        String csv = readOnly.execute(status -> legacy.exportMedicationRecordsAsCsv(memberId, from, TODAY));
        byte[] csvBytes = csv.getBytes(StandardCharsets.UTF_8);
        byte[] withBom = new byte[csvBytes.length + 3];
        System.arraycopy(csvBytes, 0, withBom, 3, csvBytes.length);
        long oldCsvStringAndBytes = retained() - baseline;
        int csvLength = withBom.length;
        assertThat(doses).isNull();
        csv = null;
        csvBytes = null;
        withBom = null;
        baseline = retained();
        SamplingOutputStream csvOut = new SamplingOutputStream(baseline, 64 * 1024);
        csvWriter.write(csvWriter.prepare(memberId, from, TODAY, now), csvOut);
        assertThat(csvOut.count).isEqualTo(csvLength);

        System.out.printf("[EXPORT_HEAP] 데이터: 복약 기록 %d건, 일기·수면·증상 각 300건 → 들여쓴 JSON %,d 바이트%n", records, jsonBytes);
        System.out.printf("[EXPORT_HEAP] JSON 예전: DTO %s, DTO+문자열 %s, 문자열+바이트 %s (최대 %s), 할당 %s%n",
                mb(oldDto), mb(oldDtoAndString), mb(oldStringAndBytes), mb(Math.max(oldDtoAndString, oldStringAndBytes)),
                mb(oldAllocated));
        System.out.printf("[EXPORT_HEAP] JSON 스트리밍: 쓰는 동안 최대 %s (측정 %d번), 할당 %s%n",
                mb(out.maxRetained), out.samples, mb(newAllocated));
        System.out.printf("[EXPORT_HEAP] CSV 366일(회차 %,d개, %,d 바이트) 예전: 회차 목록 %s, 문자열+바이트 %s / 스트리밍: 최대 %s (측정 %d번)%n",
                doseCount, csvLength, mb(oldCsvDoses), mb(oldCsvStringAndBytes), mb(csvOut.maxRetained), csvOut.samples);
        assertThat(out.maxRetained).isLessThan(Math.max(oldDtoAndString, oldStringAndBytes));
    }

    /** 복약 기록 = 스케줄 10개 × 시각 5개 × 400일 = 2만 건 (JDBC 일괄 저장) */
    private int seed(Long memberId) {
        TransactionTemplate write = new TransactionTemplate(transactionManager);
        LocalDate start = TODAY.minusDays(DAYS - 1);
        List<long[]> times = write.execute(status -> {
            Member member = memberRepository.findById(memberId).orElseThrow();
            List<long[]> ids = new ArrayList<>();
            for (int s = 0; s < SCHEDULES; s++) {
                MedicationSchedule schedule = scheduleRepository.save(new MedicationSchedule(member, "약 " + s, "병원",
                        null, null, start, DAYS + 30, TIMES_PER_SCHEDULE, AlarmType.SOUND));
                for (int t = 0; t < TIMES_PER_SCHEDULE; t++) {
                    schedule.addMedicationTime(LocalTime.of(7 + t * 3, 0));
                }
                scheduleRepository.saveAndFlush(schedule);
                for (MedicationTime time : schedule.getMedicationTimes()) {
                    ids.add(new long[]{schedule.getMedicationScheduleId(), time.getMedicationTimeId(),
                            time.getTakeTime().getHour()});
                }
            }
            List<MoodDiary> diaries = new ArrayList<>();
            List<SleepRecord> sleeps = new ArrayList<>();
            for (int i = 0; i < 300; i++) {
                LocalDate date = TODAY.minusDays(299 - i);
                diaries.add(MoodDiary.createFreeFormType(member, date, MoodType.values()[i % MoodType.values().length],
                        "오늘 하루 기록 " + i + " - 약 먹고 산책, 기분은 그럭저럭 😊"));
                LocalDateTime sleepAt = date.minusDays(1).atTime(23, 30);
                sleeps.add(new SleepRecord(member, sleepAt, sleepAt.plusHours(7), i % 2 == 0));
                sideEffectRecordRepository.save(SideEffectRecord.builder().member(member)
                        .createdAt(date.atTime(10, 0)).build());
            }
            moodDiaryRepository.saveAll(diaries);
            sleepRecordRepository.saveAll(sleeps);
            return ids;
        });
        jdbc.update("UPDATE medication_schedule SET created_at = ? WHERE member_id = ?",
                Timestamp.valueOf(start.minusDays(1).atStartOfDay()), memberId);
        jdbc.update("UPDATE medication_time SET created_at = ?, effective_from = NULL WHERE medication_schedule_id IN "
                + "(SELECT medication_schedule_id FROM medication_schedule WHERE member_id = ?)",
                Timestamp.valueOf(start.minusDays(1).atStartOfDay()), memberId);
        List<Object[]> rows = new ArrayList<>();
        for (long[] time : times) {
            for (int d = 0; d < DAYS; d++) {
                LocalDate date = start.plusDays(d);
                boolean taken = (d + time[1]) % 6 != 0;
                rows.add(new Object[]{time[0], time[1], Date.valueOf(date), taken,
                        taken ? Timestamp.valueOf(date.atTime((int) time[2], 5)) : null});
            }
        }
        jdbc.batchUpdate("INSERT INTO medication_record (medication_schedule_id, medication_time_id, scheduled_date, "
                + "is_take_medication, real_take_time, version) VALUES (?, ?, ?, ?, ?, 0)", rows);
        return rows.size();
    }

    private long retained() throws InterruptedException {
        for (int i = 0; i < 3; i++) {
            System.gc();
            Thread.sleep(20);
        }
        return memory.getHeapMemoryUsage().getUsed();
    }

    private static long allocated() {
        return ((com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean()).getCurrentThreadAllocatedBytes();
    }

    private static String mb(long bytes) {
        return bytes < 1024 * 1024 ? String.format("%dKB", bytes / 1024) : String.format("%.1fMB", bytes / 1024.0 / 1024.0);
    }

    /** 쓴 바이트를 세고, every 바이트마다 GC 뒤 살아 있는 힙을 잰다 (내용은 버림) */
    private final class SamplingOutputStream extends OutputStream {
        private final long baseline;
        private final long every;
        private long count;
        private long nextSample;
        private long maxRetained = Long.MIN_VALUE;
        private int samples;

        private SamplingOutputStream(long baseline, long every) {
            this.baseline = baseline;
            this.every = every;
            this.nextSample = every;
        }

        @Override
        public void write(int b) {
            write(new byte[]{(byte) b}, 0, 1);
        }

        @Override
        public void write(byte[] b, int off, int len) {
            count += len;
            if (count >= nextSample) {
                nextSample += every;
                try {
                    maxRetained = Math.max(maxRetained, retained() - baseline);
                    samples++;
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        }
    }
}

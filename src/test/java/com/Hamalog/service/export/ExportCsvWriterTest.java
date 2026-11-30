package com.Hamalog.service.export;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.Hamalog.domain.medication.AlarmType;
import com.Hamalog.domain.medication.DosePolicy;
import com.Hamalog.domain.medication.MedicationRecord;
import com.Hamalog.domain.medication.MedicationSchedule;
import com.Hamalog.domain.medication.MedicationTime;
import com.Hamalog.domain.member.Member;
import com.Hamalog.repository.medication.MedicationRecordRepository;
import com.Hamalog.repository.medication.MedicationScheduleRepository;
import com.Hamalog.service.common.TransactionRunner;
import com.Hamalog.service.medication.MedicationDoseReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * 진료용 CSV 스트리밍 - 현재 시각 2026-11-29 12:00
 */
@DisplayName("ExportCsvWriter 테스트")
class ExportCsvWriterTest {

    private static final Long MEMBER_ID = 1L;
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 29, 12, 0);

    private final MedicationScheduleRepository scheduleRepository = mock(MedicationScheduleRepository.class);
    private final MedicationRecordRepository recordRepository = mock(MedicationRecordRepository.class);
    private final PlatformTransactionManager transactionManager = mock(PlatformTransactionManager.class);
    private ExportCsvWriter writer;
    private MedicationSchedule schedule;
    private MedicationTime morning;
    private MedicationTime lateNight;

    @BeforeEach
    void setUp() {
        writer = new ExportCsvWriter(
                new MedicationDoseReader(scheduleRepository, recordRepository, DosePolicy.defaultPolicy()),
                new TransactionRunner(transactionManager));
        Member member = Member.builder().loginId("me@hamalog.com").password("x").name("하마").nickName("하마씨")
                .phoneNumber("01012345678").birth(LocalDate.of(1990, 1, 1)).build();
        ReflectionTestUtils.setField(member, "memberId", MEMBER_ID);
        schedule = new MedicationSchedule(member, "수면제, 저녁", null, null, null, LocalDate.of(2026, 11, 20), 30, 2,
                AlarmType.SOUND);
        ReflectionTestUtils.setField(schedule, "medicationScheduleId", 10L);
        morning = schedule.addMedicationTime(LocalTime.of(9, 0));
        ReflectionTestUtils.setField(morning, "medicationTimeId", 100L);
        lateNight = schedule.addMedicationTime(LocalTime.of(1, 0));
        ReflectionTestUtils.setField(lateNight, "medicationTimeId", 101L);
        when(scheduleRepository.findDoseTargetsWithTimesByMemberId(MEMBER_ID)).thenReturn(List.of(schedule));
        when(recordRepository.findByMemberIdAndScheduledDateBetween(eq(MEMBER_ID), any(), any())).thenReturn(List.of());
    }

    private MedicationRecord record(long id, MedicationTime time, LocalDate date, boolean taken, LocalDateTime takenAt) {
        MedicationRecord record = new MedicationRecord(schedule, time, date, taken, takenAt);
        ReflectionTestUtils.setField(record, "medicationRecordId", id);
        return record;
    }

    private String csv(LocalDate from, LocalDate to) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        writer.write(writer.prepare(MEMBER_ID, from, to, NOW), out);
        byte[] bytes = out.toByteArray();
        assertThat(bytes).startsWith(0xEF, 0xBB, 0xBF);
        return new String(bytes, 3, bytes.length - 3, StandardCharsets.UTF_8);
    }

    @Test
    @DisplayName("BOM + 머리글, 회차 날짜(04:00 기준) 기준, 안 먹음·놓침 포함, 날짜·예정 시각 순, 아직 안 온 회차 제외")
    void dosesByLogicalDate() throws IOException {
        // 11-27 새벽 1시 회차(= 11-28 01:10 에 먹음)는 실제 복용 날짜(11-28)가 아니라 회차 날짜 11-27 로
        MedicationRecord lateNightTaken = record(1L, lateNight, LocalDate.of(2026, 11, 27), true,
                LocalDateTime.of(2026, 11, 28, 1, 10));
        MedicationRecord morningSkipped = record(2L, morning, LocalDate.of(2026, 11, 28), false, null);
        when(recordRepository.findByMemberIdAndScheduledDateBetween(MEMBER_ID, LocalDate.of(2026, 11, 27),
                LocalDate.of(2026, 11, 29))).thenReturn(List.of(lateNightTaken, morningSkipped));

        String csv = csv(LocalDate.of(2026, 11, 27), LocalDate.of(2026, 12, 31));

        assertThat(csv.split("\n")).containsExactly(
                "날짜,예정 시각,약 이름,상태,복용 시각",
                "2026-11-27,09:00,\"수면제, 저녁\",놓침,",
                "2026-11-27,01:00,\"수면제, 저녁\",복용,2026-11-28 01:10:00",
                "2026-11-28,09:00,\"수면제, 저녁\",안 먹음,",
                "2026-11-28,01:00,\"수면제, 저녁\",놓침,",
                "2026-11-29,09:00,\"수면제, 저녁\",놓침,");
    }

    @Test
    @DisplayName("미래 기간이면 머리글만 (DB 를 읽지 않음), 스케줄이 없으면 머리글만")
    void headerOnly() throws IOException {
        assertThat(csv(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31))).isEqualTo(ExportCsvWriter.CSV_HEADER);
        verify(scheduleRepository, never()).findDoseTargetsWithTimesByMemberId(any());

        when(scheduleRepository.findDoseTargetsWithTimesByMemberId(MEMBER_ID)).thenReturn(List.of());
        assertThat(csv(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 29))).isEqualTo(ExportCsvWriter.CSV_HEADER);
        verify(recordRepository, never()).findByMemberIdAndScheduledDateBetween(any(), any(), any());
    }

    @Test
    @DisplayName("1년 기간은 며칠씩 끊어 읽는다 - 하루 회차 2개면 31일씩 (366일 → 12번), 구간마다 트랜잭션 하나")
    void longRangeIsReadInChunks() throws IOException {
        ReflectionTestUtils.setField(schedule, "startOfAd", LocalDate.of(2025, 11, 1));
        ReflectionTestUtils.setField(schedule, "prescriptionDays", 400);
        LocalDate from = LocalDate.of(2025, 11, 29);

        String csv = csv(from, LocalDate.of(2026, 11, 29));

        verify(recordRepository, times(12)).findByMemberIdAndScheduledDateBetween(eq(MEMBER_ID), any(), any());
        verify(recordRepository).findByMemberIdAndScheduledDateBetween(MEMBER_ID, from, from.plusDays(30));
        verify(recordRepository).findByMemberIdAndScheduledDateBetween(MEMBER_ID, from.plusDays(341),
                LocalDate.of(2026, 11, 29));
        verify(transactionManager, times(1 + 12)).getTransaction(any());
        // 366일 × 2회 - 오늘 01:00 회차(내일 새벽)는 아직 안 옴
        assertThat(csv.lines().count() - 1).isEqualTo(366 * 2 - 1);
        assertThat(csv.lines().skip(1).map(line -> line.substring(0, 10)).toList()).isSorted();
    }

    @Test
    @DisplayName("구간 일수: 하루 회차가 많을수록 짧게 (1 ~ 31일)")
    void chunkDays() {
        assertThat(ExportCsvWriter.chunkDays(List.of(schedule))).isEqualTo(31);
        for (int i = 0; i < 198; i++) {
            schedule.addMedicationTime(LocalTime.of(i % 24, i % 60));
        }
        assertThat(ExportCsvWriter.chunkDays(List.of(schedule))).isEqualTo(10);
        for (int i = 0; i < 2000; i++) {
            schedule.addMedicationTime(LocalTime.of(i % 24, i % 60));
        }
        assertThat(ExportCsvWriter.chunkDays(List.of(schedule))).isEqualTo(1);
        assertThat(ExportCsvWriter.chunkDays(List.of())).isEqualTo(31);
    }
}

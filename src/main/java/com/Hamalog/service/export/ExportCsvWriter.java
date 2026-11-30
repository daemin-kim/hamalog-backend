package com.Hamalog.service.export;

import com.Hamalog.domain.medication.DosePolicy;
import com.Hamalog.domain.medication.DoseStatus;
import com.Hamalog.domain.medication.MedicationDose;
import com.Hamalog.domain.medication.MedicationRecord;
import com.Hamalog.domain.medication.MedicationSchedule;
import com.Hamalog.service.common.TransactionRunner;
import com.Hamalog.service.medication.MedicationDoseReader;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 진료용 복약 CSV 를 스트림에 바로 쓴다 (UTF-8 BOM + 머리글 + 회차 한 줄씩).
 *
 * <p>기간 안의 <b>회차</b>를 회차 날짜(04:00 기준 논리적 날짜)·예정 시각 순으로 - 먹음·늦게 먹음·안 먹음·놓침 모두.
 * 예전에는 기간 전체(최대 366일)의 회차를 한 목록으로 펼쳐 정렬한 뒤 문자열 하나로 만들었다. 지금은 며칠씩 끊어
 * (하루 회차 수에 맞춰 회차 {@value #DOSES_PER_CHUNK}개 안팎, 최대 {@value #MAX_DAYS_PER_CHUNK}일) 기록을 읽고 펼쳐 바로 쓴다.
 * 정렬 기준이 날짜가 먼저라 날짜 구간을 이어 붙인 순서가 예전 전체 정렬과 같다.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class ExportCsvWriter {

    static final String CSV_HEADER = "날짜,예정 시각,약 이름,상태,복용 시각\n";
    /** Excel 이 한글 CSV 를 UTF-8 로 읽게 */
    static final char BOM = '﻿';
    /** 구간 하나에서 펼칠 회차 수 목표 */
    static final int DOSES_PER_CHUNK = 2000;
    static final int MAX_DAYS_PER_CHUNK = 31;
    private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");

    private final MedicationDoseReader medicationDoseReader;
    private final TransactionRunner transactions;

    /**
     * 기간과 스케줄·복용 시각(회원당 최대 200개 × 20개, 크기가 정해진 부분)을 정한다. 요청 스레드에서 응답을 보내기 전에 불러
     * DB 장애가 표준 에러 응답이 되게 한다. 기간 검증은 {@link ExportService} 가 먼저 한다.
     *
     * @param now 내보내기 시각 (오늘·회차 상태 기준) - 오늘보다 뒤 날짜는 뺀다
     */
    public Plan prepare(Long memberId, LocalDate startDate, LocalDate endDate, LocalDateTime now) {
        LocalDate today = DosePolicy.logicalDateOf(now);
        LocalDate to = endDate.isAfter(today) ? today : endDate;
        List<MedicationSchedule> schedules = startDate.isAfter(to) ? List.of()
                : transactions.read(() -> medicationDoseReader.findActiveSchedules(memberId));
        return new Plan(memberId, startDate, to, now, schedules);
    }

    /**
     * {@link #prepare} 로 정한 기간의 회차를 out 에 쓴다 (out 은 닫지 않는다). 아직 오지 않은 회차와 기록하지 않은 등록 전
     * 회차(D44)는 뺀다. 기록은 구간마다 읽는다.
     */
    public void write(Plan plan, OutputStream out) throws IOException {
        Writer csv = new OutputStreamWriter(out, StandardCharsets.UTF_8);
        csv.write(BOM);
        csv.write(CSV_HEADER);
        long rows = 0;
        int chunkDays = chunkDays(plan.schedules());
        for (LocalDate from = plan.from(); !plan.schedules().isEmpty() && !from.isAfter(plan.to()); ) {
            LocalDate chunkFrom = from;
            LocalDate chunkTo = earliest(from.plusDays(chunkDays - 1L), plan.to());
            List<MedicationDose> doses = transactions.read(() -> medicationDoseReader.readDoses(
                    plan.memberId(), plan.schedules(), chunkFrom, chunkTo, plan.now()));
            for (MedicationDose dose : doses) {
                rows += writeRow(csv, dose) ? 1 : 0;
            }
            from = chunkTo.plusDays(1);
        }
        csv.flush();
        log.info("복약 기록 CSV 내보내기 완료 - memberId: {}, rows: {}", plan.memberId(), rows);
    }

    /** 쓸 기간 [from, to] (to 는 오늘까지로 줄인 끝 날)과 회차 대상 스케줄 (복용 시각까지 읽어 둠) */
    public record Plan(Long memberId, LocalDate from, LocalDate to, LocalDateTime now, List<MedicationSchedule> schedules) {
    }

    /** 하루 회차 수(삭제된 시각 포함, 넉넉히)로 구간 일수를 정한다 - 1 ~ 31일 */
    static int chunkDays(List<MedicationSchedule> schedules) {
        int timesPerDay = schedules.stream()
                .filter(MedicationSchedule::isDoseTarget)
                .mapToInt(s -> s.getMedicationTimes().size())
                .sum();
        return Math.max(1, Math.min(MAX_DAYS_PER_CHUNK, DOSES_PER_CHUNK / Math.max(1, timesPerDay)));
    }

    private static boolean writeRow(Writer csv, MedicationDose dose) throws IOException {
        String status = csvStatus(dose.status());
        if (status == null) {
            return false;
        }
        MedicationRecord record = dose.record();
        String takenAt = record != null && record.isTaken() && record.getRealTakeTime() != null
                ? record.getRealTakeTime().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME).replace('T', ' ')
                : "";
        csv.append(dose.date().toString()).append(',')
                .append(dose.time().getTakeTime().format(HH_MM)).append(',')
                .append(escapeCsv(dose.schedule().getName())).append(',')
                .append(status).append(',')
                .append(takenAt).append('\n');
        return true;
    }

    /** CSV 상태 (null 이면 그 회차는 내보내지 않음) */
    private static String csvStatus(DoseStatus status) {
        return switch (status) {
            case TAKEN -> "복용";
            case TAKEN_LATE -> "늦게 복용";
            case SKIPPED -> "안 먹음";
            case MISSED -> "놓침";
            case DUE -> "기록 전";
            case UPCOMING, BEFORE_REGISTRATION -> null;
        };
    }

    /**
     * CSV 셀 값. 사용자가 입력한 값(약 이름 등)이 = + - @ 탭 CR 로 시작하면 앞에 ' 를 붙여 스프레드시트가 수식으로
     * 실행하지 않게 한다 (CSV/수식 주입, OWASP). 쉼표·따옴표·줄바꿈이 있으면 따옴표로 감싼다.
     */
    static String escapeCsv(String value) {
        if (value == null) {
            return "";
        }
        String cell = value;
        if (!cell.isEmpty() && "=+-@\t\r".indexOf(cell.charAt(0)) >= 0) {
            cell = "'" + cell;
        }
        if (cell.contains(",") || cell.contains("\"") || cell.contains("\n") || cell.contains("\r")) {
            return "\"" + cell.replace("\"", "\"\"") + "\"";
        }
        return cell;
    }

    private static LocalDate earliest(LocalDate a, LocalDate b) {
        return a.isBefore(b) ? a : b;
    }
}

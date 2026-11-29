package com.Hamalog.service.home;

import com.Hamalog.domain.activity.LogicalDateRange;
import com.Hamalog.domain.activity.RecordDates;
import com.Hamalog.domain.activity.RecordStreak;
import com.Hamalog.domain.medication.DosePolicy;
import com.Hamalog.domain.medication.DoseTally;
import com.Hamalog.domain.medication.MedicationDose;
import com.Hamalog.dto.home.response.HomeCalendarResponse;
import com.Hamalog.dto.home.response.HomeCalendarResponse.CalendarDay;
import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.service.medication.MedicationDoseReader;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 홈 캘린더 서비스 (G19 날짜별 요약 + G20 연속 기록일)
 *
 * 조회 수: 스케줄 1 + 복약 기록 1 (회차 계산) + 기록 날짜 4 (캘린더 구간과 연속일 구간을 한 번에).
 * 연속이 최근 90일을 넘을 때만 180일 단위로 날짜 조회가 늘어나고, 최근 90일에 기록이 하나도 없을 때만
 * 전체 기록 존재 여부를 따로 확인한다.
 */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
@Slf4j
public class HomeCalendarService {

    /** 한 번에 조회할 수 있는 최대 일수 (월간 달력 6주 = 42일을 넉넉히 덮음) */
    public static final int MAX_CALENDAR_DAYS = 62;

    /** 연속일 계산을 위해 처음 읽는 최근 일수 (오늘 포함) */
    static final int STREAK_WINDOW_DAYS = 90;

    /** 연속이 읽어 둔 구간 끝까지 이어질 때 더 읽는 일수 */
    static final int STREAK_EXTEND_DAYS = 180;

    private final MedicationDoseReader medicationDoseReader;
    private final RecordDateReader recordDateReader;
    private final Clock clock;

    /**
     * 홈 캘린더 조회
     *
     * @param memberId 인증된 회원 ID
     * @param from     시작 날짜 (포함)
     * @param to       끝 날짜 (포함, from 부터 최대 62일)
     * @throws CustomException INVALID_QUERY_RANGE(400) - from > to 이거나 62일 초과
     */
    public HomeCalendarResponse getCalendar(Long memberId, LocalDate from, LocalDate to) {
        LogicalDateRange range = validateRange(from, to);
        LocalDateTime now = LocalDateTime.now(clock);
        LocalDate today = DosePolicy.logicalDateOf(now);
        log.debug("홈 캘린더 조회 - memberId: {}, range: {} ~ {}, today: {}", memberId, from, to, today);

        // 캘린더 구간과 연속일 구간(최근 90일)의 기록 날짜를 한 번에 읽는다
        LogicalDateRange loaded = range.span(LogicalDateRange.endingAt(today, STREAK_WINDOW_DAYS));
        RecordDates recordDates = recordDateReader.read(memberId, loaded);

        Map<LocalDate, List<MedicationDose>> dosesByDate = medicationDoseReader
                .readDoses(memberId, from, to, now).stream()
                .collect(Collectors.groupingBy(MedicationDose::date));

        List<CalendarDay> days = range.dates().stream()
                .map(date -> new CalendarDay(
                        date,
                        doseRate(dosesByDate.get(date)),
                        recordDates.symptomDates().contains(date),
                        recordDates.sleepDates().contains(date),
                        recordDates.diaryDates().contains(date),
                        date.isAfter(today)))
                .toList();

        int streakDays = RecordStreak.count(
                today,
                loaded,
                recordDates.all(),
                older -> recordDateReader.readAll(memberId, older),
                STREAK_EXTEND_DAYS);
        boolean hasAnyRecord = !recordDates.isEmpty() || recordDateReader.hasAnyRecord(memberId);

        return new HomeCalendarResponse(from, to, today, streakDays, hasAnyRecord, days);
    }

    /**
     * 그날 회차의 이행률 - 하루 회차 조회(summary.rate)와 같은 {@link DoseTally} 계산. 예정 회차가 없으면 null
     */
    static Double doseRate(List<MedicationDose> doses) {
        if (doses == null || doses.isEmpty()) {
            return null;
        }
        DoseTally tally = DoseTally.of(doses);
        // 기록하지 않은 등록 전 회차(D44)만 있는 날은 예정 회차가 없는 날과 같다
        return tally.scheduled() == 0 ? null : tally.rate();
    }

    private LogicalDateRange validateRange(LocalDate from, LocalDate to) {
        if (from == null || to == null || from.isAfter(to)
                || ChronoUnit.DAYS.between(from, to) + 1 > MAX_CALENDAR_DAYS) {
            throw new CustomException(ErrorCode.INVALID_QUERY_RANGE);
        }
        return LogicalDateRange.of(from, to);
    }
}

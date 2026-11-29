package com.Hamalog.service.home;

import static com.Hamalog.support.RecordTestFixtures.clockAt;
import static com.Hamalog.support.RecordTestFixtures.member;
import static com.Hamalog.support.RecordTestFixtures.schedule;
import static com.Hamalog.support.RecordTestFixtures.skipped;
import static com.Hamalog.support.RecordTestFixtures.taken;
import static com.Hamalog.support.RecordTestFixtures.time;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.Hamalog.domain.medication.DosePolicy;
import com.Hamalog.domain.medication.MedicationRecord;
import com.Hamalog.domain.medication.MedicationSchedule;
import com.Hamalog.domain.medication.MedicationTime;
import com.Hamalog.domain.member.Member;
import com.Hamalog.dto.home.response.HomeCalendarResponse;
import com.Hamalog.dto.home.response.HomeCalendarResponse.CalendarDay;
import com.Hamalog.dto.medication.response.DailyDoseResponse;
import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.repository.diary.MoodDiaryRepository;
import com.Hamalog.repository.medication.MedicationRecordRepository;
import com.Hamalog.repository.medication.MedicationScheduleRepository;
import com.Hamalog.repository.sideEffect.SideEffectRecordRepository;
import com.Hamalog.repository.sleep.SleepRecordRepository;
import com.Hamalog.service.medication.MedicationDoseQueryService;
import com.Hamalog.service.medication.MedicationDoseReader;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("홈 캘린더 서비스 테스트")
class HomeCalendarServiceTest {

    private static final Long MEMBER_ID = 1L;
    private static final LocalDate TODAY = LocalDate.of(2026, 11, 29);
    private static final LocalDateTime NOW = TODAY.atTime(12, 0);

    @Mock
    private MedicationScheduleRepository medicationScheduleRepository;

    @Mock
    private MedicationRecordRepository medicationRecordRepository;

    @Mock
    private SideEffectRecordRepository sideEffectRecordRepository;

    @Mock
    private SleepRecordRepository sleepRecordRepository;

    @Mock
    private MoodDiaryRepository moodDiaryRepository;

    private MedicationDoseReader doseReader;
    private MedicationSchedule bloodPressure;
    private MedicationTime morning;
    private MedicationTime evening;

    @BeforeEach
    void setUp() {
        doseReader = new MedicationDoseReader(
                medicationScheduleRepository, medicationRecordRepository, DosePolicy.defaultPolicy());
        Member member = member(MEMBER_ID);
        // 그저께 시작, 09:00 / 21:00
        bloodPressure = schedule(101L, member, "혈압약", TODAY.minusDays(2), 14);
        morning = time(bloodPressure, 11L, LocalTime.of(9, 0));
        evening = time(bloodPressure, 12L, LocalTime.of(21, 0));
    }

    private HomeCalendarService serviceAt(LocalDateTime now) {
        RecordDateReader recordDateReader = new RecordDateReader(
                medicationRecordRepository, sideEffectRecordRepository, sleepRecordRepository, moodDiaryRepository);
        return new HomeCalendarService(doseReader, recordDateReader, clockAt(now));
    }

    private void givenSchedules(List<MedicationSchedule> schedules) {
        when(medicationScheduleRepository.findDoseTargetsWithTimesByMemberId(MEMBER_ID)).thenReturn(schedules);
    }

    private void givenDoseRecords(List<MedicationRecord> records) {
        lenient().when(medicationRecordRepository.findByMemberIdAndScheduledDateBetween(eq(MEMBER_ID), any(), any()))
                .thenReturn(records);
    }

    /** 종류별 기록 날짜 (구간과 상관없이 같은 목록) */
    private void givenRecordDates(List<LocalDate> doseDates, List<LocalDateTime> symptomTimes,
                                  List<LocalDate> sleepDates, List<LocalDate> diaryDates) {
        when(medicationRecordRepository.findRecordedDatesByMemberId(eq(MEMBER_ID), any(), any())).thenReturn(doseDates);
        when(sideEffectRecordRepository.findCreatedAtsByMemberId(eq(MEMBER_ID), any(), any())).thenReturn(symptomTimes);
        when(sleepRecordRepository.findRecordDatesByMemberId(eq(MEMBER_ID), any(), any())).thenReturn(sleepDates);
        when(moodDiaryRepository.findDiaryDatesByMemberId(eq(MEMBER_ID), any(), any())).thenReturn(diaryDates);
    }

    private void givenNoRecordDates() {
        givenRecordDates(List.of(), List.of(), List.of(), List.of());
    }

    private static Map<LocalDate, CalendarDay> byDate(HomeCalendarResponse response) {
        return response.days().stream().collect(Collectors.toMap(CalendarDay::date, Function.identity()));
    }

    @Nested
    @DisplayName("날짜별 복약 이행률")
    class DoseRate {

        @Test
        @DisplayName("성공: 하루 회차 조회의 summary.rate 와 같고, 예정 회차가 없는 날은 null")
        void sameAsDailyDoseSummary() {
            // given: 어제 09:00 먹음 / 21:00 안 먹음, 오늘 09:00 먹음 (21:00 은 아직)
            givenSchedules(List.of(bloodPressure));
            givenDoseRecords(List.of(
                    taken(bloodPressure, morning, TODAY.minusDays(1)),
                    skipped(bloodPressure, evening, TODAY.minusDays(1)),
                    taken(bloodPressure, morning, TODAY)));
            givenRecordDates(List.of(TODAY.minusDays(1), TODAY), List.of(), List.of(), List.of());

            // when
            HomeCalendarResponse response = serviceAt(NOW).getCalendar(MEMBER_ID, TODAY.minusDays(6), TODAY.plusDays(1));

            // then
            Map<LocalDate, CalendarDay> days = byDate(response);
            assertThat(response.days()).hasSize(8);
            assertThat(days.get(TODAY.minusDays(3)).doseRate()).isNull(); // 시작 전
            assertThat(days.get(TODAY.minusDays(2)).doseRate()).isEqualTo(0.0); // 둘 다 기록 없음 → MISSED
            assertThat(days.get(TODAY.minusDays(1)).doseRate()).isEqualTo(50.0);
            assertThat(days.get(TODAY).doseRate()).isEqualTo(100.0); // 21:00 은 분모 제외
            assertThat(days.get(TODAY.plusDays(1)).isFuture()).isTrue();
            assertThat(days.get(TODAY).isFuture()).isFalse();

            // 같은 데이터로 GET /medication-doses 를 날짜마다 계산한 값과 같다
            when(medicationRecordRepository.findRecordedDosesByScheduleIds(anyCollection())).thenReturn(List.of());
            MedicationDoseQueryService doseQueryService = new MedicationDoseQueryService(doseReader,
                    org.mockito.Mockito.mock(com.Hamalog.service.medication.MedicationScheduleGroupService.class), clockAt(NOW));
            for (CalendarDay day : response.days()) {
                DailyDoseResponse daily = doseQueryService.getDailyDoses(MEMBER_ID, day.date());
                if (daily.summary().scheduled() == 0) {
                    assertThat(day.doseRate()).as(day.date().toString()).isNull();
                } else {
                    assertThat(day.doseRate()).as(day.date().toString()).isEqualTo(daily.summary().rate());
                }
            }
        }

        @Test
        @DisplayName("성공: 활성 스케줄이 없으면 모든 날이 null 이고 기록 조회를 하지 않는다")
        void nullWhenNoSchedules() {
            givenSchedules(List.of());
            givenNoRecordDates();
            when(medicationRecordRepository.existsByMedicationSchedule_Member_MemberId(MEMBER_ID)).thenReturn(false);

            HomeCalendarResponse response = serviceAt(NOW).getCalendar(MEMBER_ID, TODAY.minusDays(6), TODAY);

            assertThat(response.days()).extracting(CalendarDay::doseRate).containsOnlyNulls();
            verify(medicationRecordRepository, never()).findByMemberIdAndScheduledDateBetween(any(), any(), any());
        }
    }

    @Nested
    @DisplayName("기록 표시")
    class RecordFlags {

        @Test
        @DisplayName("성공: 증상 기록 시각 03:59 는 전날, 04:00 은 그날로 표시한다")
        void symptomLogicalDayBoundary() {
            givenSchedules(List.of());
            givenRecordDates(List.of(), List.of(TODAY.atTime(3, 59), TODAY.atTime(4, 0)), List.of(), List.of());

            HomeCalendarResponse response = serviceAt(NOW).getCalendar(MEMBER_ID, TODAY.minusDays(2), TODAY);

            Map<LocalDate, CalendarDay> days = byDate(response);
            assertThat(days.get(TODAY.minusDays(2)).hasSymptom()).isFalse();
            assertThat(days.get(TODAY.minusDays(1)).hasSymptom()).isTrue();
            assertThat(days.get(TODAY).hasSymptom()).isTrue();
        }

        @Test
        @DisplayName("성공: 수면은 기상 날짜, 일기는 일기 날짜로 표시한다")
        void sleepAndDiaryFlags() {
            givenSchedules(List.of());
            givenRecordDates(List.of(), List.of(), List.of(TODAY.minusDays(1)), List.of(TODAY));

            HomeCalendarResponse response = serviceAt(NOW).getCalendar(MEMBER_ID, TODAY.minusDays(1), TODAY);

            assertThat(response.days()).extracting(CalendarDay::hasSleep).containsExactly(true, false);
            assertThat(response.days()).extracting(CalendarDay::hasDiary).containsExactly(false, true);
        }

        @Test
        @DisplayName("성공: 기록 날짜는 종류별로 한 번씩만 조회한다 (캘린더 구간 + 최근 90일을 한 번에)")
        void readsRecordDatesOnce() {
            givenSchedules(List.of());
            givenNoRecordDates();
            when(medicationRecordRepository.existsByMedicationSchedule_Member_MemberId(MEMBER_ID)).thenReturn(false);
            when(sideEffectRecordRepository.existsByMember_MemberId(MEMBER_ID)).thenReturn(false);
            when(sleepRecordRepository.existsByMember_MemberId(MEMBER_ID)).thenReturn(false);
            when(moodDiaryRepository.existsByMember_MemberId(MEMBER_ID)).thenReturn(false);

            serviceAt(NOW).getCalendar(MEMBER_ID, TODAY.minusDays(6), TODAY.plusDays(3));

            LocalDate windowStart = TODAY.minusDays(HomeCalendarService.STREAK_WINDOW_DAYS - 1);
            verify(medicationRecordRepository, times(1))
                    .findRecordedDatesByMemberId(MEMBER_ID, windowStart, TODAY.plusDays(3));
            verify(sideEffectRecordRepository, times(1))
                    .findCreatedAtsByMemberId(MEMBER_ID, windowStart.atTime(4, 0), TODAY.plusDays(4).atTime(4, 0));
            verify(sleepRecordRepository, times(1))
                    .findRecordDatesByMemberId(MEMBER_ID, windowStart, TODAY.plusDays(3));
            verify(moodDiaryRepository, times(1))
                    .findDiaryDatesByMemberId(MEMBER_ID, windowStart, TODAY.plusDays(3));
        }
    }

    @Nested
    @DisplayName("연속 기록일")
    class Streak {

        @Test
        @DisplayName("성공: 종류가 달라도 기록한 날이면 이어지고, 빈 날에서 끊긴다")
        void streakAcrossKindsStopsAtGap() {
            // 오늘 일기, 어제 복약(SKIPPED 포함 기록), 그저께 수면, 3일 전 없음, 4일 전 증상
            givenSchedules(List.of());
            givenRecordDates(List.of(TODAY.minusDays(1)), List.of(TODAY.minusDays(4).atTime(10, 0)),
                    List.of(TODAY.minusDays(2)), List.of(TODAY));

            HomeCalendarResponse response = serviceAt(NOW).getCalendar(MEMBER_ID, TODAY.minusDays(6), TODAY);

            assertThat(response.streakDays()).isEqualTo(3);
            assertThat(response.hasAnyRecord()).isTrue();
            assertThat(response.today()).isEqualTo(TODAY);
        }

        @Test
        @DisplayName("성공: 오늘 기록이 아직 없으면 어제까지의 연속일")
        void streakFromYesterday() {
            givenSchedules(List.of());
            givenRecordDates(List.of(TODAY.minusDays(1), TODAY.minusDays(2)), List.of(), List.of(), List.of());

            HomeCalendarResponse response = serviceAt(NOW).getCalendar(MEMBER_ID, TODAY.minusDays(6), TODAY);

            assertThat(response.streakDays()).isEqualTo(2);
        }

        @Test
        @DisplayName("성공: 새벽 03:59 에는 전날이 오늘이고, 그 새벽의 증상 기록은 오늘 기록이다")
        void todayIsPreviousDateBeforeFourAm() {
            // 지금 11-30 03:59 → 오늘 = 11-29. 11-30 01:00 증상 기록 = 11-29 기록
            givenSchedules(List.of());
            givenRecordDates(List.of(), List.of(TODAY.plusDays(1).atTime(1, 0)), List.of(), List.of());

            HomeCalendarResponse response = serviceAt(TODAY.plusDays(1).atTime(3, 59))
                    .getCalendar(MEMBER_ID, TODAY.minusDays(6), TODAY.plusDays(1));

            Map<LocalDate, CalendarDay> days = byDate(response);
            assertThat(response.today()).isEqualTo(TODAY);
            assertThat(response.streakDays()).isEqualTo(1);
            assertThat(days.get(TODAY).hasSymptom()).isTrue();
            assertThat(days.get(TODAY.plusDays(1)).hasSymptom()).isFalse();
            assertThat(days.get(TODAY.plusDays(1)).isFuture()).isTrue();
        }

        @Test
        @DisplayName("성공: 최근 90일에 기록이 없지만 예전 기록이 있으면 연속 0 + hasAnyRecord true (복귀)")
        void returningMember() {
            givenSchedules(List.of());
            givenNoRecordDates();
            when(medicationRecordRepository.existsByMedicationSchedule_Member_MemberId(MEMBER_ID)).thenReturn(false);
            when(sideEffectRecordRepository.existsByMember_MemberId(MEMBER_ID)).thenReturn(true);

            HomeCalendarResponse response = serviceAt(NOW).getCalendar(MEMBER_ID, TODAY.minusDays(6), TODAY);

            assertThat(response.streakDays()).isZero();
            assertThat(response.hasAnyRecord()).isTrue();
        }

        @Test
        @DisplayName("성공: 기록이 하나도 없으면 hasAnyRecord false (첫 방문)")
        void firstVisit() {
            givenSchedules(List.of());
            givenNoRecordDates();
            when(medicationRecordRepository.existsByMedicationSchedule_Member_MemberId(MEMBER_ID)).thenReturn(false);
            when(sideEffectRecordRepository.existsByMember_MemberId(MEMBER_ID)).thenReturn(false);
            when(sleepRecordRepository.existsByMember_MemberId(MEMBER_ID)).thenReturn(false);
            when(moodDiaryRepository.existsByMember_MemberId(MEMBER_ID)).thenReturn(false);

            HomeCalendarResponse response = serviceAt(NOW).getCalendar(MEMBER_ID, TODAY.minusDays(6), TODAY);

            assertThat(response.streakDays()).isZero();
            assertThat(response.hasAnyRecord()).isFalse();
        }
    }

    @Nested
    @DisplayName("조회 구간 검증")
    class Validation {

        @Test
        @DisplayName("실패: from > to, 62일 초과는 INVALID_QUERY_RANGE")
        void invalidRange() {
            HomeCalendarService service = serviceAt(NOW);

            assertThatThrownBy(() -> service.getCalendar(MEMBER_ID, TODAY, TODAY.minusDays(1)))
                    .isInstanceOf(CustomException.class)
                    .hasFieldOrPropertyWithValue("errorCode", ErrorCode.INVALID_QUERY_RANGE);
            assertThatThrownBy(() -> service.getCalendar(MEMBER_ID, TODAY.minusDays(62), TODAY))
                    .isInstanceOf(CustomException.class)
                    .hasFieldOrPropertyWithValue("errorCode", ErrorCode.INVALID_QUERY_RANGE);
            assertThatThrownBy(() -> service.getCalendar(MEMBER_ID, null, TODAY))
                    .isInstanceOf(CustomException.class)
                    .hasFieldOrPropertyWithValue("errorCode", ErrorCode.INVALID_QUERY_RANGE);
        }

        @Test
        @DisplayName("성공: 62일까지는 조회된다")
        void maxRange() {
            givenSchedules(List.of());
            givenNoRecordDates();
            when(medicationRecordRepository.existsByMedicationSchedule_Member_MemberId(MEMBER_ID)).thenReturn(true);

            HomeCalendarResponse response = serviceAt(NOW).getCalendar(MEMBER_ID, TODAY.minusDays(61), TODAY);

            assertThat(response.days()).hasSize(HomeCalendarService.MAX_CALENDAR_DAYS);
        }
    }
}

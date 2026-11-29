package com.Hamalog.service.report;

import static com.Hamalog.support.RecordTestFixtures.clockAt;
import static com.Hamalog.support.RecordTestFixtures.member;
import static com.Hamalog.support.RecordTestFixtures.mood;
import static com.Hamalog.support.RecordTestFixtures.schedule;
import static com.Hamalog.support.RecordTestFixtures.skipped;
import static com.Hamalog.support.RecordTestFixtures.sleep;
import static com.Hamalog.support.RecordTestFixtures.symptomItem;
import static com.Hamalog.support.RecordTestFixtures.symptomRecord;
import static com.Hamalog.support.RecordTestFixtures.system;
import static com.Hamalog.support.RecordTestFixtures.taken;
import static com.Hamalog.support.RecordTestFixtures.time;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.Hamalog.domain.diary.MoodType;
import com.Hamalog.domain.medication.DosePolicy;
import com.Hamalog.domain.medication.MedicationRecord;
import com.Hamalog.domain.medication.MedicationSchedule;
import com.Hamalog.domain.medication.MedicationTime;
import com.Hamalog.domain.member.Member;
import com.Hamalog.domain.sideEffect.SideEffect;
import com.Hamalog.domain.sideEffect.SideEffectCategory;
import com.Hamalog.domain.sideEffect.SideEffectRecord;
import com.Hamalog.domain.sideEffect.SystemSideEffect;
import com.Hamalog.dto.report.response.ReportResponse;
import com.Hamalog.dto.report.response.ReportResponse.ScheduleAdherence;
import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.repository.diary.MoodDiaryRepository;
import com.Hamalog.repository.medication.MedicationRecordRepository;
import com.Hamalog.repository.medication.MedicationScheduleRepository;
import com.Hamalog.repository.sideEffect.SideEffectSideEffectRecordRepository;
import com.Hamalog.repository.sleep.SleepRecordRepository;
import com.Hamalog.service.medication.MedicationDoseReader;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("리포트 서비스 테스트")
class ReportServiceTest {

    private static final Long MEMBER_ID = 1L;
    private static final LocalDate TODAY = LocalDate.of(2026, 11, 29);
    private static final LocalDateTime NOW = TODAY.atTime(12, 0);

    @Mock
    private MedicationScheduleRepository medicationScheduleRepository;

    @Mock
    private MedicationRecordRepository medicationRecordRepository;

    @Mock
    private SleepRecordRepository sleepRecordRepository;

    @Mock
    private SideEffectSideEffectRecordRepository sideEffectSideEffectRecordRepository;

    @Mock
    private MoodDiaryRepository moodDiaryRepository;

    private Member member;
    private MedicationSchedule bloodPressure;
    private MedicationTime bpMorning;
    private MedicationSchedule vitamin;

    @BeforeEach
    void setUp() {
        member = member(MEMBER_ID);
        // 혈압약: 20일 전 시작, 09:00
        bloodPressure = schedule(101L, member, "혈압약", TODAY.minusDays(20), 60);
        bpMorning = time(bloodPressure, 11L, LocalTime.of(9, 0));
        // 비타민: 10일 전 시작 08:00, 3일 전 10:00 에 복용 끝냄 → 3일 전 회차까지
        vitamin = schedule(102L, member, "비타민", TODAY.minusDays(10), 30);
        time(vitamin, 21L, LocalTime.of(8, 0));
        vitamin.finish(TODAY.minusDays(3).atTime(10, 0));
    }

    private ReportService service() {
        MedicationDoseReader reader = new MedicationDoseReader(
                medicationScheduleRepository, medicationRecordRepository, DosePolicy.defaultPolicy());
        return new ReportService(reader, sleepRecordRepository, sideEffectSideEffectRecordRepository,
                moodDiaryRepository, clockAt(NOW));
    }

    @Test
    @DisplayName("성공: 7일 리포트 - 이번·이전 기간을 한 번에 읽어 영역별 통계와 문장을 만든다")
    void success_weekReport() {
        // given: 복약 - 이번 기간(6일 전~오늘) 혈압약 5번 먹음·어제 안 먹음·오늘 기록 없음, 이전 기간 3번 먹음
        List<MedicationRecord> records = new ArrayList<>();
        for (int daysAgo = 6; daysAgo >= 2; daysAgo--) {
            records.add(taken(bloodPressure, bpMorning, TODAY.minusDays(daysAgo)));
        }
        records.add(skipped(bloodPressure, bpMorning, TODAY.minusDays(1)));
        for (int daysAgo = 13; daysAgo >= 11; daysAgo--) {
            records.add(taken(bloodPressure, bpMorning, TODAY.minusDays(daysAgo)));
        }
        when(medicationScheduleRepository.findDoseTargetsWithTimesByMemberId(MEMBER_ID))
                .thenReturn(List.of(bloodPressure, vitamin));
        when(medicationRecordRepository.findByMemberIdAndScheduledDateBetween(MEMBER_ID, TODAY.minusDays(13), TODAY))
                .thenReturn(records);

        // 수면 - 이번 기간 3일, 이전 기간 1일
        when(sleepRecordRepository.findByMember_MemberIdAndRecordDateBetweenOrderByRecordDateAsc(
                MEMBER_ID, TODAY.minusDays(13), TODAY))
                .thenReturn(List.of(
                        sleep(1L, member, TODAY.minusDays(10).atTime(23, 0), TODAY.minusDays(9).atTime(7, 0)),
                        sleep(2L, member, TODAY.minusDays(5).atTime(23, 30), TODAY.minusDays(4).atTime(6, 30)),
                        sleep(3L, member, TODAY.minusDays(2).atTime(0, 30), TODAY.minusDays(2).atTime(7, 30)),
                        sleep(4L, member, TODAY.atTime(0, 0), TODAY.atTime(6, 0))));

        // 증상 - 어제 03:59(= 그저께 기록) 두통 2, 어제 10:00 두통 3 + 어지러움 1
        SideEffect headache = system(SystemSideEffect.HEADACHE, 9L);
        SideEffect dizziness = system(SystemSideEffect.DIZZINESS, 10L);
        SideEffectRecord earlyMorning = symptomRecord(31L, member, TODAY.minusDays(1).atTime(3, 59));
        SideEffectRecord morning = symptomRecord(32L, member, TODAY.minusDays(1).atTime(10, 0));
        when(sideEffectSideEffectRecordRepository.findWithRecordByMemberIdAndCreatedAtRange(
                MEMBER_ID, TODAY.minusDays(13).atTime(4, 0), TODAY.plusDays(1).atTime(4, 0)))
                .thenReturn(List.of(
                        symptomItem(earlyMorning, headache, 2),
                        symptomItem(morning, headache, 3),
                        symptomItem(morning, dizziness, 1)));

        // 마음 - 이번 기간 무기력 2 · 평온 1, 이전 기간 슬픔 3
        when(moodDiaryRepository.findProjectionsByMemberIdAndDateRange(MEMBER_ID, TODAY.minusDays(13), TODAY))
                .thenReturn(List.of(
                        mood(1L, MEMBER_ID, TODAY.minusDays(12), MoodType.SAD),
                        mood(2L, MEMBER_ID, TODAY.minusDays(11), MoodType.SAD),
                        mood(3L, MEMBER_ID, TODAY.minusDays(10), MoodType.SAD),
                        mood(4L, MEMBER_ID, TODAY.minusDays(5), MoodType.LETHARGIC),
                        mood(5L, MEMBER_ID, TODAY.minusDays(3), MoodType.PEACEFUL),
                        mood(6L, MEMBER_ID, TODAY, MoodType.LETHARGIC)));

        // when
        ReportResponse report = service().getReport(MEMBER_ID, 7);

        // then: 기간
        assertThat(report.from()).isEqualTo(TODAY.minusDays(6));
        assertThat(report.to()).isEqualTo(TODAY);
        assertThat(report.days()).isEqualTo(7);

        // 복약: 혈압약 7회(먹음 5·안 먹음 1·놓침 1) + 비타민 4회(6~3일 전, 놓침) = 11회 중 5회
        ReportResponse.MedicationReport medication = report.medication();
        assertThat(medication.activeNames()).containsExactly("혈압약");
        assertThat(medication.counted()).isEqualTo(11);
        assertThat(medication.taken()).isEqualTo(5);
        assertThat(medication.skipped()).isEqualTo(1);
        assertThat(medication.missed()).isEqualTo(5);
        assertThat(medication.rate()).isEqualTo(45.5);
        // 이전: 혈압약 7회 중 3회 + 비타민 4회(10~7일 전) = 11회 중 3회
        assertThat(medication.previousRate()).isEqualTo(27.3);
        assertThat(medication.recordDays()).isEqualTo(6);
        assertThat(medication.previousRecordDays()).as("이전 기간 13~11일 전 혈압약 기록").isEqualTo(3);
        assertThat(medication.schedules()).extracting(ScheduleAdherence::name).containsExactly("비타민", "혈압약");
        assertThat(medication.schedules().get(1).rate()).isEqualTo(71.4);
        assertThat(medication.feedback()).containsExactly(
                "지난 7일 동안 예정된 11번 중 5번 먹었어요.",
                "그 전 7일(27.3%)보다 먹은 비율이 늘었어요.");

        // 수면: 이번 기간 3일 (4일 전 420분, 2일 전 420분, 오늘 360분)
        ReportResponse.SleepReport sleep = report.sleep();
        assertThat(sleep.recordDays()).isEqualTo(3);
        assertThat(sleep.hasEnoughData()).isTrue();
        assertThat(sleep.averageDurationMinutes()).isEqualTo(400);
        assertThat(sleep.averageSleepTime()).isEqualTo(LocalTime.of(0, 0));
        assertThat(sleep.records()).extracting(ReportResponse.SleepDay::date)
                .containsExactly(TODAY.minusDays(4), TODAY.minusDays(2), TODAY);
        assertThat(sleep.previousAverageDurationMinutes()).isEqualTo(480);
        assertThat(sleep.previousRecordDays()).isEqualTo(1);
        assertThat(sleep.feedback()).hasSize(1); // 이전 기간 기록 1일 → 변화 문장 없음

        // 증상: 그저께 2점, 어제 4점 → 기록 2일 (3일 미만 → 문장 없음)
        ReportResponse.SymptomReport symptom = report.symptom();
        assertThat(symptom.recordDays()).isEqualTo(2);
        assertThat(symptom.hasEnoughData()).isFalse();
        assertThat(symptom.totalScore()).isEqualTo(6);
        assertThat(symptom.averageScore()).isEqualTo(3.0);
        assertThat(symptom.daily()).hasSize(7);
        assertThat(symptom.daily().get(4).score()).isEqualTo(2);
        assertThat(symptom.daily().get(5).score()).isEqualTo(4);
        assertThat(symptom.peak().date()).isEqualTo(TODAY.minusDays(1));
        assertThat(symptom.rising().from()).isEqualTo(TODAY.minusDays(2));
        assertThat(symptom.mainCategory().category()).isEqualTo(SideEffectCategory.PHYSICAL);
        assertThat(symptom.mainCategory().sectionTitle()).isEqualTo("신체 증상");
        assertThat(symptom.categories()).singleElement().satisfies(share -> {
            assertThat(share.category()).isEqualTo(SideEffectCategory.PHYSICAL);
            assertThat(share.count()).isEqualTo(3);
            assertThat(share.ratio()).isEqualTo(100.0);
        });
        assertThat(symptom.previousRecordDays()).isZero();
        assertThat(symptom.previousAverageScore()).isNull();
        assertThat(symptom.top().get(0).name()).isEqualTo("두통");
        assertThat(symptom.top().get(0).count()).isEqualTo(2);
        assertThat(symptom.top().get(0).totalScore()).isEqualTo(5);
        assertThat(symptom.feedback()).isEmpty();

        // 마음: 무기력 2 · 평온 1 → 이전 최다(슬픔)가 이번 최다에 없음
        ReportResponse.MoodReport mood = report.mood();
        assertThat(mood.recordDays()).isEqualTo(3);
        assertThat(mood.previousRecordDays()).isEqualTo(3);
        assertThat(mood.distribution()).containsEntry(MoodType.LETHARGIC, 2).containsEntry(MoodType.SAD, 0);
        assertThat(mood.top()).extracting(ReportResponse.MoodRank::moodType)
                .containsExactly(MoodType.LETHARGIC, MoodType.PEACEFUL);
        assertThat(mood.daily()).hasSize(3);
        assertThat(mood.feedback()).containsExactly(
                "지난 7일 동안 가장 많이 기록한 기분은 무기력이에요. 2일 기록했어요.",
                "그 전 7일에는 슬픔이 가장 많았어요.");

        // 종합: 복약 기록 6~1일 전 + 수면(오늘) → 7일 모두
        assertThat(report.recordDays()).isEqualTo(7);
        assertThat(report.hasEnoughData()).isTrue();

        // 조회는 영역마다 한 번
        verify(medicationRecordRepository, times(1)).findByMemberIdAndScheduledDateBetween(any(), any(), any());
        verify(sleepRecordRepository, times(1))
                .findByMember_MemberIdAndRecordDateBetweenOrderByRecordDateAsc(any(), any(), any());
        verify(sideEffectSideEffectRecordRepository, times(1))
                .findWithRecordByMemberIdAndCreatedAtRange(any(), any(), any());
        verify(moodDiaryRepository, times(1)).findProjectionsByMemberIdAndDateRange(any(), any(), any());
    }

    @Test
    @DisplayName("성공: 기록이 없으면 모든 영역이 데이터 부족이고 문장이 없다")
    void success_emptyReport() {
        when(medicationScheduleRepository.findDoseTargetsWithTimesByMemberId(MEMBER_ID)).thenReturn(List.of());

        ReportResponse report = service().getReport(MEMBER_ID, 30);

        assertThat(report.from()).isEqualTo(TODAY.minusDays(29));
        assertThat(report.recordDays()).isZero();
        assertThat(report.hasEnoughData()).isFalse();
        assertThat(report.medication().counted()).isZero();
        assertThat(report.medication().rate()).isZero();
        assertThat(report.medication().previousRate()).isNull();
        assertThat(report.medication().feedback()).isEmpty();
        assertThat(report.sleep().averageDurationMinutes()).isNull();
        assertThat(report.sleep().feedback()).isEmpty();
        assertThat(report.symptom().daily()).hasSize(30);
        assertThat(report.symptom().peak()).isNull();
        assertThat(report.symptom().mainCategory()).isNull();
        assertThat(report.mood().top()).isEmpty();
        assertThat(report.mood().distribution()).hasSize(7);
        // 스케줄이 없으면 복약 기록 조회를 하지 않는다
        verify(medicationRecordRepository, never()).findByMemberIdAndScheduledDateBetween(any(), any(), any());
    }

    @Test
    @DisplayName("실패: 7·30·60 이 아닌 기간은 INVALID_REPORT_PERIOD")
    void fail_invalidPeriod() {
        for (int days : new int[]{0, 14, 90}) {
            assertThatThrownBy(() -> service().getReport(MEMBER_ID, days))
                    .isInstanceOf(CustomException.class)
                    .hasFieldOrPropertyWithValue("errorCode", ErrorCode.INVALID_REPORT_PERIOD);
        }
    }
}

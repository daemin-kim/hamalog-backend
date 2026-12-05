package com.Hamalog.domain.report;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.Hamalog.domain.activity.LogicalDateRange;
import com.Hamalog.domain.diary.MoodType;
import com.Hamalog.domain.medication.DoseTally;
import com.Hamalog.domain.report.MoodStats.MoodEntry;
import com.Hamalog.domain.report.ReportFeedbackRules.Feedback;
import com.Hamalog.domain.report.ReportFeedbackRules.Template;
import com.Hamalog.domain.report.SymptomStats.TopSymptom;
import com.Hamalog.domain.sideEffect.SideEffectCategory;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

@DisplayName("하마씨 리포트 문장 규칙 테스트")
class ReportFeedbackRulesTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 11, 29);
    private static final LogicalDateRange WEEK = LogicalDateRange.endingAt(TODAY, 7);

    private static List<Template> templates(List<Feedback> feedback) {
        return feedback.stream().map(Feedback::template).toList();
    }

    private static List<String> texts(List<Feedback> feedback) {
        return ReportFeedbackRules.texts(feedback);
    }

    /** scheduled 는 문장에 쓰이지 않으므로 counted 와 같게 둔다 */
    private static DoseTally tally(int taken, int skipped, int missed) {
        return new DoseTally(taken + skipped + missed, taken, 0, skipped, missed);
    }

    @Nested
    @DisplayName("복약")
    class Medication {

        @Test
        @DisplayName("센 회차가 없으면 문장 없음")
        void noCountedDoses() {
            assertThat(ReportFeedbackRules.medication(7, DoseTally.EMPTY, DoseTally.EMPTY, 0)).isEmpty();
        }

        @Test
        @DisplayName("횟수 문장은 없다 (카드에 숫자 줄이 있음, QA R3R-002): 모두 먹고 비교할 기간이 없으면 문장 없음")
        void noCountSentence() {
            assertThat(ReportFeedbackRules.medication(7, tally(14, 0, 0), DoseTally.EMPTY, 0)).isEmpty();
        }

        @Test
        @DisplayName("이전 기간보다 10%p 이상 높으면 RATE_UP (늦게 먹은 회차도 먹은 것으로 센다)")
        void rateUp() {
            DoseTally current = new DoseTally(20, 15, 2, 1, 2); // 먹음 17 / 20 = 85.0
            DoseTally previous = tally(14, 0, 6); // 70.0

            List<Feedback> feedback = ReportFeedbackRules.medication(7, current, previous, 2);

            assertThat(templates(feedback)).containsExactly(Template.MEDICATION_RATE_UP);
            assertThat(texts(feedback)).containsExactly("그 전 7일(70%)보다 먹은 비율이 늘었어요.");
        }

        @Test
        @DisplayName("이전 기간보다 10%p 이상 낮으면 RATE_DOWN")
        void rateDown() {
            List<Feedback> feedback = ReportFeedbackRules.medication(30, tally(6, 2, 2), tally(9, 0, 1), 0);

            assertThat(texts(feedback)).containsExactly("그 전 30일(90%)보다 먹은 비율이 줄었어요.");
        }

        @Test
        @DisplayName("변화가 10%p 미만이면 최근 7일 안의 기록 없는 회차가 있을 때만 BACKFILL_HINT")
        void smallChangeFallsBackToHint() {
            DoseTally current = tally(8, 0, 2); // 80.0
            DoseTally previous = tally(85, 0, 15); // 85.0 → 차이 5

            assertThat(templates(ReportFeedbackRules.medication(7, current, previous, 1)))
                    .containsExactly(Template.MEDICATION_BACKFILL_HINT);
            assertThat(ReportFeedbackRules.medication(7, current, previous, 0)).isEmpty();
            assertThat(texts(ReportFeedbackRules.medication(7, current, DoseTally.EMPTY, 1)).get(0))
                    .isEqualTo("아직 기록이 없는 약은 7일 안이라면 홈 달력에서 날짜를 골라 기록할 수 있어요.");
        }

        @Test
        @DisplayName("경계: 반올림하지 않은 차이가 10%p 이상이면 변화 문장 (정확히 10 은 변화, 9.9 는 없음)")
        void thresholdBoundary() {
            DoseTally sixtyPercent = tally(6, 0, 4);
            assertThat(templates(ReportFeedbackRules.medication(7, sixtyPercent, tally(5, 0, 5), 0)))
                    .as("60.0 - 50.0 = 10").contains(Template.MEDICATION_RATE_UP);
            assertThat(ReportFeedbackRules.medication(7, sixtyPercent, tally(501, 0, 499), 0))
                    .as("60.0 - 50.1 = 9.9 (예전에는 반올림해 10)").isEmpty();
        }

        @Test
        @DisplayName("같은 크기의 증가·감소는 같게 판정한다 (예전 Math.round 는 +9.5 → 10 이라 변화, -9.5 → -9 라 없음)")
        void symmetricAroundThreshold() {
            DoseTally fiftyNinePointFive = tally(595, 0, 405);
            DoseTally fifty = tally(5, 0, 5);
            assertThat(ReportFeedbackRules.medication(7, fiftyNinePointFive, fifty, 0)).as("+9.5").isEmpty();
            assertThat(ReportFeedbackRules.medication(7, fifty, fiftyNinePointFive, 0)).as("-9.5").isEmpty();
            assertThat(templates(ReportFeedbackRules.medication(7, tally(6, 0, 4), fifty, 0)))
                    .containsExactly(Template.MEDICATION_RATE_UP);
            assertThat(templates(ReportFeedbackRules.medication(7, fifty, tally(6, 0, 4), 0)))
                    .containsExactly(Template.MEDICATION_RATE_DOWN);
        }

        @Test
        @DisplayName("먹음 0: 비율 변화는 말하지 않고, 소급 가능하면 BACKFILL_HINT 만")
        void notTaken() {
            List<Feedback> feedback = ReportFeedbackRules.medication(7, tally(0, 3, 4), tally(10, 0, 0), 4);

            assertThat(templates(feedback)).containsExactly(Template.MEDICATION_BACKFILL_HINT);
            assertThat(ReportFeedbackRules.medication(7, tally(0, 3, 0), DoseTally.EMPTY, 0)).isEmpty();
        }
    }

    @Nested
    @DisplayName("수면")
    class Sleep {

        private SleepStats stats(int recordDays, Integer averageMinutes) {
            return new SleepStats(recordDays, averageMinutes, LocalTime.of(23, 40), LocalTime.of(6, 50), Map.of(),
                    null, null);
        }

        @Test
        @DisplayName("기록 3일 미만이면 문장 없음")
        void notEnough() {
            assertThat(ReportFeedbackRules.sleep(7, stats(2, 400), stats(7, 400))).isEmpty();
        }

        @Test
        @DisplayName("매일 기록: AVERAGE_ALL_DAYS / 일부만: AVERAGE (기록한 일수 표시)")
        void average() {
            assertThat(texts(ReportFeedbackRules.sleep(7, stats(7, 430), stats(0, null)))).containsExactly(
                    "지난 7일 동안 하루 평균 7시간 10분 잤고, 대체로 오후 11시 40분에 잠들어 오전 6시 50분에 일어났어요.");
            assertThat(texts(ReportFeedbackRules.sleep(7, stats(5, 480), stats(0, null)))).containsExactly(
                    "지난 7일 중 기록한 5일 동안 하루 평균 8시간 잤고, 대체로 오후 11시 40분에 잠들어 오전 6시 50분에 일어났어요.");
        }

        @Test
        @DisplayName("그 전 기간도 3일 이상: 15분 이상 차이면 LONGER/SHORTER(그 전 값 괄호), 미만이면 SIMILAR")
        void change() {
            List<Feedback> shorter = ReportFeedbackRules.sleep(7, stats(5, 360), stats(4, 420));
            assertThat(templates(shorter)).containsExactly(Template.SLEEP_AVERAGE, Template.SLEEP_SHORTER);
            assertThat(texts(shorter).get(1)).isEqualTo("그 전 7일(7시간)보다 평균 1시간 짧게 잤어요.");

            List<Feedback> longer = ReportFeedbackRules.sleep(7, stats(5, 435), stats(3, 420));
            assertThat(texts(longer).get(1)).isEqualTo("그 전 7일(7시간)보다 평균 15분 길게 잤어요.");

            List<Feedback> similar = ReportFeedbackRules.sleep(7, stats(5, 424), stats(3, 410)); // 14분 차이
            assertThat(templates(similar)).containsExactly(Template.SLEEP_AVERAGE, Template.SLEEP_SIMILAR);
            assertThat(texts(similar).get(1)).isEqualTo("그 전 7일(6시간 50분)과 비슷하게 잤어요.");

            // 그 전 기간 기록이 3일 미만이면 비교 문장 없음
            assertThat(templates(ReportFeedbackRules.sleep(7, stats(5, 300), stats(2, 480))))
                    .containsExactly(Template.SLEEP_AVERAGE);
        }
    }

    @Nested
    @DisplayName("증상")
    class Symptom {

        private SymptomStats stats(int recordDays, double average, String topName, int topCount,
                                   LogicalDateRange rising) {
            TopSymptom top = new TopSymptom(9L, "CODE", topName, SideEffectCategory.PHYSICAL, topCount, 12, TODAY);
            return new SymptomStats(recordDays, 0, average, List.of(), List.of(top), SideEffectCategory.PHYSICAL,
                    null, rising);
        }

        @Test
        @DisplayName("기록 3일 미만이면 문장 없음")
        void notEnough() {
            assertThat(ReportFeedbackRules.symptom(7, stats(2, 3.0, "두통", 2, null), TODAY)).isEmpty();
        }

        @Test
        @DisplayName("점수가 오른 구간이 있으면 TOP_RISING (증상 이름·변화 시점만, 원인 추정 없음)")
        void topRising() {
            LogicalDateRange rising = LogicalDateRange.of(TODAY.minusDays(2), TODAY);
            List<Feedback> feedback = ReportFeedbackRules.symptom(7, stats(4, 5.5, "두통", 4, rising), TODAY);

            assertThat(templates(feedback)).containsExactly(
                    Template.SYMPTOM_AVERAGE, Template.SYMPTOM_TOP, Template.SYMPTOM_RISING_CONSULT);
            assertThat(texts(feedback)).containsExactly(
                    "지난 7일 중 증상을 기록한 4일의 평균 점수는 5.5점이에요.",
                    "가장 자주 기록한 증상은 두통이에요. 4번 기록했어요.",
                    "11월 27일부터 증상 점수가 계속 높아졌어요. 증상이 이어지면 의사나 약사와 상담해 보세요.");
        }

        @Test
        @DisplayName("오른 구간이 없으면 TOP (횟수 포함), 조사는 받침에 맞춘다")
        void topWithParticles() {
            assertThat(texts(ReportFeedbackRules.symptom(7, stats(3, 4.0, "설사/변비", 2, null), TODAY)).get(1))
                    .isEqualTo("가장 자주 기록한 증상은 설사/변비예요. 2번 기록했어요.");
            assertThat(texts(ReportFeedbackRules.symptom(7, stats(3, 4.0, "어지러움", 2, null), TODAY)).get(1))
                    .isEqualTo("가장 자주 기록한 증상은 어지러움이에요. 2번 기록했어요.");
            // 2일만 오르면 상담 안내 없이 상승 문장만
            LogicalDateRange rising = LogicalDateRange.of(TODAY.minusDays(1), TODAY);
            List<Feedback> twoDayRise = ReportFeedbackRules.symptom(7, stats(3, 4.0, "설사/변비", 2, rising), TODAY);
            assertThat(templates(twoDayRise)).containsExactly(
                    Template.SYMPTOM_AVERAGE, Template.SYMPTOM_TOP, Template.SYMPTOM_RISING);
            assertThat(texts(twoDayRise).get(2)).isEqualTo("11월 28일부터 증상 점수가 계속 높아졌어요.");
        }

        @Test
        @DisplayName("매일 기록: AVERAGE_ALL_DAYS, 평균 .0 은 생략")
        void averageAllDays() {
            assertThat(texts(ReportFeedbackRules.symptom(7, stats(7, 6.0, "두통", 7, null), TODAY)).get(0))
                    .isEqualTo("지난 7일 동안 하루 평균 증상 점수는 6점이에요.");
        }

        @Test
        @DisplayName("통계에서 바로 만든 경우에도 규칙이 맞물린다 (실제 계산 경로)")
        void fromComputedStats() {
            SymptomStats computed = SymptomStats.of(List.of(
                    new SymptomEntry(TODAY.minusDays(2), 9L, "HEADACHE", "두통", SideEffectCategory.PHYSICAL, 1),
                    new SymptomEntry(TODAY.minusDays(1), 9L, "HEADACHE", "두통", SideEffectCategory.PHYSICAL, 2),
                    new SymptomEntry(TODAY, 9L, "HEADACHE", "두통", SideEffectCategory.PHYSICAL, 3)), WEEK);

            assertThat(texts(ReportFeedbackRules.symptom(7, computed, TODAY))).containsExactly(
                    "지난 7일 중 증상을 기록한 3일의 평균 점수는 2점이에요.",
                    "가장 자주 기록한 증상은 두통이에요. 3번 기록했어요.",
                    "11월 27일부터 증상 점수가 계속 높아졌어요. 증상이 이어지면 의사나 약사와 상담해 보세요.");
        }
    }

    @Nested
    @DisplayName("마음")
    class Mood {

        private MoodStats stats(LogicalDateRange range, MoodType... moodsFromOldest) {
            List<MoodEntry> entries = new ArrayList<>();
            for (int i = 0; i < moodsFromOldest.length; i++) {
                entries.add(new MoodEntry(range.from().plusDays(i), moodsFromOldest[i]));
            }
            return MoodStats.of(entries, range);
        }

        private final MoodStats none = MoodStats.of(List.of(), WEEK.previous());

        @Test
        @DisplayName("기록 3일 미만이면 문장 없음")
        void notEnough() {
            assertThat(ReportFeedbackRules.mood(7, stats(WEEK, MoodType.SAD, MoodType.SAD), none)).isEmpty();
        }

        @Test
        @DisplayName("최다 기분 1개: TOP (감정 이름 그대로)")
        void top() {
            MoodStats current = stats(WEEK, MoodType.LETHARGIC, MoodType.LETHARGIC, MoodType.HAPPY,
                    MoodType.LETHARGIC, MoodType.LETHARGIC);

            assertThat(texts(ReportFeedbackRules.mood(7, current, none)))
                    .containsExactly("지난 7일 동안 가장 많이 기록한 기분은 무기력이에요. 4일 기록했어요.");
        }

        @Test
        @DisplayName("동률: TOP_TIE (최근 기록 순으로 모두, 조사는 마지막 이름 기준)")
        void tie() {
            MoodStats current = stats(WEEK, MoodType.PEACEFUL, MoodType.ANGRY, MoodType.PEACEFUL, MoodType.ANGRY);

            List<Feedback> feedback = ReportFeedbackRules.mood(7, current, none);

            assertThat(templates(feedback)).containsExactly(Template.MOOD_TOP_TIE2);
            assertThat(texts(feedback))
                    .containsExactly("지난 7일 동안 분노와 평온이 2일씩 가장 많았어요.");
        }

        @Test
        @DisplayName("3개 동률(2일 이상): TOP_TIE3 가운뎃점으로 나열")
        void tieThree() {
            MoodStats current = stats(WEEK, MoodType.PEACEFUL, MoodType.ANGRY, MoodType.HAPPY,
                    MoodType.PEACEFUL, MoodType.ANGRY, MoodType.HAPPY);

            List<Feedback> feedback = ReportFeedbackRules.mood(7, current, none);

            assertThat(templates(feedback)).containsExactly(Template.MOOD_TOP_TIE3);
            assertThat(texts(feedback).get(0)).matches("지난 7일 동안 .+·.+·.+[이가] 2일씩 가장 많았어요\\.");
        }

        @Test
        @DisplayName("1위가 1일뿐이거나 4개 이상 동률이면 이름 없이 EVEN")
        void evenDistribution() {
            MoodStats oneDayEach = stats(WEEK, MoodType.PEACEFUL, MoodType.HAPPY, MoodType.LETHARGIC, MoodType.ANXIOUS);
            assertThat(texts(ReportFeedbackRules.mood(7, oneDayEach, none)))
                    .containsExactly("지난 7일 동안 여러 기분이 고르게 기록됐어요.");

            // 4개가 2일씩 동률이려면 8일이 필요해 30일 기간으로 만든다
            LogicalDateRange month = LogicalDateRange.of(TODAY.minusDays(29), TODAY);
            MoodStats fourWayTie = stats(month, MoodType.PEACEFUL, MoodType.HAPPY, MoodType.SAD, MoodType.ANGRY,
                    MoodType.PEACEFUL, MoodType.HAPPY, MoodType.SAD, MoodType.ANGRY);
            assertThat(templates(ReportFeedbackRules.mood(30, fourWayTie, none))).containsExactly(Template.MOOD_EVEN);

            // 화면(종합 카드)이 쓰는 판정과 문장 판정이 같다
            assertThat(oneDayEach.isEvenlyDistributed()).isTrue();
            assertThat(fourWayTie.isEvenlyDistributed()).isTrue();
            assertThat(stats(WEEK, MoodType.SAD, MoodType.SAD, MoodType.HAPPY).isEvenlyDistributed()).isFalse();
        }

        @Test
        @DisplayName("이전 기간의 최다 기분(1개)이 이번 최다에 없으면 PREVIOUS_TOP")
        void previousTop() {
            MoodStats current = stats(WEEK, MoodType.HAPPY, MoodType.HAPPY, MoodType.PEACEFUL);
            LogicalDateRange previousRange = WEEK.previous();

            assertThat(texts(ReportFeedbackRules.mood(7, current,
                    stats(previousRange, MoodType.SAD, MoodType.SAD, MoodType.HAPPY))).get(1))
                    .isEqualTo("그 전 7일에는 슬픔이 가장 많았어요.");
            assertThat(texts(ReportFeedbackRules.mood(7, current,
                    stats(previousRange, MoodType.ANGRY, MoodType.ANGRY, MoodType.HAPPY))).get(1))
                    .isEqualTo("그 전 7일에는 분노가 가장 많았어요.");

            // 이전에도 같은 기분이 최다 / 이전이 동률 / 이전 기록 3일 미만 → 한 문장
            assertThat(ReportFeedbackRules.mood(7, current,
                    stats(previousRange, MoodType.HAPPY, MoodType.HAPPY, MoodType.SAD))).hasSize(1);
            assertThat(ReportFeedbackRules.mood(7, current,
                    stats(previousRange, MoodType.SAD, MoodType.ANGRY, MoodType.HAPPY))).hasSize(1);
            assertThat(ReportFeedbackRules.mood(7, current, stats(previousRange, MoodType.SAD, MoodType.SAD)))
                    .hasSize(1);
        }
    }

    @Nested
    @DisplayName("템플릿")
    class Templates {

        @ParameterizedTest
        @EnumSource(Template.class)
        @DisplayName("모든 템플릿은 해요체 평서문이고 느낌표·진단·원인 추정·평가 표현이 없다 (writing.md §5)")
        void wordingRules(Template template) {
            String pattern = template.getPattern();

            assertThat(pattern).matches(".*(요|\\{이에요})\\.").doesNotContain("!");
            for (String banned : List.of("부작용", "때문", "진단", "처방", "놓쳤", "못 ", "잘 ", "부정적", "나쁜", "문제",
                    "해야", "하세요", "드세요")) {
                assertThat(pattern).as(template + " 에 '" + banned + "'").doesNotContain(banned);
            }
        }

        @Test
        @DisplayName("값이 없으면 예외, 값 속 중괄호는 다시 해석하지 않는다")
        void render() {
            assertThatThrownBy(() -> Template.MOOD_TOP.render(Map.of("days", "7")))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThat(Template.SYMPTOM_TOP.render(Map.of("count", "1", "name", "{이}")))
                    .isEqualTo("가장 자주 기록한 증상은 {이}예요. 1번 기록했어요.");
        }
    }
}

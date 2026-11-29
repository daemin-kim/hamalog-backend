package com.Hamalog.domain.report;

import static com.Hamalog.support.RecordTestFixtures.member;
import static com.Hamalog.support.RecordTestFixtures.sleep;
import static org.assertj.core.api.Assertions.assertThat;

import com.Hamalog.domain.activity.LogicalDateRange;
import com.Hamalog.domain.diary.MoodType;
import com.Hamalog.domain.member.Member;
import com.Hamalog.domain.report.MoodStats.MoodCount;
import com.Hamalog.domain.report.MoodStats.MoodEntry;
import com.Hamalog.domain.report.SymptomStats.DailyScore;
import com.Hamalog.domain.report.SymptomStats.DayItem;
import com.Hamalog.domain.report.SymptomStats.TopSymptom;
import com.Hamalog.domain.sideEffect.SideEffectCategory;
import com.Hamalog.domain.sleep.SleepEvaluation;
import com.Hamalog.domain.sleep.SleepRecord;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

@DisplayName("리포트 영역 통계 테스트")
class ReportStatsTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 11, 29);
    private static final LogicalDateRange WEEK = LogicalDateRange.endingAt(TODAY, 7);

    @Nested
    @DisplayName("수면")
    class Sleep {

        private final Member member = member(1L);

        @Test
        @DisplayName("평균 수면 시간·자정 넘김 평균 취침·기상, 평가별 일수, 최장·최단 (같으면 최근)")
        void stats() {
            List<SleepRecord> records = List.of(
                    // 23:00 → 07:00 (480 GOOD), 01:00 → 05:00 (240 SHORT), 00:00 → 08:00 (480 GOOD)
                    sleep(1L, member, TODAY.minusDays(3).atTime(23, 0), TODAY.minusDays(2).atTime(7, 0)),
                    sleep(2L, member, TODAY.minusDays(1).atTime(1, 0), TODAY.minusDays(1).atTime(5, 0)),
                    sleep(3L, member, TODAY.atTime(0, 0), TODAY.atTime(8, 0)));

            SleepStats stats = SleepStats.of(records);

            assertThat(stats.recordDays()).isEqualTo(3);
            assertThat(stats.averageDurationMinutes()).isEqualTo(400);
            assertThat(stats.averageSleepTime()).isEqualTo(LocalTime.of(0, 0));
            assertThat(stats.averageWakeTime()).isEqualTo(LocalTime.of(6, 40));
            assertThat(stats.evaluationCounts()).containsEntry(SleepEvaluation.SHORT, 1)
                    .containsEntry(SleepEvaluation.GOOD, 2).containsEntry(SleepEvaluation.LONG, 0);
            assertThat(stats.longest()).isEqualTo(new SleepStats.DurationOnDate(TODAY, 480));
            assertThat(stats.shortest()).isEqualTo(new SleepStats.DurationOnDate(TODAY.minusDays(1), 240));
            assertThat(stats.hasEnoughData()).isTrue();
        }

        @Test
        @DisplayName("기록이 없으면 값은 null, 평가별 일수는 0")
        void empty() {
            SleepStats stats = SleepStats.of(List.of());

            assertThat(stats.recordDays()).isZero();
            assertThat(stats.averageDurationMinutes()).isNull();
            assertThat(stats.averageSleepTime()).isNull();
            assertThat(stats.longest()).isNull();
            assertThat(stats.evaluationCounts()).hasSize(3).containsValues(0);
            assertThat(stats.hasEnoughData()).isFalse();
        }
    }

    @Nested
    @DisplayName("증상")
    class Symptom {

        private SymptomEntry entry(int daysAgo, long id, String name, SideEffectCategory category, int degree) {
            return new SymptomEntry(TODAY.minusDays(daysAgo), id, category == null ? null : "CODE" + id, name,
                    category, degree);
        }

        @Test
        @DisplayName("하루 점수 = 심각도 합, 기록 없는 날 0, 평균은 기록한 날 기준")
        void dailyScoreAndAverage() {
            SymptomStats stats = SymptomStats.of(List.of(
                    entry(2, 9L, "두통", SideEffectCategory.PHYSICAL, 3),
                    entry(2, 9L, "두통", SideEffectCategory.PHYSICAL, 1), // 같은 날 두 번 → 둘 다 더함
                    entry(2, 10L, "어지러움", SideEffectCategory.PHYSICAL, 2),
                    entry(0, 1L, "우울감", SideEffectCategory.EMOTION, 1),
                    entry(8, 9L, "두통", SideEffectCategory.PHYSICAL, 3)), // 기간 밖
                    WEEK);

            assertThat(stats.daily()).hasSize(7);
            assertThat(stats.daily()).extracting(DailyScore::score).containsExactly(0, 0, 0, 0, 6, 0, 1);
            assertThat(stats.recordDays()).isEqualTo(2);
            assertThat(stats.totalScore()).isEqualTo(7);
            assertThat(stats.averageScore()).isEqualTo(3.5);
            // 같은 증상은 높은 심각도 하나로, 심각도 높은 순
            assertThat(stats.daily().get(4).items()).containsExactly(
                    new DayItem(9L, "두통", 3), new DayItem(10L, "어지러움", 2));
            assertThat(stats.peak().date()).isEqualTo(TODAY.minusDays(2));
        }

        @Test
        @DisplayName("상위 증상은 점수 합 → 횟수 → 최근 기록 순, 최대 5개")
        void topSymptoms() {
            SymptomStats stats = SymptomStats.of(List.of(
                    entry(5, 9L, "두통", SideEffectCategory.PHYSICAL, 2),
                    entry(4, 9L, "두통", SideEffectCategory.PHYSICAL, 2),
                    entry(3, 10L, "어지러움", SideEffectCategory.PHYSICAL, 3),
                    entry(1, 11L, "짜증", SideEffectCategory.EMOTION, 3), // 어지러움과 점수·횟수 같고 더 최근
                    entry(0, 1L, "a", SideEffectCategory.EMOTION, 1),
                    entry(0, 2L, "b", SideEffectCategory.EMOTION, 1),
                    entry(0, 3L, "c", SideEffectCategory.EMOTION, 1)), WEEK);

            assertThat(stats.top()).hasSize(SymptomStats.TOP_LIMIT);
            assertThat(stats.top()).extracting(TopSymptom::name).containsExactly("두통", "짜증", "어지러움", "a", "b");
            assertThat(stats.topSymptom().count()).isEqualTo(2);
            assertThat(stats.topSymptom().totalScore()).isEqualTo(4);
        }

        @Test
        @DisplayName("주요 그룹은 기록 횟수가 많은 그룹, 같으면 점수 합, 직접 입력 증상은 제외")
        void mainCategory() {
            SymptomStats stats = SymptomStats.of(List.of(
                    entry(1, 1L, "우울감", SideEffectCategory.EMOTION, 1),
                    entry(1, 2L, "불안", SideEffectCategory.EMOTION, 1),
                    entry(0, 9L, "두통", SideEffectCategory.PHYSICAL, 3),
                    entry(0, 10L, "어지러움", SideEffectCategory.PHYSICAL, 1),
                    entry(0, 30L, "눈 떨림", null, 3),
                    entry(0, 31L, "귀 울림", null, 3)), WEEK);

            assertThat(stats.mainCategory()).isEqualTo(SideEffectCategory.PHYSICAL);
            assertThat(SymptomStats.of(List.of(entry(0, 30L, "눈 떨림", null, 3)), WEEK).mainCategory()).isNull();
        }

        @Test
        @DisplayName("최고점까지 날마다 오른 구간: 0점(기록 없음) 날에서 끊고, 2일 이상일 때만")
        void risingRun() {
            // 6일 전 2, 5일 전 0, 4일 전 1, 3일 전 2, 2일 전 4, 어제 3, 오늘 0 → 최고 4(2일 전), 4일 전부터 오름
            SymptomStats stats = SymptomStats.of(List.of(
                    entry(6, 9L, "두통", SideEffectCategory.PHYSICAL, 2),
                    entry(4, 9L, "두통", SideEffectCategory.PHYSICAL, 1),
                    entry(3, 9L, "두통", SideEffectCategory.PHYSICAL, 2),
                    entry(2, 9L, "두통", SideEffectCategory.PHYSICAL, 3),
                    entry(2, 10L, "어지러움", SideEffectCategory.PHYSICAL, 1),
                    entry(1, 9L, "두통", SideEffectCategory.PHYSICAL, 3)), WEEK);

            assertThat(stats.peak().score()).isEqualTo(4);
            assertThat(stats.risingRun()).isEqualTo(LogicalDateRange.of(TODAY.minusDays(4), TODAY.minusDays(2)));

            // 최고점 전날이 같은 점수면 오른 구간이 아니다
            SymptomStats flat = SymptomStats.of(List.of(
                    entry(1, 9L, "두통", SideEffectCategory.PHYSICAL, 3),
                    entry(0, 9L, "두통", SideEffectCategory.PHYSICAL, 3)), WEEK);
            assertThat(flat.peak().date()).isEqualTo(TODAY);
            assertThat(flat.risingRun()).isNull();
        }

        @Test
        @DisplayName("기록이 없으면 평균·최고점·주요 그룹 null")
        void empty() {
            SymptomStats stats = SymptomStats.of(List.of(), WEEK);

            assertThat(stats.recordDays()).isZero();
            assertThat(stats.averageScore()).isNull();
            assertThat(stats.peak()).isNull();
            assertThat(stats.risingRun()).isNull();
            assertThat(stats.topSymptom()).isNull();
            assertThat(stats.daily()).extracting(DailyScore::score).containsOnly(0);
        }
    }

    @Nested
    @DisplayName("마음")
    class Mood {

        private MoodEntry mood(int daysAgo, MoodType moodType) {
            return new MoodEntry(TODAY.minusDays(daysAgo), moodType);
        }

        @Test
        @DisplayName("분포는 7가지 모두, 순위는 일수 많은 순 → 같으면 최근 기록 우선")
        void distributionAndRanking() {
            MoodStats stats = MoodStats.of(List.of(
                    mood(6, MoodType.LETHARGIC),
                    mood(5, MoodType.PEACEFUL),
                    mood(4, MoodType.LETHARGIC),
                    mood(3, MoodType.PEACEFUL),
                    mood(2, MoodType.SAD),
                    mood(9, MoodType.HAPPY)), WEEK);

            assertThat(stats.recordDays()).isEqualTo(5);
            assertThat(stats.distribution()).hasSize(7).containsEntry(MoodType.LETHARGIC, 2)
                    .containsEntry(MoodType.HAPPY, 0);
            assertThat(stats.ranking()).extracting(MoodCount::moodType)
                    .containsExactly(MoodType.PEACEFUL, MoodType.LETHARGIC, MoodType.SAD);
            assertThat(stats.topMoods()).extracting(MoodCount::moodType)
                    .containsExactly(MoodType.PEACEFUL, MoodType.LETHARGIC);
            assertThat(stats.daily()).extracting(MoodEntry::date).isSorted();
        }

        @Test
        @DisplayName("기록이 없으면 순위·최다 기분 없음")
        void empty() {
            MoodStats stats = MoodStats.of(List.of(), WEEK);

            assertThat(stats.topMoods()).isEmpty();
            assertThat(stats.hasEnoughData()).isFalse();
        }
    }
}

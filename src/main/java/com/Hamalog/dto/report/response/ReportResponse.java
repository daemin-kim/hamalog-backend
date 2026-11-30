package com.Hamalog.dto.report.response;

import com.Hamalog.domain.diary.MoodType;
import com.Hamalog.domain.medication.DoseTally;
import com.Hamalog.domain.medication.MedicationSchedule;
import com.Hamalog.domain.report.MoodStats;
import com.Hamalog.domain.report.SleepStats;
import com.Hamalog.domain.report.SymptomStats;
import com.Hamalog.domain.sideEffect.SideEffectCategory;
import com.Hamalog.domain.sleep.SleepEvaluation;
import com.Hamalog.domain.sleep.SleepRecord;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;

@Schema(description = "리포트 응답 (종합·수면·증상·마음 세그먼트를 한 번에)")
public record ReportResponse(
        @Schema(description = "기간 시작 날짜", example = "2026-11-23")
        LocalDate from,

        @Schema(description = "기간 끝 날짜 = 오늘 (04:00 기준)", example = "2026-11-29")
        LocalDate to,

        @Schema(description = "기간 일수 (7 / 30 / 60)", example = "7")
        int days,

        @Schema(description = "기간 안에 무엇이든(복약 체크·증상·수면·일기) 기록한 날 수 - 종합 데이터 부족 판단용", example = "6")
        int recordDays,

        @Schema(description = "recordDays ≥ 3 (false 면 종합은 '아직 기록이 충분하지 않아요')", example = "true")
        boolean hasEnoughData,

        @Schema(description = "복약 (종합 카드)")
        MedicationReport medication,

        @Schema(description = "수면")
        SleepReport sleep,

        @Schema(description = "증상")
        SymptomReport symptom,

        @Schema(description = "마음")
        MoodReport mood
) {

    // ========== 복약 ==========

    @Schema(description = "복약 이행 (회차 상태 기준, /medication-doses 와 같은 계산. 오늘 아직 시간이 안 된 회차는 제외)")
    public record MedicationReport(
            @ArraySchema(arraySchema = @Schema(description = "지금 복용 중인 약 이름 (활성 && 오늘이 복약 기간 안, 이름순)"))
            List<String> activeNames,

            @Schema(description = "센 회차 수 = taken + skipped + missed (\"n번 중\")", example = "19")
            int counted,

            @Schema(description = "먹은 회차 수 (TAKEN + TAKEN_LATE)", example = "15")
            int taken,

            @Schema(description = "그중 늦게 먹은 회차 수 (TAKEN_LATE)", example = "1")
            int takenLate,

            @Schema(description = "안 먹음 회차 수", example = "2")
            int skipped,

            @Schema(description = "기록 없는 지난 회차 수", example = "2")
            int missed,

            @Schema(description = "이행률(%) = taken / counted, counted 0 이면 0.0", example = "78.9")
            double rate,

            @Schema(description = "이전 같은 길이 기간의 이행률. 그 기간에 센 회차가 없으면 null", example = "68.4", nullable = true)
            Double previousRate,

            @Schema(description = "복약 기록(먹음·안 먹음)을 남긴 날 수", example = "6")
            int recordDays,

            @Schema(description = "이전 같은 길이 기간에 복약 기록을 남긴 날 수 (비교 문장 3일 규칙용)", example = "5")
            int previousRecordDays,

            @ArraySchema(arraySchema = @Schema(description = "약별 이행 (센 회차가 있는 약만, 이름순)"))
            List<ScheduleAdherence> schedules,

            @ArraySchema(arraySchema = @Schema(description = "하마씨의 리포트 문장 (최대 3개, 센 회차가 없으면 빈 배열)"))
            List<String> feedback
    ) {
        public static MedicationReport of(
                List<String> activeNames,
                DoseTally current,
                DoseTally previous,
                int recordDays,
                int previousRecordDays,
                List<ScheduleAdherence> schedules,
                List<String> feedback
        ) {
            return new MedicationReport(
                    activeNames,
                    current.counted(),
                    current.takenTotal(),
                    current.takenLate(),
                    current.skipped(),
                    current.missed(),
                    current.rate(),
                    previous.counted() > 0 ? previous.rate() : null,
                    recordDays,
                    previousRecordDays,
                    schedules,
                    feedback);
        }
    }

    @Schema(description = "약별 이행")
    public record ScheduleAdherence(
            @Schema(description = "복약 스케줄 ID", example = "101")
            Long scheduleId,

            @Schema(description = "약 이름", example = "혈압약")
            String name,

            @Schema(description = "센 회차 수", example = "14")
            int counted,

            @Schema(description = "먹은 회차 수", example = "12")
            int taken,

            @Schema(description = "안 먹음 회차 수", example = "1")
            int skipped,

            @Schema(description = "기록 없는 지난 회차 수", example = "1")
            int missed,

            @Schema(description = "이행률(%)", example = "85.7")
            double rate
    ) {
        public static ScheduleAdherence of(MedicationSchedule schedule, DoseTally tally) {
            return new ScheduleAdherence(
                    schedule.getMedicationScheduleId(),
                    schedule.getName(),
                    tally.counted(),
                    tally.takenTotal(),
                    tally.skipped(),
                    tally.missed(),
                    tally.rate());
        }
    }

    // ========== 수면 ==========

    @Schema(description = "수면 (기록 날짜 = 기상 날짜)")
    public record SleepReport(
            @Schema(description = "기록한 날 수", example = "5")
            int recordDays,

            @Schema(description = "recordDays ≥ 3", example = "true")
            boolean hasEnoughData,

            @Schema(description = "평균 수면 시간(분). 기록 없으면 null", example = "430", nullable = true)
            Integer averageDurationMinutes,

            @Schema(description = "평균 취침 시각 (자정 넘김 보정). 기록 없으면 null", example = "23:40:00", nullable = true)
            LocalTime averageSleepTime,

            @Schema(description = "평균 기상 시각 (자정 넘김 보정). 기록 없으면 null", example = "06:50:00", nullable = true)
            LocalTime averageWakeTime,

            @Schema(description = "평가별 일수 (SHORT 부족 · GOOD 최적 · LONG 과다)")
            Map<SleepEvaluation, Integer> evaluationCounts,

            @Schema(description = "가장 길게 잔 날 (같으면 최근). 기록 없으면 null", nullable = true)
            SleepOnDate longest,

            @Schema(description = "가장 짧게 잔 날 (같으면 최근). 기록 없으면 null", nullable = true)
            SleepOnDate shortest,

            @Schema(description = "이전 같은 길이 기간의 평균 수면 시간(분). 기록 없으면 null", example = "470", nullable = true)
            Integer previousAverageDurationMinutes,

            @Schema(description = "이전 같은 길이 기간에 수면을 기록한 날 수 (비교 문장 3일 규칙용)", example = "4")
            int previousRecordDays,

            @ArraySchema(arraySchema = @Schema(description = "기록한 날의 수면 (날짜 오름차순, 기록 없는 날은 빠짐)"))
            List<SleepDay> records,

            @ArraySchema(arraySchema = @Schema(description = "하마씨의 리포트 문장 (최대 3개, 기록 3일 미만이면 빈 배열)"))
            List<String> feedback
    ) {
        public static SleepReport of(
                SleepStats current,
                SleepStats previous,
                List<SleepRecord> records,
                List<String> feedback
        ) {
            return new SleepReport(
                    current.recordDays(),
                    current.hasEnoughData(),
                    current.averageDurationMinutes(),
                    current.averageSleepTime(),
                    current.averageWakeTime(),
                    current.evaluationCounts(),
                    SleepOnDate.from(current.longest()),
                    SleepOnDate.from(current.shortest()),
                    previous.averageDurationMinutes(),
                    previous.recordDays(),
                    records.stream().map(SleepDay::from).toList(),
                    feedback);
        }
    }

    @Schema(description = "날짜별 수면 시간")
    public record SleepOnDate(
            @Schema(description = "기록 날짜 (기상 날짜)", example = "2026-11-27")
            LocalDate date,

            @Schema(description = "수면 시간(분)", example = "490")
            int durationMinutes
    ) {
        public static SleepOnDate from(SleepStats.DurationOnDate duration) {
            return duration == null ? null : new SleepOnDate(duration.date(), duration.durationMinutes());
        }
    }

    @Schema(description = "하루 수면 기록")
    public record SleepDay(
            @Schema(description = "기록 날짜 (기상 날짜)", example = "2026-11-29")
            LocalDate date,

            @Schema(description = "취침 시각", example = "2026-11-28T23:40:00")
            LocalDateTime sleepAt,

            @Schema(description = "기상 시각", example = "2026-11-29T07:30:00")
            LocalDateTime wakeAt,

            @Schema(description = "수면 시간(분)", example = "470")
            int durationMinutes,

            @Schema(description = "수면 평가", example = "GOOD")
            SleepEvaluation evaluation,

            @Schema(description = "개운했나요? true / false / null", example = "true", nullable = true)
            Boolean refreshed
    ) {
        public static SleepDay from(SleepRecord record) {
            return new SleepDay(
                    record.getRecordDate(),
                    record.getSleepAt(),
                    record.getWakeAt(),
                    record.getDurationMinutes(),
                    record.getEvaluation(),
                    record.getRefreshed());
        }
    }

    // ========== 증상 ==========

    @Schema(description = "증상 (하루 점수 = 그날 기록한 심각도 합, 기록 시각 04:00 기준 날짜)")
    public record SymptomReport(
            @Schema(description = "증상을 기록한 날 수", example = "4")
            int recordDays,

            @Schema(description = "recordDays ≥ 3", example = "true")
            boolean hasEnoughData,

            @Schema(description = "기간 점수 합", example = "22")
            int totalScore,

            @Schema(description = "기록한 날의 하루 점수 평균 (소수 첫째 자리). 기록 없으면 null", example = "5.5", nullable = true)
            Double averageScore,

            @Schema(description = "하루 점수가 가장 높은 날 (같으면 최근). 기록 없으면 null", nullable = true)
            DailyScore peak,

            @Schema(description = "최고점까지 하루 점수가 날마다 높아진 구간 (2일 이상일 때만). 없으면 null", nullable = true)
            DateSpan rising,

            @Schema(description = "가장 많이 기록된 증상 그룹 (\"주로 ○○ 증상이 있어요\"). 시스템 증상 기록이 없으면 null", nullable = true)
            CategorySummary mainCategory,

            @ArraySchema(arraySchema = @Schema(description = "증상 그룹별 기록 횟수·비율 (많은 순, mainCategory 와 같은 계산 - 기록한 증상 항목 수, "
                    + "직접 입력 증상은 빠짐). 그룹 증상 기록이 없으면 빈 배열"))
            List<CategoryShare> categories,

            @Schema(description = "이전 같은 길이 기간에 증상을 기록한 날 수 (비교 문장 3일 규칙용)", example = "3")
            int previousRecordDays,

            @Schema(description = "이전 같은 길이 기간의 하루 점수 평균 (소수 첫째 자리). 기록 없으면 null", example = "4.0",
                    nullable = true)
            Double previousAverageScore,

            @ArraySchema(arraySchema = @Schema(description = "자주 기록한 증상 최대 5개 (기록 횟수 → 점수 합 → 최근 기록 → 이름 순)"))
            List<TopSymptom> top,

            @ArraySchema(arraySchema = @Schema(description = "기간의 모든 날짜 (기록 없는 날은 score 0, items 빈 배열)"))
            List<DailyScore> daily,

            @ArraySchema(arraySchema = @Schema(description = "하마씨의 리포트 문장 (최대 3개, 기록 3일 미만이면 빈 배열)"))
            List<String> feedback
    ) {
        public static SymptomReport of(
                SymptomStats stats,
                SymptomStats previous,
                List<SymptomStats.CategoryCount> categories,
                List<String> feedback
        ) {
            return new SymptomReport(
                    stats.recordDays(),
                    stats.hasEnoughData(),
                    stats.totalScore(),
                    stats.averageScore(),
                    stats.peak() == null ? null : DailyScore.from(stats.peak()),
                    stats.risingRun() == null ? null : new DateSpan(stats.risingRun().from(), stats.risingRun().to()),
                    CategorySummary.from(stats.mainCategory()),
                    categories.stream().map(CategoryShare::from).toList(),
                    previous.recordDays(),
                    previous.averageScore(),
                    stats.top().stream().map(TopSymptom::from).toList(),
                    stats.daily().stream().map(DailyScore::from).toList(),
                    feedback);
        }
    }

    @Schema(description = "하루 증상 점수")
    public record DailyScore(
            @Schema(description = "날짜", example = "2026-11-29")
            LocalDate date,

            @Schema(description = "그날 심각도 합", example = "8")
            int score,

            @ArraySchema(arraySchema = @Schema(description = "그날 기록한 증상 (같은 증상은 가장 높은 심각도로 하나, 심각도 높은 순) - 점 탭 말풍선용"))
            List<DailySymptom> items
    ) {
        public static DailyScore from(SymptomStats.DailyScore day) {
            return new DailyScore(day.date(), day.score(), day.items().stream()
                    .map(item -> new DailySymptom(item.sideEffectId(), item.name(), item.degree()))
                    .toList());
        }
    }

    @Schema(description = "그날 기록한 증상")
    public record DailySymptom(
            @Schema(description = "증상 ID", example = "9")
            Long sideEffectId,

            @Schema(description = "증상 이름", example = "두통")
            String name,

            @Schema(description = "심각도 1 약함 · 2 불편함 · 3 심각함", example = "3")
            int degree
    ) {
    }

    @Schema(description = "날짜 구간 (양 끝 포함)")
    public record DateSpan(
            @Schema(description = "시작 날짜", example = "2026-11-27")
            LocalDate from,

            @Schema(description = "끝 날짜", example = "2026-11-29")
            LocalDate to
    ) {
    }

    @Schema(description = "증상 그룹")
    public record CategorySummary(
            @Schema(description = "그룹 코드", example = "PHYSICAL")
            SideEffectCategory category,

            @Schema(description = "탭 라벨", example = "신체")
            String tabLabel,

            @Schema(description = "섹션 제목", example = "신체 증상")
            String sectionTitle
    ) {
        public static CategorySummary from(SideEffectCategory category) {
            return category == null ? null
                    : new CategorySummary(category, category.getTabLabel(), category.getSectionTitle());
        }
    }

    @Schema(description = "증상 그룹별 기록 횟수·비율")
    public record CategoryShare(
            @Schema(description = "그룹 코드", example = "PHYSICAL")
            SideEffectCategory category,

            @Schema(description = "탭 라벨", example = "신체")
            String tabLabel,

            @Schema(description = "섹션 제목", example = "신체 증상")
            String sectionTitle,

            @Schema(description = "기록 횟수 (기록한 증상 항목 수)", example = "6")
            int count,

            @Schema(description = "심각도 합", example = "12")
            int totalScore,

            @Schema(description = "그룹 증상 전체 횟수 중 비율 (%, 소수 첫째 자리 - 합이 100.0 이 아닐 수 있음)", example = "60.0")
            double ratio
    ) {
        static CategoryShare from(SymptomStats.CategoryCount count) {
            return new CategoryShare(count.category(), count.category().getTabLabel(), count.category().getSectionTitle(),
                    count.count(), count.totalScore(), count.ratio());
        }
    }

    @Schema(description = "증상별 합계")
    public record TopSymptom(
            @Schema(description = "증상 ID", example = "9")
            Long sideEffectId,

            @Schema(description = "시스템 증상 code. 직접 입력 증상은 null", example = "HEADACHE", nullable = true)
            String code,

            @Schema(description = "증상 이름", example = "두통")
            String name,

            @Schema(description = "증상 그룹. 직접 입력 증상은 null", example = "PHYSICAL", nullable = true)
            SideEffectCategory category,

            @Schema(description = "기록한 횟수", example = "4")
            int count,

            @Schema(description = "심각도 합", example = "12")
            int totalScore
    ) {
        public static TopSymptom from(SymptomStats.TopSymptom top) {
            return new TopSymptom(top.sideEffectId(), top.code(), top.name(), top.category(), top.count(),
                    top.totalScore());
        }
    }

    // ========== 마음 ==========

    @Schema(description = "마음 (기분)")
    public record MoodReport(
            @Schema(description = "일기를 쓴 날 수", example = "5")
            int recordDays,

            @Schema(description = "recordDays ≥ 3", example = "true")
            boolean hasEnoughData,

            @Schema(description = "기분별 일수 (7가지 모두)")
            Map<MoodType, Integer> distribution,

            @Schema(description = "이전 같은 길이 기간에 일기를 쓴 날 수 (비교 문장 3일 규칙용)", example = "4")
            int previousRecordDays,

            @ArraySchema(arraySchema = @Schema(description = "주요 감정 최대 3개 (일수 많은 순 → 같으면 최근 기록 우선)"))
            List<MoodRank> top,

            @ArraySchema(arraySchema = @Schema(description = "1위 기분 (동률이면 모두, 최근 기록 순) — 종합 카드 얼굴 표시용, 문장과 같은 판정"))
            List<MoodType> leaders,

            @Schema(description = "여러 기분이 고르게 기록됨 (1위가 1일뿐이거나 4개 이상 동률) — true 면 이름 대신 '고르게' 표시", example = "false")
            boolean evenlyDistributed,

            @ArraySchema(arraySchema = @Schema(description = "날짜별 기분 (기록한 날만, 날짜 오름차순) - 요일 그리드용"))
            List<MoodDay> daily,

            @ArraySchema(arraySchema = @Schema(description = "하마씨의 리포트 문장 (최대 3개, 기록 3일 미만이면 빈 배열)"))
            List<String> feedback
    ) {
        /** 주요 감정 최대 개수 */
        public static final int TOP_LIMIT = 3;

        public static MoodReport of(MoodStats stats, MoodStats previous, List<String> feedback) {
            return new MoodReport(
                    stats.recordDays(),
                    stats.hasEnoughData(),
                    stats.distribution(),
                    previous.recordDays(),
                    stats.ranking().stream()
                            .limit(TOP_LIMIT)
                            .map(rank -> new MoodRank(rank.moodType(), rank.days(), rank.lastDate()))
                            .toList(),
                    stats.topMoods().stream().map(MoodStats.MoodCount::moodType).toList(),
                    stats.isEvenlyDistributed(),
                    stats.daily().stream().map(entry -> new MoodDay(entry.date(), entry.moodType())).toList(),
                    feedback);
        }
    }

    @Schema(description = "기분별 일수")
    public record MoodRank(
            @Schema(description = "기분", example = "LETHARGIC")
            MoodType moodType,

            @Schema(description = "기록한 일수", example = "3")
            int days,

            @Schema(description = "마지막으로 기록한 날", example = "2026-11-29")
            LocalDate lastDate
    ) {
    }

    @Schema(description = "날짜별 기분")
    public record MoodDay(
            @Schema(description = "날짜", example = "2026-11-29")
            LocalDate date,

            @Schema(description = "기분", example = "PEACEFUL")
            MoodType moodType
    ) {
    }
}

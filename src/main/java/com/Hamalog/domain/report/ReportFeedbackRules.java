package com.Hamalog.domain.report;

import com.Hamalog.domain.activity.LogicalDateRange;
import com.Hamalog.domain.diary.MoodType;
import com.Hamalog.domain.medication.DoseTally;
import com.Hamalog.domain.report.MoodStats.MoodCount;
import com.Hamalog.domain.report.SymptomStats.TopSymptom;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * "하마씨의 리포트" 문장 규칙 (D15: LLM 없이 규칙 기반 템플릿)
 *
 * <h3>공통 원칙 (ux report.md 문장 규칙, writing.md §5 건강 문구)</h3>
 * <ul>
 *   <li>사실 → 변화 → (있으면) 다음 행동 순서, 영역마다 최대 2문장</li>
 *   <li>평가·훈계·재촉 금지, 진단·원인 추정 금지("약 때문에" 같은 말 없음), 감정은 이름 그대로</li>
 *   <li>정보 문장이므로 시스템 목소리(해요체), 느낌표 없음</li>
 *   <li>영역 기록일이 3일 미만이면 문장 없음 (앱은 "아직 기록이 충분하지 않아요" 화면)</li>
 * </ul>
 *
 * <h3>규칙 표</h3>
 * <pre>
 * 영역  | 1문장 (사실)                                     | 2문장 (변화 / 다음 행동, 위에서부터 첫 번째)
 * 복약  | 셀 회차 0 → 없음                                 | 먹은 비율이 이전 기간보다 10%p 이상 차이 → RATE_UP / RATE_DOWN
 *       | 먹음 0 → NOT_TAKEN                              | 최근 7일 안에 기록 없는 회차(MISSED) → BACKFILL_HINT
 *       | 전부 먹음 → ALL_TAKEN, 그 밖 → TAKEN             | (NOT_TAKEN 이면 비율 변화 대신 BACKFILL_HINT 만)
 * 수면  | 매일 기록 → AVERAGE_ALL_DAYS, 아니면 AVERAGE      | 이전 기간도 3일 이상 기록 && 평균 차이 30분 이상 → LONGER / SHORTER
 * 증상  | 매일 기록 → AVERAGE_ALL_DAYS, 아니면 AVERAGE      | 최고점까지 이틀 이상 점수가 오름 → TOP_RISING, 아니면 TOP
 * 마음  | 최다 기분 1개 → TOP, 동률 → TOP_TIE               | 이전 기간도 3일 이상 && 이전 최다 기분(1개)이 이번 최다에 없음 → PREVIOUS_TOP
 * </pre>
 */
public final class ReportFeedbackRules {

    /** 복약: 이전 기간 대비 먹은 비율 차이(%p)가 이 이상이면 변화 문장 */
    public static final int MEDICATION_RATE_CHANGE_THRESHOLD = 10;

    /** 수면: 이전 기간 대비 평균 수면 시간 차이(분)가 이 이상이면 변화 문장 */
    public static final int SLEEP_CHANGE_THRESHOLD_MINUTES = 15;

    /** 증상 점수가 이 일수 이상 계속 오르면 상담 안내를 덧붙인다 */
    static final int RISING_CONSULT_MIN_DAYS = 3;

    private static final Pattern TOKEN = Pattern.compile("\\{([^{}]+)}");

    private ReportFeedbackRules() {
    }

    /**
     * 문장 템플릿. {이름} 은 값, {이에요}·{이고}·{이} 는 바로 앞 글자의 받침에 맞춘 조사
     */
    public enum Template {
        // 복약
        MEDICATION_ALL_TAKEN("지난 {days}일 동안 예정된 {counted}번을 모두 먹었어요."),
        MEDICATION_TAKEN("지난 {days}일 동안 예정된 {counted}번 중 {taken}번 먹었어요."),
        MEDICATION_NOT_TAKEN("지난 {days}일 동안 먹었다고 기록한 약이 아직 없어요."),
        MEDICATION_RATE_UP("그 전 {days}일({prevRate}%)보다 먹은 비율이 늘었어요."),
        MEDICATION_RATE_DOWN("그 전 {days}일({prevRate}%)보다 먹은 비율이 줄었어요."),
        MEDICATION_BACKFILL_HINT("아직 기록이 없는 약은 7일 안이라면 홈 달력에서 날짜를 골라 기록할 수 있어요."),

        // 수면
        SLEEP_AVERAGE_ALL_DAYS("지난 {days}일 동안 하루 평균 {duration} 잤고, "
                + "대체로 {sleepTime}에 잠들어 {wakeTime}에 일어났어요."),
        SLEEP_AVERAGE("지난 {days}일 중 기록한 {recordDays}일 동안 하루 평균 {duration} 잤고, "
                + "대체로 {sleepTime}에 잠들어 {wakeTime}에 일어났어요."),
        SLEEP_LONGER("그 전 {days}일({prevDuration})보다 평균 {diff} 길게 잤어요."),
        SLEEP_SHORTER("그 전 {days}일({prevDuration})보다 평균 {diff} 짧게 잤어요."),
        SLEEP_SIMILAR("그 전 {days}일({prevDuration}){과} 비슷하게 잤어요."),

        // 증상
        SYMPTOM_AVERAGE_ALL_DAYS("지난 {days}일 동안 하루 평균 증상 점수는 {score}점이에요."),
        SYMPTOM_AVERAGE("지난 {days}일 중 증상을 기록한 {recordDays}일의 평균 점수는 {score}점이에요."),
        SYMPTOM_TOP("가장 자주 기록한 증상은 {name}{이에요}. {count}번 기록했어요."),
        SYMPTOM_RISING("{risingFrom}부터 증상 점수가 계속 높아졌어요."),
        SYMPTOM_RISING_CONSULT("{risingFrom}부터 증상 점수가 계속 높아졌어요. 증상이 이어지면 의사나 약사와 상담해 보세요."),

        // 마음
        MOOD_TOP("지난 {days}일 동안 가장 많이 기록한 기분은 {mood}{이에요}. {count}일 기록했어요."),
        MOOD_TOP_TIE2("지난 {days}일 동안 {moodA}{과} {moodB}{이} {count}일씩 가장 많았어요."),
        MOOD_TOP_TIE3("지난 {days}일 동안 {moodA}·{moodB}·{moodC}{이} {count}일씩 가장 많았어요."),
        MOOD_EVEN("지난 {days}일 동안 여러 기분이 고르게 기록됐어요."),
        MOOD_PREVIOUS_TOP("그 전 {days}일에는 {mood}{이} 가장 많았어요.");

        private final String pattern;

        Template(String pattern) {
            this.pattern = pattern;
        }

        public String getPattern() {
            return pattern;
        }

        /**
         * 템플릿 채우기 - 값은 다시 해석하지 않으므로 이름에 중괄호가 있어도 안전하다
         *
         * @throws IllegalArgumentException 템플릿의 값이 없을 때
         */
        public String render(Map<String, String> values) {
            Matcher matcher = TOKEN.matcher(pattern);
            StringBuilder out = new StringBuilder();
            int last = 0;
            while (matcher.find()) {
                out.append(pattern, last, matcher.start());
                String key = matcher.group(1);
                if (isParticle(key)) {
                    out.append(KoreanParticle.fromToken(key).after(out));
                } else {
                    String value = values.get(key);
                    if (value == null) {
                        throw new IllegalArgumentException(name() + " 템플릿 값 없음: " + key);
                    }
                    out.append(value);
                }
                last = matcher.end();
            }
            return out.append(pattern.substring(last)).toString();
        }

        private static boolean isParticle(String key) {
            for (KoreanParticle particle : KoreanParticle.values()) {
                if (particle.token().equals(key)) {
                    return true;
                }
            }
            return false;
        }
    }

    /**
     * 선택된 규칙과 완성된 문장
     */
    public record Feedback(Template template, String text) {
    }

    // ========== 복약 ==========

    /**
     * 복약 문장
     *
     * @param days         기간 일수
     * @param current      이번 기간 회차 집계
     * @param previous     이전 같은 길이 기간 회차 집계
     * @param recentMissed 최근 7일(소급 기록 가능 기간, D8) 안의 기록 없는 회차 수
     */
    public static List<Feedback> medication(int days, DoseTally current, DoseTally previous, int recentMissed) {
        if (current.counted() == 0) {
            return List.of();
        }
        Map<String, String> values = values("days", days, "counted", current.counted(), "taken", current.takenTotal());
        List<Feedback> feedback = new ArrayList<>();

        if (current.takenTotal() == 0) {
            feedback.add(feedback(Template.MEDICATION_NOT_TAKEN, values));
            if (recentMissed > 0) {
                feedback.add(feedback(Template.MEDICATION_BACKFILL_HINT, values));
            }
            return feedback;
        }
        feedback.add(feedback(current.takenTotal() == current.counted()
                ? Template.MEDICATION_ALL_TAKEN : Template.MEDICATION_TAKEN, values));

        if (previous.counted() > 0) {
            int diff = (int) Math.round(current.rate() - previous.rate());
            if (Math.abs(diff) >= MEDICATION_RATE_CHANGE_THRESHOLD) {
                // 차이를 '%'로 쓰면 실제로는 %p 라 부정확하다 → 그 전 기간 값을 괄호로 보여준다
                values.put("prevRate", ReportText.score(previous.rate()));
                feedback.add(feedback(diff > 0 ? Template.MEDICATION_RATE_UP : Template.MEDICATION_RATE_DOWN, values));
                return feedback;
            }
        }
        if (recentMissed > 0) {
            feedback.add(feedback(Template.MEDICATION_BACKFILL_HINT, values));
        }
        return feedback;
    }

    // ========== 수면 ==========

    public static List<Feedback> sleep(int days, SleepStats current, SleepStats previous) {
        if (!current.hasEnoughData()) {
            return List.of();
        }
        Map<String, String> values = values(
                "days", days,
                "recordDays", current.recordDays(),
                "duration", ReportText.duration(current.averageDurationMinutes()),
                "sleepTime", ReportText.sentenceTime(current.averageSleepTime()),
                "wakeTime", ReportText.sentenceTime(current.averageWakeTime()));
        List<Feedback> feedback = new ArrayList<>();
        feedback.add(feedback(current.recordDays() >= days
                ? Template.SLEEP_AVERAGE_ALL_DAYS : Template.SLEEP_AVERAGE, values));

        if (previous.hasEnoughData()) {
            int diff = current.averageDurationMinutes() - previous.averageDurationMinutes();
            values.put("prevDuration", ReportText.duration(previous.averageDurationMinutes()));
            if (Math.abs(diff) >= SLEEP_CHANGE_THRESHOLD_MINUTES) {
                values.put("diff", ReportText.duration(Math.abs(diff)));
                feedback.add(feedback(diff > 0 ? Template.SLEEP_LONGER : Template.SLEEP_SHORTER, values));
            } else {
                // 15분 미만 차이는 '비슷해요' (report.md: 수면 15분 미만이면 비슷)
                feedback.add(feedback(Template.SLEEP_SIMILAR, values));
            }
        }
        return feedback;
    }

    // ========== 증상 ==========

    /**
     * @param today 날짜 표기 기준 (올해가 아니면 연도를 붙임)
     */
    public static List<Feedback> symptom(int days, SymptomStats current, LocalDate today) {
        if (!current.hasEnoughData()) {
            return List.of();
        }
        TopSymptom top = current.topSymptom();
        Map<String, String> values = values(
                "days", days,
                "recordDays", current.recordDays(),
                "score", ReportText.score(current.averageScore()),
                "name", top.name(),
                "count", top.count());
        List<Feedback> feedback = new ArrayList<>();
        feedback.add(feedback(current.recordDays() >= days
                ? Template.SYMPTOM_AVERAGE_ALL_DAYS : Template.SYMPTOM_AVERAGE, values));

        feedback.add(feedback(Template.SYMPTOM_TOP, values));

        LogicalDateRange rising = current.risingRun();
        if (rising != null) {
            values.put("risingFrom", ReportText.date(rising.from(), today));
            long risingDays = java.time.temporal.ChronoUnit.DAYS.between(rising.from(), rising.to()) + 1;
            feedback.add(feedback(risingDays >= RISING_CONSULT_MIN_DAYS
                    ? Template.SYMPTOM_RISING_CONSULT : Template.SYMPTOM_RISING, values));
        }
        return feedback;
    }

    // ========== 마음 ==========

    public static List<Feedback> mood(int days, MoodStats current, MoodStats previous) {
        if (!current.hasEnoughData()) {
            return List.of();
        }
        List<MoodCount> tops = current.topMoods();
        Map<String, String> values = values(
                "days", days,
                "count", tops.get(0).days(),
                "mood", label(tops.get(0).moodType()));
        for (int i = 0; i < Math.min(tops.size(), 3); i++) {
            values.put("mood" + (char) ('A' + i), label(tops.get(i).moodType()));
        }
        List<Feedback> feedback = new ArrayList<>();
        feedback.add(feedback(moodTopTemplate(tops), values));

        if (previous.hasEnoughData() && previous.topMoods().size() == 1) {
            MoodType previousTop = previous.topMoods().get(0).moodType();
            boolean stillTop = tops.stream().anyMatch(count -> count.moodType() == previousTop);
            if (!stillTop) {
                values.put("mood", label(previousTop));
                feedback.add(feedback(Template.MOOD_PREVIOUS_TOP, values));
            }
        }
        return feedback;
    }

    /**
     * 1위가 1일뿐이거나 4개 이상 동률이면 이름을 나열하지 않는다 (화면 그리드가 분포를 보여줌)
     */
    private static Template moodTopTemplate(List<MoodCount> tops) {
        if (MoodStats.isEvenlyDistributed(tops)) {
            return Template.MOOD_EVEN;
        }
        return switch (tops.size()) {
            case 1 -> Template.MOOD_TOP;
            case 2 -> Template.MOOD_TOP_TIE2;
            default -> Template.MOOD_TOP_TIE3;
        };
    }

    // ========== 도우미 ==========

    /**
     * 문장 목록에서 글만 꺼내기
     */
    public static List<String> texts(List<Feedback> feedback) {
        return feedback.stream().map(Feedback::text).toList();
    }

    private static String label(MoodType moodType) {
        return moodType.getDescription();
    }

    private static Feedback feedback(Template template, Map<String, String> values) {
        return new Feedback(template, template.render(values));
    }

    private static Map<String, String> values(Object... keyValues) {
        Map<String, String> values = new HashMap<>();
        for (int i = 0; i < keyValues.length; i += 2) {
            values.put((String) keyValues[i], String.valueOf(keyValues[i + 1]));
        }
        return values;
    }
}

package com.Hamalog.domain.medication;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

@DisplayName("회차 순번 (홈 '(n/전체)')")
class MedicationScheduleDoseIndexTest {

    private static final LocalDate START = LocalDate.of(2026, 11, 20);

    private MedicationSchedule schedule(int days) {
        return new MedicationSchedule(null, "타이레놀", null, null, null, START, days, 3, AlarmType.SOUND);
    }

    @Test
    @DisplayName("시작일·하루 안 순서대로 1부터 센다 (기록과 무관)")
    void indexBySchedulePosition() {
        MedicationSchedule s = schedule(7);
        MedicationTime morning = s.addMedicationTime(LocalTime.of(8, 0));
        MedicationTime lunch = s.addMedicationTime(LocalTime.of(13, 0));
        MedicationTime evening = s.addMedicationTime(LocalTime.of(19, 0));

        assertThat(s.getTotalDoseCount()).isEqualTo(21);
        assertThat(s.doseIndexOf(START, morning)).isEqualTo(1);
        assertThat(s.doseIndexOf(START, evening)).isEqualTo(3);
        assertThat(s.doseIndexOf(START.plusDays(1), lunch)).isEqualTo(5);
        assertThat(s.doseIndexOf(START.plusDays(6), evening)).isEqualTo(21);
    }

    @Test
    @DisplayName("04:00 이전 시각은 그 날의 마지막 회차로 센다")
    void lateNightTimeIsLastOfDay() {
        MedicationSchedule s = schedule(3);
        MedicationTime night = s.addMedicationTime(LocalTime.of(1, 0));
        MedicationTime morning = s.addMedicationTime(LocalTime.of(9, 0));

        assertThat(s.doseIndexOf(START, morning)).isEqualTo(1);
        assertThat(s.doseIndexOf(START, night)).isEqualTo(2);
    }

    @Test
    @DisplayName("삭제된 시각은 삭제 전 회차까지 센다 (그 회차의 복용 기록도 누적 횟수에 남으므로 n/전체 가 맞는다)")
    void deletedTimeCountsUntilDeletion() {
        MedicationSchedule s = schedule(5);
        MedicationTime morning = s.addMedicationTime(LocalTime.of(8, 0));
        MedicationTime evening = s.addMedicationTime(LocalTime.of(20, 0));
        // 11-22 12:00 삭제 → 아침 회차는 20·21·22일 3번, 저녁은 5번
        morning.delete(LocalDateTime.of(2026, 11, 22, 12, 0));

        assertThat(s.getTotalDoseCount()).isEqualTo(8);
        // 22일 저녁 전: 아침 3 + 저녁 2
        assertThat(s.doseIndexOf(START.plusDays(2), evening)).isEqualTo(6);
        assertThat(s.doseIndexOf(START.plusDays(4), evening)).isEqualTo(8);
    }

    @Test
    @DisplayName("복용 중에 추가한 시각은 추가한 날부터 센다 (예전: 처방일수 × 시각 수라 끝까지 먹어도 n/전체 에 못 닿음)")
    void addedTimeCountsFromEffectiveDate() {
        MedicationSchedule s = schedule(7);
        MedicationTime morning = s.addMedicationTime(LocalTime.of(8, 0));
        MedicationTime evening = new MedicationTime(s, LocalTime.of(20, 0), START.plusDays(3));
        s.getMedicationTimes().add(evening);

        // 아침 7 + 저녁 4 (23~26일)
        assertThat(s.getTotalDoseCount()).isEqualTo(11);
        assertThat(s.doseIndexOf(START.plusDays(3), morning)).isEqualTo(4);
        assertThat(s.doseIndexOf(START.plusDays(3), evening)).isEqualTo(5);
        assertThat(s.doseIndexOf(START.plusDays(6), evening)).isEqualTo(11);
    }

    @Test
    @DisplayName("복용을 끝내면 끝낸 시각 전 회차까지만 센다")
    void finishedCountsUntilFinish() {
        MedicationSchedule s = schedule(7);
        s.addMedicationTime(LocalTime.of(8, 0));
        s.addMedicationTime(LocalTime.of(20, 0));
        s.finish(LocalDateTime.of(2026, 11, 22, 12, 0));

        // 20·21일 2회씩 + 22일 아침
        assertThat(s.getTotalDoseCount()).isEqualTo(5);
    }

    @Test
    @DisplayName("hasDose: 기간·적용일·삭제·끝내기 규칙 (회차 조회·기록 검증·횟수의 공통 규칙)")
    void hasDoseRules() {
        MedicationSchedule s = schedule(7);
        MedicationTime morning = s.addMedicationTime(LocalTime.of(8, 0));
        MedicationTime added = new MedicationTime(s, LocalTime.of(20, 0), START.plusDays(2));
        s.getMedicationTimes().add(added);

        assertThat(s.hasDose(morning, START.minusDays(1))).as("시작 전").isFalse();
        assertThat(s.hasDose(morning, START.plusDays(7))).as("종료 후").isFalse();
        assertThat(s.hasDose(added, START.plusDays(1))).as("적용일 전").isFalse();
        assertThat(s.hasDose(added, START.plusDays(2))).isTrue();

        s.finish(LocalDateTime.of(2026, 11, 23, 9, 0));
        assertThat(s.hasDose(morning, START.plusDays(3))).as("끝낸 날 08:00 은 끝내기 전").isTrue();
        assertThat(s.hasDose(added, START.plusDays(3))).as("끝낸 날 20:00 은 끝낸 뒤").isFalse();
        assertThat(s.hasDose(morning, START.plusDays(4))).isFalse();
    }

    @Test
    @DisplayName("한 번 펼쳐 정렬한 순번·전체가 '모든 시각 행 × 처방 기간 전체' 계산과 같다 - 지운 행·끝낸 날·04:00 전 시각·기록 포함")
    void expandOnceMatchesBruteForce() {
        MedicationSchedule s = schedule(30);
        MedicationTime oldMorning = time(s, 1L, LocalTime.of(8, 0), null);
        oldMorning.delete(LocalDateTime.of(2026, 11, 24, 12, 0)); // 바꾼 날 (그날 08:00 은 기록)
        MedicationTime morning = time(s, 2L, LocalTime.of(9, 0), LocalDate.of(2026, 11, 25));
        morning.delete(LocalDateTime.of(2026, 11, 29, 4, 0));
        MedicationTime laterMorning = time(s, 3L, LocalTime.of(9, 30), LocalDate.of(2026, 11, 29));
        MedicationTime night = time(s, 4L, LocalTime.of(1, 0), null);
        MedicationTime evening = time(s, 5L, LocalTime.of(20, 0), null);
        for (int k = 0; k < 40; k++) { // 같은 날 만들었다 지운 행이 쌓인 경우
            time(s, 100L + k, LocalTime.of(21, k), LocalDate.of(2026, 11, 26))
                    .delete(LocalDateTime.of(2026, 11, 26, 4, 0));
        }
        s.finish(LocalDateTime.of(2026, 12, 5, 15, 0));
        List<ScheduleDoseProgress.RecordedDose> records = List.of(
                new ScheduleDoseProgress.RecordedDose(1L, LocalDate.of(2026, 11, 24), true),
                new ScheduleDoseProgress.RecordedDose(5L, LocalDate.of(2026, 12, 5), true), // 끝낸 뒤 회차 미리 기록
                new ScheduleDoseProgress.RecordedDose(4L, LocalDate.of(2026, 12, 1), false));
        Set<String> recorded = Set.of("1@2026-11-24", "5@2026-12-05", "4@2026-12-01");

        ScheduleDoseProgress progress = ScheduleDoseProgress.of(s, records);

        int bruteTotal = 0;
        for (MedicationTime t : s.getMedicationTimes()) {
            for (LocalDate d = s.getStartOfAd(); !d.isAfter(s.getEndDate()); d = d.plusDays(1)) {
                if (s.hasDose(t, d, recorded.contains(t.getMedicationTimeId() + "@" + d))) {
                    bruteTotal++;
                }
            }
        }
        assertThat(progress.totalCount()).isEqualTo(bruteTotal).isPositive();
        for (MedicationTime t : List.of(oldMorning, morning, laterMorning, night, evening)) {
            for (LocalDate d = s.getStartOfAd(); !d.isAfter(s.getEndDate()); d = d.plusDays(1)) {
                assertThat(progress.indexOf(d, t)).as("%s %s", t.getTakeTime(), d)
                        .isEqualTo(bruteIndex(s, recorded, d, t));
            }
        }
    }

    private static MedicationTime time(MedicationSchedule s, long id, LocalTime at, LocalDate effectiveFrom) {
        MedicationTime time = s.addMedicationTime(at);
        ReflectionTestUtils.setField(time, "medicationTimeId", id);
        ReflectionTestUtils.setField(time, "effectiveFrom", effectiveFrom);
        return time;
    }

    private static int bruteIndex(MedicationSchedule s, Set<String> recorded, LocalDate date, MedicationTime time) {
        LocalDateTime target = DosePolicy.plannedAt(date, time.getTakeTime());
        int before = 0;
        for (MedicationTime other : s.getMedicationTimes()) {
            for (LocalDate d = s.getStartOfAd(); !d.isAfter(s.getEndDate()); d = d.plusDays(1)) {
                LocalDateTime plannedAt = DosePolicy.plannedAt(d, other.getTakeTime());
                boolean earlier = plannedAt.isBefore(target) || (plannedAt.equals(target) && other != time
                        && other.getMedicationTimeId() < time.getMedicationTimeId());
                if (earlier && s.hasDose(other, d, recorded.contains(other.getMedicationTimeId() + "@" + d))) {
                    before++;
                }
            }
        }
        return before + 1;
    }
}

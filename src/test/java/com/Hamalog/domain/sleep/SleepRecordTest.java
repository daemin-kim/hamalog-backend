package com.Hamalog.domain.sleep;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.Hamalog.domain.member.Member;
import java.time.LocalDate;
import java.time.LocalDateTime;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.util.ReflectionTestUtils;

@DisplayName("수면 기록 도메인 테스트")
class SleepRecordTest {

    private static Member member(long memberId) {
        Member member = Member.builder()
                .loginId("sleep@hamalog.com").password("pw").name("수면").nickName("수면")
                .phoneNumber("01000000000").birth(LocalDate.of(1990, 1, 1)).createdAt(LocalDateTime.now())
                .build();
        ReflectionTestUtils.setField(member, "memberId", memberId);
        return member;
    }

    @Nested
    @DisplayName("수면 평가")
    class Evaluation {

        @ParameterizedTest(name = "{0}분 → {1}")
        @CsvSource({
                "1, SHORT",
                "300, SHORT",      // 정확히 5시간 → 부족 (AC-SLEEP-02)
                "301, GOOD",
                "450, GOOD",       // 7시간 30분 → 최적 (AC-SLEEP-01)
                "509, GOOD",
                "510, LONG",       // 정확히 8시간 30분 → 과다 (AC-SLEEP-02)
                "1440, LONG"
        })
        @DisplayName("경계값: 부족 ≤ 300분, 과다 ≥ 510분")
        void boundaries(int minutes, SleepEvaluation expected) {
            assertThat(SleepEvaluation.from(minutes)).isEqualTo(expected);
        }
    }

    @Nested
    @DisplayName("생성")
    class Create {

        @Test
        @DisplayName("성공: 자정을 넘긴 수면 - 기록 날짜는 기상 날짜, 수면 시간·평가 계산")
        void success_overMidnight() {
            // given: 취침 오후 11:30, 기상 오전 7:00 (AC-SLEEP-01)
            LocalDateTime sleepAt = LocalDateTime.of(2026, 11, 28, 23, 30);
            LocalDateTime wakeAt = LocalDateTime.of(2026, 11, 29, 7, 0);

            // when
            SleepRecord record = new SleepRecord(member(1L), sleepAt, wakeAt, true);

            // then
            assertThat(record.getRecordDate()).isEqualTo(LocalDate.of(2026, 11, 29));
            assertThat(record.getDurationMinutes()).isEqualTo(450);
            assertThat(record.getEvaluation()).isEqualTo(SleepEvaluation.GOOD);
            assertThat(record.getRefreshed()).isTrue();
            assertThat(record.isOwnedBy(1L)).isTrue();
            assertThat(record.isOwnedBy(2L)).isFalse();
        }

        @Test
        @DisplayName("성공: 초는 버리고 분 단위로 저장")
        void success_truncatesSeconds() {
            SleepRecord record = new SleepRecord(member(1L),
                    LocalDateTime.of(2026, 11, 28, 23, 40, 59),
                    LocalDateTime.of(2026, 11, 29, 7, 30, 10), null);

            assertThat(record.getSleepAt()).isEqualTo(LocalDateTime.of(2026, 11, 28, 23, 40));
            assertThat(record.getWakeAt()).isEqualTo(LocalDateTime.of(2026, 11, 29, 7, 30));
            assertThat(record.getDurationMinutes()).isEqualTo(470);
            assertThat(record.getRefreshed()).isNull();
        }

        @Test
        @DisplayName("성공: 정확히 24시간은 허용")
        void success_exactly24Hours() {
            LocalDateTime sleepAt = LocalDateTime.of(2026, 11, 28, 7, 0);
            assertThat(SleepRecord.isValidPeriod(sleepAt, sleepAt.plusHours(24))).isTrue();
        }

        @Test
        @DisplayName("실패: 기상 ≤ 취침, 24시간 초과, null")
        void fail_invalidPeriods() {
            LocalDateTime sleepAt = LocalDateTime.of(2026, 11, 28, 23, 0);

            assertThat(SleepRecord.isValidPeriod(sleepAt, sleepAt)).isFalse();
            assertThat(SleepRecord.isValidPeriod(sleepAt, sleepAt.minusMinutes(10))).isFalse();
            assertThat(SleepRecord.isValidPeriod(sleepAt, sleepAt.plusSeconds(30))).isFalse();
            assertThat(SleepRecord.isValidPeriod(sleepAt, sleepAt.plusHours(24).plusMinutes(1))).isFalse();
            assertThat(SleepRecord.isValidPeriod(null, sleepAt)).isFalse();
            assertThatThrownBy(() -> new SleepRecord(member(1L), sleepAt, sleepAt, null))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    @DisplayName("수정: 기상 날짜가 바뀌면 기록 날짜·수면 시간도 바뀐다")
    void update_recalculates() {
        // given
        SleepRecord record = new SleepRecord(member(1L),
                LocalDateTime.of(2026, 11, 28, 23, 0), LocalDateTime.of(2026, 11, 29, 6, 0), true);

        // when
        record.update(LocalDateTime.of(2026, 11, 30, 2, 0), LocalDateTime.of(2026, 11, 30, 6, 0), null);

        // then
        assertThat(record.getRecordDate()).isEqualTo(LocalDate.of(2026, 11, 30));
        assertThat(record.getDurationMinutes()).isEqualTo(240);
        assertThat(record.getEvaluation()).isEqualTo(SleepEvaluation.SHORT);
        assertThat(record.getRefreshed()).isNull();
    }

    @Test
    @DisplayName("D39: 04:00 전에 일어나면 기록 날짜는 전날 (앱의 하루 = 04:00 ~ 다음날 03:59)")
    void recordDateUsesLogicalDay() {
        org.assertj.core.api.Assertions.assertThat(
                SleepRecord.recordDateOf(java.time.LocalDateTime.of(2026, 11, 29, 3, 59)))
                .isEqualTo(java.time.LocalDate.of(2026, 11, 28));
        org.assertj.core.api.Assertions.assertThat(
                SleepRecord.recordDateOf(java.time.LocalDateTime.of(2026, 11, 29, 4, 0)))
                .isEqualTo(java.time.LocalDate.of(2026, 11, 29));
    }
}

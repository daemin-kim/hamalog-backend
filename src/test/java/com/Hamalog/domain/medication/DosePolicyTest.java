package com.Hamalog.domain.medication;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

@DisplayName("DosePolicy 복용 회차 시간 규칙 테스트")
class DosePolicyTest {

    private static final LocalDate D = LocalDate.of(2026, 11, 29);
    private final DosePolicy policy = DosePolicy.defaultPolicy();

    private static MedicationRecord taken(LocalDateTime takenAt) {
        return new MedicationRecord(null, null, D, true, takenAt);
    }

    @Nested
    @DisplayName("논리적 날짜 (04:00 기준)")
    class LogicalDate {

        @Test
        @DisplayName("03:59 는 전날, 04:00 은 당일")
        void dayStartBoundary() {
            assertThat(DosePolicy.logicalDateOf(D.atTime(3, 59, 59))).isEqualTo(D.minusDays(1));
            assertThat(DosePolicy.logicalDateOf(D.atTime(4, 0))).isEqualTo(D);
        }

        @Test
        @DisplayName("자정 직후(00:00)는 전날, 23:59 는 당일")
        void aroundMidnight() {
            assertThat(DosePolicy.logicalDateOf(D.atStartOfDay())).isEqualTo(D.minusDays(1));
            assertThat(DosePolicy.logicalDateOf(D.atTime(23, 59, 59))).isEqualTo(D);
        }

        @Test
        @DisplayName("04:00 이전 복용 시각의 예정 일시는 다음 날짜, 04:00 부터는 당일")
        void plannedAt() {
            assertThat(DosePolicy.plannedAt(D, LocalTime.of(1, 0))).isEqualTo(D.plusDays(1).atTime(1, 0));
            assertThat(DosePolicy.plannedAt(D, LocalTime.of(3, 59))).isEqualTo(D.plusDays(1).atTime(3, 59));
            assertThat(DosePolicy.plannedAt(D, LocalTime.of(4, 0))).isEqualTo(D.atTime(4, 0));
            assertThat(DosePolicy.plannedAt(D, LocalTime.of(23, 30))).isEqualTo(D.atTime(23, 30));
        }

        @Test
        @DisplayName("예정 일시의 논리적 날짜는 다시 회차 날짜가 된다 (01:00 회차 → 전날)")
        void roundTrip() {
            LocalDateTime plannedAt = DosePolicy.plannedAt(D, LocalTime.of(1, 0));
            assertThat(DosePolicy.logicalDateOf(plannedAt)).isEqualTo(D);
        }
    }

    @Nested
    @DisplayName("기록 없는 회차 상태")
    class WithoutRecord {

        private final LocalDateTime plannedAt = D.atTime(9, 0);

        @Test
        @DisplayName("예정 시각 전이면 UPCOMING")
        void upcoming() {
            assertThat(policy.resolveStatus(plannedAt, null, plannedAt.minusSeconds(1))).isEqualTo(DoseStatus.UPCOMING);
        }

        @Test
        @DisplayName("정확히 예정 시각이면 DUE")
        void dueAtPlannedTime() {
            assertThat(policy.resolveStatus(plannedAt, null, plannedAt)).isEqualTo(DoseStatus.DUE);
        }

        @Test
        @DisplayName("정확히 +2시간이면 아직 DUE, 1초 지나면 MISSED")
        void graceBoundary() {
            assertThat(policy.resolveStatus(plannedAt, null, plannedAt.plusHours(2))).isEqualTo(DoseStatus.DUE);
            assertThat(policy.resolveStatus(plannedAt, null, plannedAt.plusHours(2).plusSeconds(1)))
                    .isEqualTo(DoseStatus.MISSED);
        }

        @Test
        @DisplayName("자정을 넘기는 회차: 23:30 회차는 다음날 01:30 까지 DUE, 01:00 회차는 전날 밤엔 UPCOMING")
        void acrossMidnight() {
            LocalDateTime lateNight = D.atTime(23, 30);
            assertThat(policy.resolveStatus(lateNight, null, D.plusDays(1).atTime(1, 30))).isEqualTo(DoseStatus.DUE);
            assertThat(policy.resolveStatus(lateNight, null, D.plusDays(1).atTime(1, 31))).isEqualTo(DoseStatus.MISSED);

            LocalDateTime earlyMorning = DosePolicy.plannedAt(D, LocalTime.of(1, 0));
            assertThat(policy.resolveStatus(earlyMorning, null, D.atTime(23, 0))).isEqualTo(DoseStatus.UPCOMING);
            assertThat(policy.resolveStatus(earlyMorning, null, D.plusDays(1).atTime(3, 1)))
                    .isEqualTo(DoseStatus.MISSED);
        }
    }

    @Nested
    @DisplayName("기록 있는 회차 상태")
    class WithRecord {

        private final LocalDateTime plannedAt = D.atTime(9, 0);
        private final LocalDateTime now = D.atTime(20, 0);

        @Test
        @DisplayName("정확히 +2시간에 복용하면 TAKEN, 1초 늦으면 TAKEN_LATE")
        void lateBoundary() {
            assertThat(policy.resolveStatus(plannedAt, taken(plannedAt.plusHours(2)), now)).isEqualTo(DoseStatus.TAKEN);
            assertThat(policy.resolveStatus(plannedAt, taken(plannedAt.plusHours(2).plusSeconds(1)), now))
                    .isEqualTo(DoseStatus.TAKEN_LATE);
        }

        @Test
        @DisplayName("예정 시각 전에 미리 먹어도 TAKEN")
        void takenEarly() {
            assertThat(policy.resolveStatus(plannedAt, taken(plannedAt.minusHours(3)), plannedAt.minusHours(2)))
                    .isEqualTo(DoseStatus.TAKEN);
        }

        @Test
        @DisplayName("복용 시각이 없는 과거 기록은 TAKEN")
        void takenWithoutTime() {
            assertThat(policy.resolveStatus(plannedAt, taken(null), now)).isEqualTo(DoseStatus.TAKEN);
        }

        @Test
        @DisplayName("안 먹음 기록은 시각과 관계없이 SKIPPED")
        void skipped() {
            MedicationRecord skipped = new MedicationRecord(null, null, D, false, null);
            assertThat(policy.resolveStatus(plannedAt, skipped, plannedAt.minusHours(1))).isEqualTo(DoseStatus.SKIPPED);
            assertThat(policy.resolveStatus(plannedAt, skipped, now)).isEqualTo(DoseStatus.SKIPPED);
        }
    }

    @Nested
    @DisplayName("복용 인정 시간 설정")
    class GracePeriod {

        @Test
        @DisplayName("인정 시간을 30분으로 바꾸면 경계도 30분")
        void customGrace() {
            DosePolicy thirtyMinutes = new DosePolicy(Duration.ofMinutes(30));
            LocalDateTime plannedAt = D.atTime(9, 0);

            assertThat(thirtyMinutes.getGracePeriod()).isEqualTo(Duration.ofMinutes(30));
            assertThat(thirtyMinutes.resolveStatus(plannedAt, null, D.atTime(9, 30))).isEqualTo(DoseStatus.DUE);
            assertThat(thirtyMinutes.resolveStatus(plannedAt, null, D.atTime(9, 31))).isEqualTo(DoseStatus.MISSED);
        }

        @Test
        @DisplayName("음수·null 인정 시간은 거부")
        void invalidGrace() {
            assertThatThrownBy(() -> new DosePolicy(Duration.ofMinutes(-1))).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> new DosePolicy(null)).isInstanceOf(IllegalArgumentException.class);
        }
    }
}

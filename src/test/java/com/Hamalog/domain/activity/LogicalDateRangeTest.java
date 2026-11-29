package com.Hamalog.domain.activity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

@DisplayName("논리적 날짜 구간 테스트")
class LogicalDateRangeTest {

    private static final LocalDate D = LocalDate.of(2026, 11, 29);

    @Nested
    @DisplayName("하루 경계 (04:00)")
    class DayBoundary {

        @Test
        @DisplayName("03:59 는 전날, 04:00 은 그날")
        void boundary() {
            assertThat(LogicalDateRange.logicalDateOf(D.atTime(3, 59))).isEqualTo(D.minusDays(1));
            assertThat(LogicalDateRange.logicalDateOf(D.atTime(4, 0))).isEqualTo(D);
            assertThat(LogicalDateRange.logicalDateOf(D.atTime(23, 59))).isEqualTo(D);
        }

        @Test
        @DisplayName("구간 시각은 [from 04:00, to 다음날 04:00)")
        void startAndEndTimes() {
            LogicalDateRange range = LogicalDateRange.of(D.minusDays(6), D);

            assertThat(range.startAt()).isEqualTo(D.minusDays(6).atTime(4, 0));
            assertThat(range.endBefore()).isEqualTo(D.plusDays(1).atTime(4, 0));
            assertThat(LogicalDateRange.single(D).endBefore()).isEqualTo(D.plusDays(1).atTime(4, 0));
        }
    }

    @Nested
    @DisplayName("구간 계산")
    class Calculation {

        @Test
        @DisplayName("일수·포함 여부·날짜 목록")
        void daysAndDates() {
            LogicalDateRange range = LogicalDateRange.endingAt(D, 7);

            assertThat(range.from()).isEqualTo(LocalDate.of(2026, 11, 23));
            assertThat(range.days()).isEqualTo(7);
            assertThat(range.dates()).hasSize(7).startsWith(range.from()).endsWith(D);
            assertThat(range.contains(D)).isTrue();
            assertThat(range.contains(D.plusDays(1))).isFalse();
            assertThat(range.contains(null)).isFalse();
        }

        @Test
        @DisplayName("이전 구간은 바로 앞의 같은 길이")
        void previous() {
            LogicalDateRange previous = LogicalDateRange.endingAt(D, 7).previous();

            assertThat(previous).isEqualTo(LogicalDateRange.of(LocalDate.of(2026, 11, 16), LocalDate.of(2026, 11, 22)));
        }

        @Test
        @DisplayName("두 구간을 모두 덮는 구간")
        void span() {
            LogicalDateRange week = LogicalDateRange.of(D.minusDays(6), D.plusDays(3));
            LogicalDateRange recent = LogicalDateRange.endingAt(D, 90);

            assertThat(week.span(recent)).isEqualTo(LogicalDateRange.of(recent.from(), D.plusDays(3)));
        }

        @Test
        @DisplayName("from > to, 일수 0 은 생성할 수 없다")
        void invalid() {
            assertThatThrownBy(() -> LogicalDateRange.of(D, D.minusDays(1)))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> LogicalDateRange.endingAt(D, 0))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }
}

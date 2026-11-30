package com.Hamalog.common.time;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

@DisplayName("ShiftableClock (로컬 개발 시계) 테스트")
class ShiftableClockTest {

    private static final ZoneId ZONE = ZoneId.of("Asia/Seoul");
    /** '실제' 시각 (테스트가 직접 흘려 보낸다) */
    private static final LocalDateTime REAL_START = LocalDateTime.of(2026, 11, 30, 14, 0);

    private TickingClock real;
    private ShiftableClock clock;

    @BeforeEach
    void setUp() {
        real = new TickingClock(REAL_START.atZone(ZONE).toInstant(), ZONE);
        clock = new ShiftableClock(real);
    }

    private LocalDateTime appNow() {
        return LocalDateTime.now(clock);
    }

    @Nested
    @DisplayName("처음 상태")
    class Initial {

        @Test
        @DisplayName("성공: 실제 시각 그대로, offset 0, 흐름")
        void success_realTime() {
            assertThat(appNow()).isEqualTo(REAL_START);
            assertThat(clock.offset()).isZero();
            assertThat(clock.isFixed()).isFalse();
            assertThat(clock.getZone()).isEqualTo(ZONE);

            real.advance(Duration.ofMinutes(5));
            assertThat(appNow()).isEqualTo(REAL_START.plusMinutes(5));
        }
    }

    @Nested
    @DisplayName("offset 으로 옮기기")
    class ShiftBy {

        @Test
        @DisplayName("성공: 하루 뒤로 옮기고 계속 흐른다")
        void success_shiftsAndKeepsTicking() {
            // when
            clock.shiftBy(Duration.ofDays(1), false);
            real.advance(Duration.ofSeconds(30));

            // then
            assertThat(appNow()).isEqualTo(REAL_START.plusDays(1).plusSeconds(30));
            assertThat(clock.offset()).isEqualTo(Duration.ofDays(1));
            assertThat(clock.isFixed()).isFalse();
        }

        @Test
        @DisplayName("성공: 음수면 과거로 옮긴다")
        void success_negativeOffset() {
            clock.shiftBy(Duration.ofDays(-8), false);

            assertThat(appNow()).isEqualTo(REAL_START.minusDays(8));
        }

        @Test
        @DisplayName("성공: fixed 면 옮긴 시각에서 멈추고, offset 은 실제 시각이 흐른 만큼 줄어든다")
        void success_fixed() {
            // when
            clock.shiftBy(Duration.ofHours(1), true);
            real.advance(Duration.ofMinutes(10));

            // then
            assertThat(appNow()).isEqualTo(REAL_START.plusHours(1));
            assertThat(clock.isFixed()).isTrue();
            assertThat(clock.offset()).isEqualTo(Duration.ofMinutes(50));
        }
    }

    @Nested
    @DisplayName("벽시계 시각으로 옮기기")
    class JumpTo {

        @Test
        @DisplayName("성공: 03:59:30 으로 옮긴 뒤 30초 흐르면 04:00 (논리적 날짜 경계)")
        void success_jumpsThenTicks() {
            // given
            LocalDateTime target = LocalDateTime.of(2026, 12, 1, 3, 59, 30);

            // when
            clock.jumpTo(target, false);

            // then
            assertThat(appNow()).isEqualTo(target);
            real.advance(Duration.ofSeconds(30));
            assertThat(appNow()).isEqualTo(LocalDateTime.of(2026, 12, 1, 4, 0));
            assertThat(clock.offset()).isEqualTo(Duration.between(REAL_START, target));
        }

        @Test
        @DisplayName("성공: fixed 면 그 시각에서 멈춘다")
        void success_fixed() {
            LocalDateTime target = LocalDateTime.of(2026, 12, 1, 23, 59, 59);

            clock.jumpTo(target, true);
            real.advance(Duration.ofHours(2));

            assertThat(appNow()).isEqualTo(target);
            assertThat(clock.isFixed()).isTrue();
        }
    }

    @Nested
    @DisplayName("되돌리기·시간대")
    class ResetAndZone {

        @Test
        @DisplayName("성공: reset 하면 실제 시각으로 돌아간다")
        void success_reset() {
            clock.jumpTo(LocalDateTime.of(2027, 1, 1, 0, 0), true);

            clock.reset();

            assertThat(appNow()).isEqualTo(REAL_START);
            assertThat(clock.offset()).isZero();
            assertThat(clock.isFixed()).isFalse();
        }

        @Test
        @DisplayName("성공: 다른 시간대로 바꾼 시계도 같은 offset 을 따른다")
        void success_withZoneSharesShift() {
            Clock utc = clock.withZone(ZoneOffset.UTC);

            clock.shiftBy(Duration.ofDays(2), false);

            assertThat(utc.instant()).isEqualTo(clock.instant());
            assertThat(utc.getZone()).isEqualTo(ZoneOffset.UTC);
            assertThat(clock.withZone(ZONE)).isSameAs(clock);
        }

        @Test
        @DisplayName("성공: toString 에 상태가 보인다")
        void success_toString() {
            assertThat(clock.toString()).contains("offset");
            clock.shiftBy(Duration.ZERO, true);
            assertThat(clock.toString()).contains("fixed");
        }
    }

    /** 테스트가 직접 흘려 보내는 '실제' 시계 */
    private static final class TickingClock extends Clock {

        private Instant instant;
        private final ZoneId zone;

        TickingClock(Instant instant, ZoneId zone) {
            this.instant = instant;
            this.zone = zone;
        }

        void advance(Duration duration) {
            instant = instant.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return zone;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            TickingClock copy = new TickingClock(instant, zone);
            return copy;
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }
}

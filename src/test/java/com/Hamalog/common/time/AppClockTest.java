package com.Hamalog.common.time;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

@DisplayName("AppClock (엔티티용 업무 시각) 테스트")
class AppClockTest {

    private static final ZoneId ZONE = ZoneId.of("Asia/Seoul");
    private static final LocalDateTime FIXED = LocalDateTime.of(2026, 12, 1, 3, 59, 30);

    private static Clock fixedAt(LocalDateTime at) {
        return Clock.fixed(at.atZone(ZONE).toInstant(), ZONE);
    }

    @AfterEach
    void tearDown() {
        AppClock.reset();
    }

    @Nested
    @DisplayName("끼운 시계가 없을 때")
    class Default {

        @Test
        @DisplayName("성공: 시스템 시계(JVM 기본 시간대)를 쓴다")
        void success_usesSystemClock() {
            // given
            AppClock.reset();

            // when
            LocalDateTime now = AppClock.now();

            // then
            assertThat(AppClock.clock().getZone()).isEqualTo(ZoneId.systemDefault());
            assertThat(Duration.between(now, LocalDateTime.now()).abs()).isLessThan(Duration.ofSeconds(5));
            assertThat(AppClock.today()).isEqualTo(LocalDate.now());
        }
    }

    @Nested
    @DisplayName("시계 끼우기")
    class Install {

        @Test
        @DisplayName("성공: now·today 가 끼운 시계를 따른다")
        void success_followsInstalledClock() {
            // given
            AppClock.install(fixedAt(FIXED));

            // when & then
            assertThat(AppClock.now()).isEqualTo(FIXED);
            assertThat(AppClock.today()).isEqualTo(LocalDate.of(2026, 12, 1));
        }

        @Test
        @DisplayName("성공: 옮길 수 있는 시계를 끼우면 옮긴 시각이 바로 반영된다")
        void success_reflectsShiftableClock() {
            // given
            ShiftableClock shiftable = new ShiftableClock(fixedAt(FIXED));
            AppClock.install(shiftable);

            // when
            shiftable.shiftBy(Duration.ofDays(1), false);

            // then
            assertThat(AppClock.now()).isEqualTo(FIXED.plusDays(1));
        }

        @Test
        @DisplayName("실패: null 은 끼울 수 없다")
        void fail_null() {
            assertThatThrownBy(() -> AppClock.install(null)).isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("성공: reset 하면 시스템 시계로 돌아간다")
        void success_reset() {
            // given
            AppClock.install(fixedAt(FIXED));

            // when
            AppClock.reset();

            // then
            assertThat(AppClock.today()).isEqualTo(LocalDate.now());
        }
    }

    @Nested
    @DisplayName("컨텍스트 바인딩")
    class BindingLifecycle {

        @Test
        @DisplayName("성공: 닫으면 자기가 끼운 시계만 뺀다")
        void success_closeRemovesOwnClock() {
            // given
            Clock clock = fixedAt(FIXED);
            AppClock.Binding binding = AppClock.bind(clock);
            assertThat(binding.clock()).isSameAs(clock);
            assertThat(AppClock.clock()).isSameAs(clock);

            // when
            binding.close();

            // then
            assertThat(AppClock.clock()).isNotSameAs(clock);
            assertThat(AppClock.today()).isEqualTo(LocalDate.now());
        }

        @Test
        @DisplayName("성공: 그 사이 다른 컨텍스트가 시계를 끼웠으면 닫아도 그대로 둔다")
        void success_closeKeepsOtherContextClock() {
            // given
            AppClock.Binding first = AppClock.bind(fixedAt(FIXED));
            Clock second = fixedAt(FIXED.plusDays(3));
            AppClock.install(second);

            // when
            first.close();

            // then
            assertThat(AppClock.clock()).isSameAs(second);
        }
    }
}

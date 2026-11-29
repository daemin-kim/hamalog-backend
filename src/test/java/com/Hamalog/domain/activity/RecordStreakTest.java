package com.Hamalog.domain.activity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("연속 기록일 계산 테스트")
class RecordStreakTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 11, 29);
    private static final LogicalDateRange LOADED = LogicalDateRange.endingAt(TODAY, 90);
    private static final Function<LogicalDateRange, Set<LocalDate>> NO_OLDER = range -> Set.of();

    private static Set<LocalDate> daysAgo(int... offsets) {
        return IntStream.of(offsets).mapToObj(TODAY::minusDays).collect(Collectors.toSet());
    }

    @Test
    @DisplayName("오늘 기록이 있으면 오늘부터 센다")
    void countsFromToday() {
        assertThat(RecordStreak.count(TODAY, LOADED, daysAgo(0, 1, 2), NO_OLDER, 180)).isEqualTo(3);
    }

    @Test
    @DisplayName("오늘 기록이 아직 없으면 어제부터 센다")
    void countsFromYesterdayWhenTodayEmpty() {
        assertThat(RecordStreak.count(TODAY, LOADED, daysAgo(1, 2), NO_OLDER, 180)).isEqualTo(2);
    }

    @Test
    @DisplayName("중간에 빈 날이 있으면 그 앞은 세지 않는다")
    void stopsAtGap() {
        // 오늘·어제 기록, 그저께 없음, 3·4일 전 기록
        assertThat(RecordStreak.count(TODAY, LOADED, daysAgo(0, 1, 3, 4), NO_OLDER, 180)).isEqualTo(2);
    }

    @Test
    @DisplayName("오늘·어제 모두 기록이 없으면 0 (그저께 이전 기록은 복귀 상태)")
    void zeroWhenTodayAndYesterdayEmpty() {
        assertThat(RecordStreak.count(TODAY, LOADED, daysAgo(2, 3, 4), NO_OLDER, 180)).isZero();
        assertThat(RecordStreak.count(TODAY, LOADED, Set.of(), NO_OLDER, 180)).isZero();
    }

    @Test
    @DisplayName("연속이 읽어 둔 구간 시작까지 이어지면 앞 구간을 더 읽어 이어서 센다")
    void extendsToOlderRanges() {
        // 최근 10일만 읽어 둔 상태에서 25일 연속 기록
        LogicalDateRange loaded = LogicalDateRange.endingAt(TODAY, 10);
        Set<LocalDate> all = IntStream.range(0, 25).mapToObj(TODAY::minusDays).collect(Collectors.toSet());
        Set<LocalDate> inLoaded = all.stream().filter(loaded::contains).collect(Collectors.toSet());
        List<LogicalDateRange> requested = new ArrayList<>();

        int streak = RecordStreak.count(TODAY, loaded, inLoaded, range -> {
            requested.add(range);
            return all.stream().filter(range::contains).collect(Collectors.toCollection(HashSet::new));
        }, 7);

        assertThat(streak).isEqualTo(25);
        // 10일 → 17일 → 24일 → 31일 (25일째에서 끊김)
        assertThat(requested).containsExactly(
                LogicalDateRange.of(TODAY.minusDays(16), TODAY.minusDays(10)),
                LogicalDateRange.of(TODAY.minusDays(23), TODAY.minusDays(17)),
                LogicalDateRange.of(TODAY.minusDays(30), TODAY.minusDays(24)));
    }

    @Test
    @DisplayName("연속이 구간 안에서 끊기면 앞 구간을 읽지 않는다")
    void doesNotLoadOlderWhenStreakEndsInside() {
        List<LogicalDateRange> requested = new ArrayList<>();
        RecordStreak.count(TODAY, LOADED, daysAgo(0, 1), range -> {
            requested.add(range);
            return Set.of();
        }, 180);

        assertThat(requested).isEmpty();
    }

    @Test
    @DisplayName("읽어 둔 구간에 오늘이 없으면 예외")
    void rejectsRangeWithoutToday() {
        assertThatThrownBy(() -> RecordStreak.count(
                TODAY, LogicalDateRange.endingAt(TODAY.minusDays(1), 7), Set.of(), NO_OLDER, 180))
                .isInstanceOf(IllegalArgumentException.class);
    }
}

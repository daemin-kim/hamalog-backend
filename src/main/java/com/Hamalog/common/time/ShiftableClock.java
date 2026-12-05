package com.Hamalog.common.time;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 옮길 수 있는 앱 시계 — 로컬 개발(QA) 전용 ({@code local} 프로필의 Clock 빈, {@code /dev/clock})
 *
 * <p>실제 시각 + offset 으로 계속 흐른다. {@code fixed} 로 옮기면 그 시각에서 멈춘다.
 * 업무 시각(Clock 빈·{@link AppClock})만 옮겨지고, 인프라 시각(JWT·토큰 만료·잠금·요청 로그)은 실제 시각을 쓰므로
 * 시계를 하루 옮겨도 로그인이 풀리거나 잠금이 풀리지 않는다.
 *
 * <p>상태는 메모리에만 있다 (서버를 다시 띄우면 실제 시각). 서버 전체가 같은 시계를 쓴다.
 */
public final class ShiftableClock extends Clock {

    private static final State REAL = new State(Duration.ZERO, null);

    private final Clock base;
    private final AtomicReference<State> state;

    /**
     * @param base 실제 시계 (서비스 시간대의 시스템 시계)
     */
    public ShiftableClock(Clock base) {
        this(base, new AtomicReference<>(REAL));
    }

    private ShiftableClock(Clock base, AtomicReference<State> state) {
        this.base = base;
        this.state = state;
    }

    /** offset: 흐르는 시계의 차이, frozenAt: 멈춘 시각 (null 이면 흐름) */
    private record State(Duration offset, Instant frozenAt) {
    }

    @Override
    public ZoneId getZone() {
        return base.getZone();
    }

    /** 시간대만 바꾼 시계도 같은 offset 을 따른다 */
    @Override
    public Clock withZone(ZoneId zone) {
        if (zone.equals(base.getZone())) {
            return this;
        }
        return new ShiftableClock(base.withZone(zone), state);
    }

    @Override
    public Instant instant() {
        State current = state.get();
        return current.frozenAt() != null ? current.frozenAt() : base.instant().plus(current.offset());
    }

    /**
     * 실제 시각에서 offset 만큼 옮긴다
     *
     * @param fixed true 면 옮긴 시각에서 멈춘다
     */
    public void shiftBy(Duration offset, boolean fixed) {
        if (fixed) {
            state.set(new State(Duration.ZERO, base.instant().plus(offset)));
        } else {
            state.set(new State(offset, null));
        }
    }

    /**
     * 서비스 시간대의 벽시계 시각으로 옮긴다 (그 시각부터 다시 흐른다)
     *
     * @param fixed true 면 그 시각에서 멈춘다
     */
    public void jumpTo(LocalDateTime wallTime, boolean fixed) {
        Instant target = wallTime.atZone(getZone()).toInstant();
        if (fixed) {
            state.set(new State(Duration.ZERO, target));
        } else {
            state.set(new State(Duration.between(base.instant(), target), null));
        }
    }

    /** 실제 시각으로 되돌린다 */
    public void reset() {
        state.set(REAL);
    }

    /** 실제 시각과의 차이 (멈춘 시계는 시간이 지날수록 줄어든다) */
    public Duration offset() {
        State current = state.get();
        return current.frozenAt() != null ? Duration.between(base.instant(), current.frozenAt()) : current.offset();
    }

    /** 멈춘 시계인지 */
    public boolean isFixed() {
        return state.get().frozenAt() != null;
    }

    @Override
    public String toString() {
        State current = state.get();
        return current.frozenAt() != null
                ? "ShiftableClock[fixed at " + current.frozenAt() + ", " + getZone() + "]"
                : "ShiftableClock[offset " + current.offset() + ", " + getZone() + "]";
    }
}

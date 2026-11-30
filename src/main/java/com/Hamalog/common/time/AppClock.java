package com.Hamalog.common.time;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 앱 Clock 빈을 주입받을 수 없는 곳(엔티티의 {@code @PrePersist}·생성 기본값)에서 업무 시각을 읽는 통로
 *
 * <p>업무 시각(기록·등록·동의·탈퇴 예정 시각, 논리적 날짜)은 모두 앱 Clock 빈을 따라야 한다. 그래야 테스트의 고정 Clock,
 * 로컬 개발 시계({@code /dev/clock}, {@link ShiftableClock})와 엔티티가 찍는 시각이 어긋나지 않는다.
 * <ul>
 *   <li>서비스·컨트롤러는 {@link Clock} 을 주입받는다. 이 클래스는 엔티티처럼 주입이 불가능한 곳만 쓴다.</li>
 *   <li>호출하는 쪽이 이미 현재 시각을 알면 인자로 넘긴다 (예: {@code schedule.finish(now)}).</li>
 *   <li>인프라 시각(JWT·refresh token·CSRF·잠금·요청 로그·알림 제한)에는 쓰지 않는다 — 실제 시각을 그대로 쓴다.</li>
 * </ul>
 *
 * <p>{@code ClockConfig} 가 기동 때 Clock 빈을 끼우고 컨텍스트가 닫힐 때 뺀다. 스프링 없이 도는 단위 테스트에서는
 * 시스템 시계(JVM 기본 시간대 = 서비스 시간대)다. 테스트 컨텍스트가 여러 개면 테스트마다 그 컨텍스트의 Clock 으로 다시 끼운다
 * (테스트 소스의 {@code AppClockTestExecutionListener}).
 */
public final class AppClock {

    private static final AtomicReference<Clock> INSTALLED = new AtomicReference<>();

    private AppClock() {
    }

    /** 지금 업무 시각을 주는 시계 (끼운 것이 없으면 시스템 시계) */
    public static Clock clock() {
        Clock installed = INSTALLED.get();
        return installed != null ? installed : Clock.systemDefaultZone();
    }

    /** 업무 기준 현재 일시 */
    public static LocalDateTime now() {
        return LocalDateTime.now(clock());
    }

    /** 업무 기준 오늘 (달력 날짜. 04:00 기준 논리적 날짜는 {@code DosePolicy.logicalDateOf(now())}) */
    public static LocalDate today() {
        return LocalDate.now(clock());
    }

    /** 앱 Clock 을 끼운다 */
    public static void install(Clock clock) {
        if (clock == null) {
            throw new IllegalArgumentException("clock 은 null 일 수 없습니다");
        }
        INSTALLED.set(clock);
    }

    /** 시스템 시계로 되돌린다 */
    public static void reset() {
        INSTALLED.set(null);
    }

    /**
     * 앱 Clock 을 끼우고, 닫으면(컨텍스트 종료) 그 시계가 아직 끼워져 있을 때만 뺀다.
     * 다른 컨텍스트가 그 사이 자기 시계를 끼웠으면 건드리지 않는다.
     */
    public static Binding bind(Clock clock) {
        install(clock);
        return new Binding(clock);
    }

    /** {@link #bind} 결과. 스프링 빈으로 두면 컨텍스트가 닫힐 때 {@link #close()} 가 불린다 */
    public static final class Binding implements AutoCloseable {

        private final Clock clock;

        private Binding(Clock clock) {
            this.clock = clock;
        }

        public Clock clock() {
            return clock;
        }

        @Override
        public void close() {
            INSTALLED.compareAndSet(clock, null);
        }
    }
}

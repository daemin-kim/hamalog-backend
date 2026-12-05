package com.Hamalog.config;

import com.Hamalog.common.time.AppClock;
import com.Hamalog.common.time.ShiftableClock;
import java.time.Clock;
import org.springframework.boot.validation.autoconfigure.ValidationConfigurationCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;

/**
 * 시간 소스 설정 — 업무 시각(앱 Clock) 과 인프라 시각(실제 시각)을 나눈다
 *
 * <p><b>업무 시각</b>(논리적 날짜·기록/등록/동의 시각·탈퇴 예정일·미션·리포트 기간)은 이 Clock 빈을 따른다.
 * 서비스는 {@code LocalDate.now()} 대신 주입받은 Clock 으로 현재 시각을 구하고, 주입할 수 없는 엔티티는
 * {@link AppClock} 을 쓴다. 테스트는 고정 Clock 을 주입해 자정·현재 시각에 따라 결과가 달라지지 않게 한다.
 *
 * <p><b>인프라 시각</b>(JWT iat/exp, refresh token·CSRF·복구 토큰 만료, 토큰 차단 목록·종료 세션 TTL, 로그인 잠금,
 * 요청 제한, 요청 로그·에러 응답 시각, 알림 제한)은 이 빈을 쓰지 않고 실제 시각을 쓴다. 그래서 로컬에서 시계를 옮겨도
 * 토큰이 만료되거나 잠금이 풀리지 않는다.
 *
 * <p>{@code local} 프로필에서만 Clock 이 옮길 수 있는 {@link ShiftableClock} 이다 (QA 용 {@code /dev/clock}).
 * 운영·dev·테스트 프로필은 시스템 시계 ({@code prod}·{@code dev}·{@code test} 와 함께 켜도 옮길 수 없다).
 */
@Configuration
public class ClockConfig {

    /** 옮길 수 있는 시계와 {@code /dev/clock} 이 생기는 프로필 (로컬 개발 전용) */
    public static final String DEV_CLOCK_PROFILE = "local & !(prod | dev | test)";

    /** 그 밖의 모든 프로필 (시스템 시계) */
    static final String SYSTEM_CLOCK_PROFILE = "!local | prod | dev | test";

    /**
     * 서비스 기준 시간대 ({@link ServiceTimeZone}, JVM 기본 시간대와 같은 설정값)의 시스템 시계.
     * '오늘'·04:00 경계가 컨테이너 TZ 에 따라 밀리지 않도록 명시한다.
     */
    @Bean
    @Profile(SYSTEM_CLOCK_PROFILE)
    public Clock clock(Environment environment) {
        return Clock.system(ServiceTimeZone.resolve(environment));
    }

    /**
     * 로컬 개발 전용: 옮길 수 있는 시계 ({@code /dev/clock}, {@code DevClockController}). 처음엔 실제 시각.
     */
    @Bean
    @Profile(DEV_CLOCK_PROFILE)
    public ShiftableClock shiftableClock(Environment environment) {
        return new ShiftableClock(Clock.system(ServiceTimeZone.resolve(environment)));
    }

    /**
     * 요청 검증의 {@code @Past}·{@code @Future} (예: 생년월일 {@code @Past}) 도 업무 시각 기준으로 판단한다.
     */
    @Bean
    public ValidationConfigurationCustomizer appClockValidation(Clock clock) {
        return configuration -> configuration.clockProvider(() -> clock);
    }

    /**
     * 엔티티가 쓰는 {@link AppClock} 에 이 컨텍스트의 Clock 빈(테스트면 @Primary 고정 Clock)을 끼운다.
     * 컨텍스트가 닫히면 뺀다.
     */
    @Bean
    public AppClock.Binding appClockBinding(Clock clock) {
        return AppClock.bind(clock);
    }
}

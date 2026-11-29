package com.Hamalog.config;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/**
 * 통합 테스트용 고정 Clock
 *
 * 복용 회차 상태(UPCOMING/DUE/MISSED)와 날짜 검증이 실행 시각·자정에 따라 달라지지 않도록
 * Clock 을 주입받는 서비스의 현재 시각을 NOW 로 고정한다.
 */
@TestConfiguration
public class TestClockConfig {

    /** 고정 현재 시각 (일요일 정오) */
    public static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 29, 12, 0);

    @Bean
    @Primary
    public Clock fixedTestClock() {
        ZoneId zone = ZoneId.systemDefault();
        return Clock.fixed(NOW.atZone(zone).toInstant(), zone);
    }
}

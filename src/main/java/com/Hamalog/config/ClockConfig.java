package com.Hamalog.config;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 시간 소스 설정
 *
 * 서비스는 LocalDate.now() 대신 주입받은 Clock 으로 현재 시각을 구한다.
 * 테스트에서는 고정 Clock 을 주입해 자정·현재 시각에 따라 결과가 달라지지 않게 한다.
 */
@Configuration
public class ClockConfig {

    /**
     * 서비스 기준 시간대. '오늘'·04:00 경계가 컨테이너 TZ 에 따라 밀리지 않도록 명시한다.
     */
    @Bean
    public Clock clock(@org.springframework.beans.factory.annotation.Value("${hamalog.time-zone:Asia/Seoul}") String zone) {
        return Clock.system(java.time.ZoneId.of(zone));
    }
}

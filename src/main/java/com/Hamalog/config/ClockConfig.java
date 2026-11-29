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

    @Bean
    public Clock clock() {
        return Clock.systemDefaultZone();
    }
}

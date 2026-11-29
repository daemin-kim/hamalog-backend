package com.Hamalog.config;

import java.time.ZoneId;
import java.util.TimeZone;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.Environment;

/**
 * 서비스 기준 시간대 - 설정은 {@code hamalog.time-zone} 하나 (환경변수 {@code HAMALOG_TIME_ZONE}, 기본 Asia/Seoul).
 *
 * <p>설정 파일·환경변수·실행 인자를 모두 읽은 뒤(설정 데이터 후처리기 다음) JVM 기본 시간대를 이 값으로 맞춘다.
 * {@link ClockConfig} 의 Clock 도 같은 값을 쓴다. 예전에는 JVM 기본값은 {@code main} 에서 환경변수로,
 * Clock 은 프로퍼티로 따로 읽어 둘이 어긋날 수 있었다.
 *
 * <p>DB 연결 시간대(JDBC URL 의 {@code connectionTimeZone})도 이 값과 같아야 DATETIME 이 밀리지 않는다
 * ({@link DatabaseTimeZoneVerifier} 가 기동 때 확인).
 *
 * <p>META-INF/spring.factories 로 등록한다.
 */
public class ServiceTimeZone implements EnvironmentPostProcessor, Ordered {

    public static final String PROPERTY = "hamalog.time-zone";
    public static final String DEFAULT_ZONE = "Asia/Seoul";

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        TimeZone.setDefault(TimeZone.getTimeZone(resolve(environment)));
    }

    /**
     * 설정된 서비스 시간대 (없으면 Asia/Seoul)
     */
    public static ZoneId resolve(Environment environment) {
        return ZoneId.of(environment.getProperty(PROPERTY, DEFAULT_ZONE));
    }

    /** 설정 파일(application*.properties)을 읽은 뒤에 실행 */
    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE;
    }
}

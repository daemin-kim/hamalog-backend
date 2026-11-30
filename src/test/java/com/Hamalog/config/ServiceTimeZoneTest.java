package com.Hamalog.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.TimeZone;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.boot.Banner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.support.SpringFactoriesLoader;
import org.springframework.mock.env.MockEnvironment;

@DisplayName("서비스 시간대 (hamalog.time-zone 하나로 JVM 기본 시간대·Clock·DB 확인)")
class ServiceTimeZoneTest {

    private TimeZone original;

    @BeforeEach
    void rememberDefault() {
        original = TimeZone.getDefault();
    }

    @AfterEach
    void restoreDefault() {
        TimeZone.setDefault(original);
    }

    @Nested
    @DisplayName("JVM 기본 시간대와 Clock")
    class SingleSetting {

        @Test
        @DisplayName("hamalog.time-zone 값으로 JVM 기본 시간대와 Clock 시간대가 같이 정해진다")
        void jvmDefaultAndClockFollowTheSameProperty() {
            MockEnvironment environment = new MockEnvironment().withProperty(ServiceTimeZone.PROPERTY, "UTC");

            new ServiceTimeZone().postProcessEnvironment(environment, new SpringApplication());
            Clock clock = new ClockConfig().clock(environment);

            assertThat(TimeZone.getDefault().getID()).isEqualTo("UTC");
            assertThat(clock.getZone()).isEqualTo(ZoneId.of("UTC"));
        }

        @Test
        @DisplayName("설정이 없으면 Asia/Seoul")
        void defaultsToSeoul() {
            MockEnvironment environment = new MockEnvironment();

            new ServiceTimeZone().postProcessEnvironment(environment, new SpringApplication());

            assertThat(TimeZone.getDefault().getID()).isEqualTo("Asia/Seoul");
            assertThat(new ClockConfig().clock(environment).getZone()).isEqualTo(ZoneId.of("Asia/Seoul"));
        }
    }

    /**
     * META-INF/spring.factories 로 등록한다. 키(인터페이스 이름)가 틀리면 아무 오류 없이 적용되지 않는다
     * (Spring Boot 4 에서 EnvironmentPostProcessor 패키지가 바뀜). CI 는 UTC 라 그때 시각 테스트가 어긋난다.
     */
    @Nested
    @DisplayName("등록 (META-INF/spring.factories)")
    class Registration {

        private static final String LOGGING_SYSTEM = "org.springframework.boot.logging.LoggingSystem";

        @Test
        @DisplayName("Spring Boot 가 읽는 EnvironmentPostProcessor 키에 ServiceTimeZone 이 있다")
        void registeredUnderBootKey() {
            var loaded = SpringFactoriesLoader.forDefaultResourceLocation(getClass().getClassLoader())
                    .load(EnvironmentPostProcessor.class, SpringFactoriesLoader.FailureHandler.handleMessage((m, e) -> { }));

            assertThat(loaded).hasAtLeastOneElementOfType(ServiceTimeZone.class);
        }

        @Test
        @DisplayName("앱을 띄우면 hamalog.time-zone 이 JVM 기본 시간대가 된다")
        void appliedOnStartup() {
            String previousLoggingSystem = System.getProperty(LOGGING_SYSTEM);
            // 이 테스트 때문에 로그 설정을 다시 하지 않는다 (뒤의 테스트 로그 캡처에 영향 없게)
            System.setProperty(LOGGING_SYSTEM, "none");
            try (ConfigurableApplicationContext ignored = new SpringApplicationBuilder(EmptyApp.class)
                    .web(WebApplicationType.NONE)
                    .bannerMode(Banner.Mode.OFF)
                    .logStartupInfo(false)
                    .run("--" + ServiceTimeZone.PROPERTY + "=Pacific/Kiritimati")) {
                assertThat(TimeZone.getDefault().getID()).isEqualTo("Pacific/Kiritimati");
            } finally {
                if (previousLoggingSystem == null) {
                    System.clearProperty(LOGGING_SYSTEM);
                } else {
                    System.setProperty(LOGGING_SYSTEM, previousLoggingSystem);
                }
            }
        }

        @Configuration(proxyBeanMethods = false)
        static class EmptyApp {
        }
    }

    @Nested
    @DisplayName("DB 시간대 확인 (DatabaseTimeZoneVerifier)")
    class DatabaseCheck {

        private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 29, 20, 0);

        @Test
        @DisplayName("DB 시각이 JVM 시각과 같으면 통과")
        void sameZonePasses() throws Exception {
            DatabaseTimeZoneVerifier verifier = new DatabaseTimeZoneVerifier(dataSourceReturning(NOW.plusSeconds(2)), true, () -> NOW);

            verifier.afterSingletonsInstantiated();
        }

        @Test
        @DisplayName("JDBC 시간대가 UTC 라 DB 시각이 9시간 밀려 읽히면 기동을 멈춘다")
        void nineHourShiftStopsStartup() throws Exception {
            DatabaseTimeZoneVerifier verifier = new DatabaseTimeZoneVerifier(dataSourceReturning(NOW.plusHours(9)), true, () -> NOW);

            assertThatThrownBy(verifier::afterSingletonsInstantiated)
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("connectionTimeZone");
        }

        @Test
        @DisplayName("꺼 두면 DB 를 읽지 않는다")
        void disabledSkips() {
            DataSource dataSource = mock(DataSource.class);

            new DatabaseTimeZoneVerifier(dataSource, false, () -> NOW).afterSingletonsInstantiated();

            org.mockito.Mockito.verifyNoInteractions(dataSource);
        }

        private DataSource dataSourceReturning(LocalDateTime dbNow) throws Exception {
            DataSource dataSource = mock(DataSource.class);
            Connection connection = mock(Connection.class);
            Statement statement = mock(Statement.class);
            ResultSet resultSet = mock(ResultSet.class);
            when(dataSource.getConnection()).thenReturn(connection);
            when(connection.createStatement()).thenReturn(statement);
            when(statement.executeQuery("SELECT CURRENT_TIMESTAMP")).thenReturn(resultSet);
            when(resultSet.next()).thenReturn(true);
            when(resultSet.getTimestamp(1)).thenReturn(Timestamp.valueOf(dbNow));
            return dataSource;
        }
    }
}

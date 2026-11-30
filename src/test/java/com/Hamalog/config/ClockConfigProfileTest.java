package com.Hamalog.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.env.Profiles;
import org.springframework.mock.env.MockEnvironment;

@DisplayName("ClockConfig 프로필 조건 (옮길 수 있는 시계는 로컬 개발 전용)")
class ClockConfigProfileTest {

    private static final Profiles DEV_CLOCK = Profiles.of(ClockConfig.DEV_CLOCK_PROFILE);
    private static final Profiles SYSTEM_CLOCK = Profiles.of(ClockConfig.SYSTEM_CLOCK_PROFILE);

    private static MockEnvironment environmentWith(String... profiles) {
        MockEnvironment environment = new MockEnvironment();
        environment.setActiveProfiles(profiles);
        return environment;
    }

    @Test
    @DisplayName("local 단독(dev-up.sh 의 local,local-mysql 포함)만 옮길 수 있는 시계, prod·dev·test 와 함께면 시스템 시계")
    void devClockOnlyForLocal() {
        assertThat(environmentWith("local").acceptsProfiles(DEV_CLOCK)).isTrue();
        assertThat(environmentWith("local", "local-mysql").acceptsProfiles(DEV_CLOCK)).isTrue();

        for (String[] profiles : List.of(new String[] {"prod"}, new String[] {"dev"}, new String[] {"test"},
                new String[] {}, new String[] {"local", "prod"}, new String[] {"local", "dev"},
                new String[] {"local", "test"})) {
            assertThat(environmentWith(profiles).acceptsProfiles(DEV_CLOCK)).as(String.join(",", profiles)).isFalse();
        }
    }

    @Test
    @DisplayName("어떤 프로필 조합이든 Clock 빈은 정확히 하나 (시스템 시계 또는 옮길 수 있는 시계)")
    void exactlyOneClockBean() {
        for (String[] profiles : List.of(new String[] {}, new String[] {"local"}, new String[] {"local", "local-mysql"},
                new String[] {"prod"}, new String[] {"dev"}, new String[] {"test"}, new String[] {"local", "prod"},
                new String[] {"local", "dev"}, new String[] {"local", "test"})) {
            MockEnvironment environment = environmentWith(profiles);
            assertThat(environment.acceptsProfiles(DEV_CLOCK) ^ environment.acceptsProfiles(SYSTEM_CLOCK))
                    .as(String.join(",", profiles)).isTrue();
        }
    }
}

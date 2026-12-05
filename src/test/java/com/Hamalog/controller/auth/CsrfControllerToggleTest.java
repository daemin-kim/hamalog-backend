package com.Hamalog.controller.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.Hamalog.security.csrf.CsrfTokenProvider;
import com.Hamalog.security.filter.TrustedProxyService;
import com.Hamalog.security.jwt.JwtTokenProvider;
import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.io.ClassPathResource;

/**
 * /auth/csrf-token · /auth/csrf-status 켜고 끄기 (2026-11 보안 점검: 로그인 ID 를 돌려주고 부를 때마다 Redis 에 쓰는데
 * 앱은 부르지 않는다 → 운영에서는 빈 자체가 없어 404)
 */
@DisplayName("CSRF 엔드포인트 켜고 끄기")
class CsrfControllerToggleTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withBean(CsrfTokenProvider.class, () -> mock(CsrfTokenProvider.class))
            .withBean(JwtTokenProvider.class, () -> mock(JwtTokenProvider.class))
            .withBean(TrustedProxyService.class, () -> mock(TrustedProxyService.class))
            .withUserConfiguration(CsrfController.class);

    @Test
    @DisplayName("hamalog.security.csrf-endpoints.enabled=false 면 컨트롤러가 없다 (두 경로 모두 404)")
    void disabled() {
        runner.withPropertyValues("hamalog.security.csrf-endpoints.enabled=false")
                .run(context -> assertThat(context).doesNotHaveBean(CsrfController.class));
    }

    @Test
    @DisplayName("설정이 없으면(로컬·개발·테스트) 켜져 있다")
    void enabledByDefault() {
        runner.run(context -> assertThat(context).hasSingleBean(CsrfController.class));
    }

    @Test
    @DisplayName("운영(prod) 프로필은 기본으로 끈다 (CSRF_ENDPOINTS_ENABLED=true 일 때만 켠다)")
    void prodProfileDisablesByDefault() throws IOException {
        Properties prod = new Properties();
        try (InputStream in = new ClassPathResource("application-prod.properties").getInputStream()) {
            prod.load(in);
        }
        assertThat(prod.getProperty("hamalog.security.csrf-endpoints.enabled"))
                .isEqualTo("${CSRF_ENDPOINTS_ENABLED:false}");
    }
}

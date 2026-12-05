package com.Hamalog.config;

import com.Hamalog.security.AllowedOrigins;
import com.Hamalog.security.CustomUserDetailsService;
import com.Hamalog.security.SecurityErrorResponseWriter;
import com.Hamalog.security.filter.BotProtectionFilter;
import com.Hamalog.security.filter.CsrfValidationFilter;
import com.Hamalog.security.filter.RateLimitingFilter;
import com.Hamalog.security.filter.RequestSizeMonitoringFilter;
import com.Hamalog.security.filter.TrustedProxyService;
import com.Hamalog.security.jwt.BearerTokens;
import com.Hamalog.security.jwt.JwtAuthenticationFilter;
import com.Hamalog.security.jwt.JwtTokenProvider;
import com.Hamalog.security.oauth2.OAuth2AuthenticationSuccessHandler;
import com.Hamalog.service.oauth2.KakaoOAuth2UserService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AccountStatusUserDetailsChecker;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity(prePostEnabled = true, securedEnabled = true)
public class SecurityConfig {

    private static final Logger log = LoggerFactory.getLogger(SecurityConfig.class);

    private final CustomUserDetailsService customUserDetailsService;
    private final KakaoOAuth2UserService kakaoOAuth2UserService;
    private final JwtTokenProvider jwtTokenProvider;
    private final OAuth2AuthenticationSuccessHandler oAuth2AuthenticationSuccessHandler;
    private final RateLimitingFilter rateLimitingFilter;
    private final RequestSizeMonitoringFilter requestSizeMonitoringFilter;
    private final CsrfValidationFilter csrfValidationFilter;
    private final BotProtectionFilter botProtectionFilter;
    private final TrustedProxyService trustedProxyService;
    private final org.springframework.core.env.Environment environment;

    public SecurityConfig(
            CustomUserDetailsService customUserDetailsService,
            KakaoOAuth2UserService kakaoOAuth2UserService,
            JwtTokenProvider jwtTokenProvider,
            OAuth2AuthenticationSuccessHandler oAuth2AuthenticationSuccessHandler,
            @Autowired(required = false) RateLimitingFilter rateLimitingFilter,
            RequestSizeMonitoringFilter requestSizeMonitoringFilter,
            @Autowired(required = false) CsrfValidationFilter csrfValidationFilter,
            BotProtectionFilter botProtectionFilter,
            TrustedProxyService trustedProxyService,
            org.springframework.core.env.Environment environment
    ) {
        this.customUserDetailsService = customUserDetailsService;
        this.kakaoOAuth2UserService = kakaoOAuth2UserService;
        this.jwtTokenProvider = jwtTokenProvider;
        this.oAuth2AuthenticationSuccessHandler = oAuth2AuthenticationSuccessHandler;
        this.rateLimitingFilter = rateLimitingFilter;
        this.requestSizeMonitoringFilter = requestSizeMonitoringFilter;
        this.csrfValidationFilter = csrfValidationFilter;
        this.botProtectionFilter = botProtectionFilter;
        this.trustedProxyService = trustedProxyService;
        this.environment = environment;
    }

    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            @Value("${hamalog.cors.allowed-origins:" + AllowedOrigins.DEFAULT_ORIGIN + "}") String allowedOriginsCsv
    ) throws Exception {
        http
                // JWT 기반 stateless 인증에서는 CSRF 불필요
                // 대신 SameSite Cookie 및 추가 보안 헤더로 보호. 웹 refresh 쿠키(hamalog_refresh) 요청은 RefreshTokenCookies 가
                // SameSite=Strict + X-Client (Web) 필수(preflight) + Origin 허용 목록으로 막는다
                .csrf(csrf -> csrf.disable())
                .cors(cors -> cors.configurationSource(corsConfigurationSource(allowedOriginsCsv)))
                .headers(headers -> headers
                        .contentSecurityPolicy(csp -> csp.policyDirectives(
                            "default-src 'self'; " +
                            "script-src 'self'; " +  // unsafe-inline 제거 (XSS 방지)
                            "style-src 'self' 'unsafe-inline'; " +
                            "img-src 'self' data: https:; " +
                            "font-src 'self'; " +
                            "connect-src 'self'; " +
                            "frame-ancestors 'none'; " +  // Clickjacking 방지
                            "base-uri 'self'; " +
                            "form-action 'self'"
                        ))
                        .frameOptions(frame -> frame.deny())
                        .contentTypeOptions(Customizer.withDefaults())
                        .referrerPolicy(ref -> ref.policy(org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN))
                        .httpStrictTransportSecurity(hstsConfig -> hstsConfig
                                .maxAgeInSeconds(31536000)
                                .includeSubDomains(true)
                                .preload(true)  // HSTS Preload 추가
                        )
                        .addHeaderWriter(new org.springframework.security.web.header.writers.StaticHeadersWriter("X-Permitted-Cross-Domain-Policies", "none"))
                        .addHeaderWriter(new org.springframework.security.web.header.writers.StaticHeadersWriter("X-Download-Options", "noopen"))
                        .addHeaderWriter(new org.springframework.security.web.header.writers.StaticHeadersWriter("X-XSS-Protection", "1; mode=block"))
                        .addHeaderWriter(new org.springframework.security.web.header.writers.StaticHeadersWriter("Permissions-Policy", "geolocation=(), microphone=(), camera=()"))
                )
                .sessionManagement(sess -> sess.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> {
                    // 비동기 응답(내보내기 스트리밍)의 ASYNC 재디스패치: 첫 요청(REQUEST)에서 이미 인증·인가를 마쳤다.
                    // JWT 필터는 재디스패치에서 다시 돌지 않아 인증 정보가 없으므로 여기서 막으면 커밋된 응답이 끊긴다
                    auth.dispatcherTypeMatchers(jakarta.servlet.DispatcherType.ASYNC).permitAll();

                    // 기본 공개 엔드포인트
                    auth.requestMatchers(
                            "/auth/login", "/auth/signup", "/auth/refresh", "/auth/check-email",
                            "/auth/account/restore", "/auth/logout/refresh-token",
                            "/error",
                            "/oauth2/**", "/login/oauth2/**", "/oauth2/authorization/**",
                            "/actuator/health"
                    ).permitAll();

                    // Swagger UI는 프로덕션이 아닌 환경에서만 허용
                    boolean isProduction = java.util.Arrays.asList(environment.getActiveProfiles()).contains("prod");
                    if (!isProduction) {
                        auth.requestMatchers("/v3/api-docs/**", "/swagger-ui.html", "/swagger-ui/**").permitAll();
                        log.info("[SECURITY] Swagger UI enabled for non-production environment");
                    } else {
                        auth.requestMatchers("/v3/api-docs/**", "/swagger-ui.html", "/swagger-ui/**").denyAll();
                        log.info("[SECURITY] Swagger UI disabled for production environment");
                    }

                    auth.requestMatchers("/auth/csrf-token", "/auth/csrf-status").authenticated()
                        .anyRequest().authenticated();
                })
                .oauth2Login(oauth2 -> oauth2
                        .userInfoEndpoint(u -> u.userService(kakaoOAuth2UserService))
                        .successHandler(oAuth2AuthenticationSuccessHandler)
                )
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint((request, response, authException) -> {
                            // API 요청에 대해 401 JSON 응답 반환 (OAuth2 리다이렉트 방지).
                            // 토큰이 왔는데 인증이 안 됐다면 만료·위조 → 앱은 refresh 후 재시도한다.
                            boolean hasToken = BearerTokens.hasBearerScheme(request);
                            SecurityErrorResponseWriter.write(request, response, HttpStatus.UNAUTHORIZED,
                                    hasToken ? "INVALID_TOKEN" : "UNAUTHORIZED",
                                    hasToken ? "유효하지 않거나 만료된 토큰입니다." : "인증이 필요합니다.");
                        })
                        .accessDeniedHandler((request, response, deniedException) ->
                                SecurityErrorResponseWriter.write(request, response, HttpStatus.FORBIDDEN,
                                        "FORBIDDEN", "접근 권한이 없습니다."))
                )
                // BotProtectionFilter를 가장 먼저 실행하여 악성 봇 요청을 조기에 차단
                .addFilterBefore(botProtectionFilter, UsernamePasswordAuthenticationFilter.class)
                .addFilterBefore(requestSizeMonitoringFilter, UsernamePasswordAuthenticationFilter.class);
        
        if (rateLimitingFilter != null) {
            http.addFilterBefore(rateLimitingFilter, UsernamePasswordAuthenticationFilter.class);
        }
        
        if (csrfValidationFilter != null) {
            http.addFilterBefore(csrfValidationFilter, UsernamePasswordAuthenticationFilter.class);
        }

        http.addFilterBefore(
                new JwtAuthenticationFilter(jwtTokenProvider, customUserDetailsService, trustedProxyService),
                UsernamePasswordAuthenticationFilter.class
            );

        return http.build();
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    /**
     * 이메일 로그인용 인증 매니저.
     *
     * <p>계정 상태(비활성 = 탈퇴 유예 중)는 비밀번호를 확인한 <b>뒤에만</b> 본다. 기본 DaoAuthenticationProvider 는 비밀번호
     * 전에 확인해, 비밀번호를 몰라도 "탈퇴 예약 계정" 임을 알 수 있었다. 비밀번호가 맞으면 DisabledException 으로 알리고
     * AuthenticationService 가 403 ACCOUNT_DELETION_SCHEDULED(+ 복구 토큰)로 바꾼다.
     */
    @Bean
    public AuthenticationManager authenticationManager(PasswordEncoder passwordEncoder) {
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider(customUserDetailsService);
        provider.setPasswordEncoder(passwordEncoder);
        provider.setPreAuthenticationChecks(user -> { });
        provider.setPostAuthenticationChecks(new AccountStatusUserDetailsChecker());
        return new ProviderManager(provider);
    }

    /**
     * CORS. 웹 앱(https://hamalog.shop)이 refresh 쿠키(hamalog_refresh)를 보내고 받도록 자격 증명을 허용하므로
     * ({@code credentials: 'include'} → {@code Access-Control-Allow-Credentials: true}) 출처는 정확한 값만 받는다.
     * 예전에는 패턴({@code addAllowedOriginPattern})이라 설정에 {@code *} 가 들어오면 모든 사이트에 자격 증명 CORS 가 열렸다.
     * 와일드카드·{@code null} 은 {@link AllowedOrigins} 가 버린다.
     */
    @Bean
    public CorsConfigurationSource corsConfigurationSource(
            @Value("${hamalog.cors.allowed-origins:" + AllowedOrigins.DEFAULT_ORIGIN + "}") String allowedOriginsCsv
    ) {
        CorsConfiguration config = new CorsConfiguration();

        // ✅ 명시적으로 허용된 Origin 만 (정확히 일치, 와일드카드 없음)
        config.setAllowedOrigins(AllowedOrigins.parse(allowedOriginsCsv).values());
        config.setAllowCredentials(true);

        // ✅ 필요한 헤더만 명시적으로 허용
        config.addAllowedHeader("Authorization");
        config.addAllowedHeader("Content-Type");
        config.addAllowedHeader("Accept");
        config.addAllowedHeader("X-Requested-With");
        config.addAllowedHeader("X-CSRF-TOKEN");  // CSRF 토큰 헤더 (SPA 필수)
        config.addAllowedHeader("Idempotency-Key"); // 하마씨 아이템 구매 멱등 키
        config.addAllowedHeader("X-Client");      // 앱 식별 (로그인한 기기 이름, 예: hamalog-app/1.0 (iOS))

        // ✅ 필요한 HTTP 메서드만 허용
        config.addAllowedMethod("GET");
        config.addAllowedMethod("POST");
        config.addAllowedMethod("PUT");
        config.addAllowedMethod("PATCH");
        config.addAllowedMethod("DELETE");
        config.addAllowedMethod("OPTIONS");

        // 웹 앱이 읽어야 하는 응답 헤더 (기본으로는 CORS 단순 응답 헤더만 보인다)
        // Retry-After: 429·503 대기 시간 배너 "42초 뒤에" (QA R2-006), Content-Disposition: 내보내기·사진 파일 이름
        config.addExposedHeader("Retry-After");
        config.addExposedHeader("Content-Disposition");

        // ✅ Preflight 캐시 시간 설정 (1시간)
        config.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }
}

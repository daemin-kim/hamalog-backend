package com.Hamalog.security.oauth2;

import com.Hamalog.domain.member.Member;
import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.exception.member.AccountDeletionScheduledException;
import com.Hamalog.repository.member.MemberRepository;
import com.Hamalog.security.LoginClient;
import com.Hamalog.security.SecurityErrorResponseWriter;
import com.Hamalog.security.filter.TrustedProxyService;
import com.Hamalog.security.jwt.JwtTokenProvider;
import com.Hamalog.service.auth.LoginSessionService;
import com.Hamalog.service.oauth2.KakaoMemberService;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URI;
import java.util.HashSet;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.stereotype.Component;

@Component
public class OAuth2AuthenticationSuccessHandler implements AuthenticationSuccessHandler {

    private static final Logger log = LoggerFactory.getLogger(OAuth2AuthenticationSuccessHandler.class);

    private final JwtTokenProvider jwtTokenProvider;
    private final String redirectBase;
    private final MemberRepository memberRepository;
    private final LoginSessionService loginSessionService;
    private final TrustedProxyService trustedProxyService;
    private final Set<String> allowedRedirectHosts;

    // Default allowed hosts (development + production)
    private static final Set<String> DEFAULT_ALLOWED_HOSTS = Set.of(
        "localhost",
        "127.0.0.1",
        "api.hamalog.shop",
        "hamalog.shop"
    );

    public OAuth2AuthenticationSuccessHandler(
            JwtTokenProvider jwtTokenProvider,
            MemberRepository memberRepository,
            LoginSessionService loginSessionService,
            TrustedProxyService trustedProxyService,
            @Value("${hamalog.oauth2.redirect-uri:https://api.hamalog.shop/oauth/kakao}") String redirectBase,
            @Value("${hamalog.cors.allowed-origins:}") String allowedOrigins
    ) {
        this.jwtTokenProvider = jwtTokenProvider;
        this.memberRepository = memberRepository;
        this.loginSessionService = loginSessionService;
        this.trustedProxyService = trustedProxyService;

        // 허용된 origins에서 호스트 추출
        this.allowedRedirectHosts = extractHostsFromOrigins(allowedOrigins);
        log.info("[OAUTH2] Allowed redirect hosts: {}", allowedRedirectHosts);

        // Handle empty or relative path redirect URI by using default
        String effectiveRedirectBase = redirectBase;
        if (redirectBase == null || redirectBase.isBlank() || redirectBase.startsWith("/")) {
            effectiveRedirectBase = "https://api.hamalog.shop/oauth/kakao";
            log.warn("[OAUTH2] Invalid redirect URI '{}', using default: {}", redirectBase, effectiveRedirectBase);
        }

        // Validate redirect URI on startup
        if (!isValidRedirectUri(effectiveRedirectBase)) {
            throw new IllegalStateException("Invalid OAuth2 redirect URI configured: " + effectiveRedirectBase +
                ". Allowed hosts: " + allowedRedirectHosts);
        }
        this.redirectBase = effectiveRedirectBase;
        log.info("[OAUTH2] OAuth2 redirect URI configured: {}", this.redirectBase);
    }
    
    /**
     * CORS 허용 origins에서 호스트 목록 추출
     */
    private Set<String> extractHostsFromOrigins(String allowedOrigins) {
        Set<String> hosts = new HashSet<>(DEFAULT_ALLOWED_HOSTS);

        if (allowedOrigins != null && !allowedOrigins.isBlank()) {
            for (String origin : allowedOrigins.split(",")) {
                try {
                    String trimmed = origin.trim();
                    if (!trimmed.isEmpty()) {
                        URI uri = URI.create(trimmed);
                        String host = uri.getHost();
                        if (host != null) {
                            hosts.add(host);
                        }
                    }
                } catch (IllegalArgumentException e) {
                    log.warn("[OAUTH2] Invalid origin in allowed-origins: {}", origin);
                }
            }
        }

        return hosts;
    }

    /**
     * Security Fix: Validate redirect URI to prevent open redirect attacks
     */
    private boolean isValidRedirectUri(String uri) {
        try {
            URI parsed = URI.create(uri);
            String host = parsed.getHost();
            return host != null && allowedRedirectHosts.contains(host);
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    @Override
    public void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response, Authentication authentication) throws IOException, ServletException {
        Object principal = authentication.getPrincipal();
        String loginId;
        if (principal instanceof OAuth2User oAuth2User) {
            Object idObj = oAuth2User.getAttributes().get("id");
            if (idObj == null) {
                loginId = authentication.getName();
            } else {
                long kakaoId = ((Number) idObj).longValue();
                loginId = KakaoMemberService.toLoginId(kakaoId);
            }
        } else {
            loginId = authentication.getName();
        }

        Member member = memberRepository.findByLoginId(loginId)
                .orElseThrow(() -> new CustomException(ErrorCode.MEMBER_NOT_FOUND));
        if (member.isDeletionScheduled()) {
            // 탈퇴 유예 중 → 세션·쿠키 없이 403 (웹은 복구 토큰을 주지 않는다. 앱 로그인에서 복구)
            SecurityErrorResponseWriter.write(request, response,
                    AccountDeletionScheduledException.of(member.getDeletionDueAt()));
            return;
        }

        // 웹 로그인도 세션을 만든다 (refresh token 없이 access token 수명만큼). 로그인한 기기 목록·세션 종료 대상이 된다.
        LoginClient client = LoginClient.of(request, trustedProxyService.resolveClientIp(request).orElse(request.getRemoteAddr()));
        String sessionId = loginSessionService.startSession(member, client, false).sessionId();
        String token = jwtTokenProvider.createAccessToken(loginId, member.getMemberId(), sessionId);

        Cookie tokenCookie = new Cookie("auth_token", token);
        tokenCookie.setHttpOnly(true);
        tokenCookie.setSecure(true);
        tokenCookie.setPath("/");
        // 쿠키 수명은 JWT 수명과 같게 둔다 (예전엔 3600초 고정이라 만료된 토큰이 30분 더 남았다)
        tokenCookie.setMaxAge((int) jwtTokenProvider.getAccessTokenValiditySeconds());
        tokenCookie.setAttribute("SameSite", "Strict");
        response.addCookie(tokenCookie);

        response.setStatus(HttpServletResponse.SC_FOUND);
        response.setHeader("Location", redirectBase);
    }
}

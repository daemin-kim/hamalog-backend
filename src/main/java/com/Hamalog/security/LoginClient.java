package com.Hamalog.security;

import jakarta.servlet.http.HttpServletRequest;
import java.util.regex.Pattern;

/**
 * 로그인한 클라이언트 정보 (로그인 이력·세션 목록용)
 *
 * @param ipAddress   클라이언트 IP (신뢰 프록시를 거친 경우 원래 IP)
 * @param userAgent   User-Agent 원문 (최대 500자)
 * @param clientHeader 앱이 보내는 {@code X-Client} 헤더 (예: {@code hamalog-app/1.0 (iOS)}), 없으면 null
 */
public record LoginClient(String ipAddress, String userAgent, String clientHeader) {

    public static final String CLIENT_HEADER = "X-Client";
    private static final String UNKNOWN_IP = "unknown";
    private static final int MAX_IP_LENGTH = 45;
    private static final int MAX_USER_AGENT_LENGTH = 500;
    private static final int MAX_CLIENT_HEADER_LENGTH = 100;
    /** 웹으로 연 하마로그 앱(Expo web)의 X-Client: {@code hamalog-app/{버전} (Web)} */
    private static final Pattern WEB_APP_CLIENT =
            Pattern.compile("^hamalog-app/[^\\s(]+\\s*\\(\\s*web\\s*\\)", Pattern.CASE_INSENSITIVE);

    /** HTTP 요청 밖(스케줄러·테스트)에서 세션을 만들 때 */
    public static final LoginClient UNKNOWN = new LoginClient(UNKNOWN_IP, null, null);

    public LoginClient {
        ipAddress = (ipAddress == null || ipAddress.isBlank()) ? UNKNOWN_IP : truncate(ipAddress, MAX_IP_LENGTH);
        userAgent = sanitize(userAgent, MAX_USER_AGENT_LENGTH);
        clientHeader = sanitize(clientHeader, MAX_CLIENT_HEADER_LENGTH);
    }

    public static LoginClient of(HttpServletRequest request, String resolvedIp) {
        return new LoginClient(resolvedIp, request.getHeader("User-Agent"), request.getHeader(CLIENT_HEADER));
    }

    /**
     * 웹으로 연 하마로그 앱({@code X-Client: hamalog-app/1.0 (Web)})이 보낸 요청인지.
     * 웹은 refresh token 을 본문 대신 HttpOnly 쿠키로 주고받는다 ({@link RefreshTokenCookies}). 네이티브 앱은 {@code (iOS)}·{@code (Android)}.
     */
    public static boolean isWebApp(HttpServletRequest request) {
        return isWebApp(request.getHeader(CLIENT_HEADER));
    }

    /** X-Client 헤더 값이 웹으로 연 하마로그 앱인지 */
    public static boolean isWebApp(String clientHeader) {
        return clientHeader != null && WEB_APP_CLIENT.matcher(clientHeader.trim()).find();
    }

    private static String sanitize(String value, int maxLength) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return truncate(value.replaceAll("[\\r\\n\\t]", " ").trim(), maxLength);
    }

    private static String truncate(String value, int maxLength) {
        return value.length() > maxLength ? value.substring(0, maxLength) : value;
    }
}

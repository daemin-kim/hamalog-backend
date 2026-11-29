package com.Hamalog.security;

import jakarta.servlet.http.HttpServletRequest;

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

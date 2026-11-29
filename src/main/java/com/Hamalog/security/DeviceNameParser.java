package com.Hamalog.security;

import com.Hamalog.domain.security.LoginHistory.DeviceType;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * User-Agent·X-Client 로 사람이 읽는 기기 이름을 만든다 (로그인한 기기·로그인 기록 화면, gaps G-I3).
 *
 * <ul>
 *   <li>하마로그 앱: {@code X-Client: hamalog-app/1.0 (iOS)} → "iPhone · 하마로그 앱" (iPad UA 면 "iPad · 하마로그 앱"),
 *       Android → "Android · 하마로그 앱". 헤더가 없는 예전 앱도 RN 기본 UA(CFNetwork/Darwin, okhttp)로 알아본다.</li>
 *   <li>브라우저: "Chrome · Mac", "Safari · iPhone", "Edge · Windows" 처럼 브라우저 · 운영체제.
 *       웹으로 연 하마로그 앱({@code X-Client: hamalog-app/1.0 (Web)})도 브라우저로 본다.</li>
 *   <li>못 읽으면 "알 수 없는 기기".</li>
 * </ul>
 */
public final class DeviceNameParser {

    public static final String UNKNOWN_DEVICE = "알 수 없는 기기";
    private static final String APP_NAME = "하마로그 앱";
    private static final String SEPARATOR = " · ";
    private static final Pattern APP_CLIENT = Pattern.compile("^hamalog-app/[^\\s(]+\\s*\\(([^)]+)\\)", Pattern.CASE_INSENSITIVE);

    private DeviceNameParser() {}

    public record DeviceInfo(String name, DeviceType type) {}

    public static DeviceInfo parse(String userAgent, String clientHeader) {
        String ua = userAgent == null ? "" : userAgent;
        String lower = ua.toLowerCase(Locale.ROOT);

        String appPlatform = appPlatform(clientHeader, lower);
        if (appPlatform != null) {
            return appDevice(appPlatform, lower);
        }

        String os = operatingSystem(lower);
        String browser = browser(lower);
        DeviceType type = deviceType(lower);
        if (os != null && browser != null) {
            return new DeviceInfo(browser + SEPARATOR + os, type);
        }
        if (os != null) {
            return new DeviceInfo(os, type);
        }
        if (browser != null) {
            return new DeviceInfo(browser, type);
        }
        return new DeviceInfo(UNKNOWN_DEVICE, type);
    }

    /** "ios" / "android" / null */
    private static String appPlatform(String clientHeader, String lowerUa) {
        if (clientHeader != null) {
            Matcher matcher = APP_CLIENT.matcher(clientHeader.trim());
            if (matcher.find()) {
                String platform = matcher.group(1).toLowerCase(Locale.ROOT);
                if (platform.contains("ios") || platform.contains("iphone") || platform.contains("ipad")) {
                    return "ios";
                }
                if (platform.contains("android")) {
                    return "android";
                }
                if (platform.contains("web")) {
                    // 웹으로 연 앱(Expo web)은 브라우저 · 운영체제로 보여 준다 ("Chrome · Mac") - 아래 브라우저 규칙으로
                    return null;
                }
                return "other";
            }
        }
        // X-Client 를 붙이기 전 앱: iOS 네이티브 네트워킹(CFNetwork/Darwin), Android okhttp
        if (lowerUa.contains("cfnetwork") && lowerUa.contains("darwin")) {
            return "ios";
        }
        if (lowerUa.startsWith("okhttp/")) {
            return "android";
        }
        return null;
    }

    private static DeviceInfo appDevice(String platform, String lowerUa) {
        return switch (platform) {
            case "ios" -> lowerUa.contains("ipad")
                    ? new DeviceInfo("iPad" + SEPARATOR + APP_NAME, DeviceType.TABLET)
                    : new DeviceInfo("iPhone" + SEPARATOR + APP_NAME, DeviceType.MOBILE);
            case "android" -> new DeviceInfo("Android" + SEPARATOR + APP_NAME, DeviceType.MOBILE);
            default -> new DeviceInfo(APP_NAME, DeviceType.UNKNOWN);
        };
    }

    private static String operatingSystem(String ua) {
        if (ua.contains("ipad")) {
            return "iPad";
        }
        if (ua.contains("iphone") || ua.contains("ipod")) {
            return "iPhone";
        }
        if (ua.contains("android")) {
            return "Android";
        }
        if (ua.contains("cros")) {
            return "Chromebook";
        }
        if (ua.contains("macintosh") || ua.contains("mac os x")) {
            return "Mac";
        }
        if (ua.contains("windows")) {
            return "Windows";
        }
        if (ua.contains("linux")) {
            return "Linux";
        }
        return null;
    }

    // 순서 중요: Edge·삼성·웨일·오페라·카카오톡 UA 에도 "chrome"·"safari" 가 들어 있다
    private static String browser(String ua) {
        if (ua.contains("kakaotalk")) {
            return "카카오톡";
        }
        if (ua.contains("naver(inapp")) {
            return "네이버";
        }
        if (ua.contains("edg/") || ua.contains("edga/") || ua.contains("edgios/")) {
            return "Edge";
        }
        if (ua.contains("samsungbrowser")) {
            return "삼성 인터넷";
        }
        if (ua.contains("whale/")) {
            return "Whale";
        }
        if (ua.contains("opr/") || ua.contains("opera")) {
            return "Opera";
        }
        if (ua.contains("firefox/") || ua.contains("fxios/")) {
            return "Firefox";
        }
        if (ua.contains("chrome/") || ua.contains("crios/")) {
            return "Chrome";
        }
        if (ua.contains("safari/") && ua.contains("version/")) {
            return "Safari";
        }
        return null;
    }

    private static DeviceType deviceType(String ua) {
        if (ua.isEmpty()) {
            return DeviceType.UNKNOWN;
        }
        // iPad·안드로이드 태블릿(모바일 표시 없음)을 휴대폰보다 먼저 본다
        if (ua.contains("ipad") || ua.contains("tablet") || (ua.contains("android") && !ua.contains("mobile"))) {
            return DeviceType.TABLET;
        }
        if (ua.contains("mobile") || ua.contains("iphone") || ua.contains("android")) {
            return DeviceType.MOBILE;
        }
        if (ua.contains("windows") || ua.contains("macintosh") || ua.contains("linux") || ua.contains("cros")) {
            return DeviceType.DESKTOP;
        }
        return DeviceType.UNKNOWN;
    }
}

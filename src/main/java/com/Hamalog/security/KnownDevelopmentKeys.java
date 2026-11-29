package com.Hamalog.security;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.springframework.core.env.Environment;

/**
 * 저장소에 공개된 개발·테스트용 비밀 키와 자리표시자 — local·test 프로필 밖에서는 이 값으로 기동하지 않는다.
 *
 * <p>예전에는 application.properties 의 기본값으로 JWT 서명 키·개인정보 암호화 키가 들어 있어, 환경변수를 빠뜨린 채
 * dev·prod 프로필이 아닌 설정으로 띄우면 누구나 아는 키로 토큰을 위조하고 암호문을 풀 수 있었다.
 * 이제 기본값은 local·test 프로필 파일에만 있고, 다른 프로필에서 이 값이 쓰이면 기동을 멈춘다.
 */
public final class KnownDevelopmentKeys {

    /** application-local·application-test·테스트 코드에 적힌 키 (공개된 값) */
    private static final Set<String> KNOWN_KEYS = Set.of(
            "MDEyMzQ1Njc4OUFCQ0RFRjAxMjM0NTY3ODlBQkNERUY=",
            "QUJDREVGMDEyMzQ1Njc4OUFCQ0RFRjAxMjM0NTY3ODk=",
            "8JKaoiPi4BnotRjyMjwyWFQFv0mIErwD1dsr5i5BDRc=",
            "dxxQRAud2VfV7VgNmcEzX8CtYoIB+kVO6EzPMHUSO8w=",
            "dGVzdC1zZWNyZXQta2V5LWZvci1qd3QtdG9rZW4tZ2VuZXJhdGlvbi1tdXN0LWJlLWF0LWxlYXN0LTI1Ni1iaXRz",
            "+ZFRGoRl5CElrJfikdx1TmzQ3U8OJ+J6im5OMjuvsqE=");

    /** .env.example 등의 자리표시자 조각 */
    private static final List<String> PLACEHOLDER_MARKERS =
            List.of("<", ">", "generate", "change_me", "changeme", "your_", "your-", "placeholder", "replace");

    private static final Set<String> DEVELOPMENT_PROFILES = Set.of("local", "test");

    private KnownDevelopmentKeys() {}

    public static boolean isKnownOrPlaceholder(String key) {
        if (key == null) {
            return false;
        }
        String trimmed = key.trim();
        if (KNOWN_KEYS.contains(trimmed)) {
            return true;
        }
        String lower = trimmed.toLowerCase(Locale.ROOT);
        return PLACEHOLDER_MARKERS.stream().anyMatch(lower::contains);
    }

    /** local 또는 test 프로필이고 prod 가 아니면 true */
    public static boolean isDevelopmentProfile(Environment environment) {
        List<String> profiles = Arrays.asList(environment.getActiveProfiles());
        return !profiles.contains("prod") && profiles.stream().anyMatch(DEVELOPMENT_PROFILES::contains);
    }

    /**
     * local·test 프로필이 아닌데 공개된 키·자리표시자를 쓰면 기동을 멈춘다.
     *
     * @param keyName   오류 메시지용 이름 (예: JWT_SECRET)
     * @throws IllegalStateException 공개된 키·자리표시자를 local·test 밖에서 쓸 때
     */
    public static void rejectOutsideDevelopment(String key, Environment environment, String keyName) {
        if (isKnownOrPlaceholder(key) && !isDevelopmentProfile(environment)) {
            throw new IllegalStateException(String.format(
                    "⛔ %s 에 저장소에 공개된 개발용 키 또는 자리표시자가 들어 있습니다 (활성 프로필: %s). "
                            + "local·test 프로필 밖에서는 쓸 수 없습니다. 새 키를 만들어 환경변수로 넣으세요: openssl rand -base64 32",
                    keyName, Arrays.toString(environment.getActiveProfiles())));
        }
    }
}

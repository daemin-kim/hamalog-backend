package com.Hamalog.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HexFormat;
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

    /**
     * application-local·application-test·테스트 코드에 적힌 키 (공개된 값) 의 SHA-256 (hex).
     * 키 값 자체를 또 한 벌 적지 않으려고 해시로 둔다 (비밀 스캐너도 같은 값을 새 노출로 잡지 않게).
     */
    private static final Set<String> KNOWN_KEY_SHA256 = Set.of(
            "a1c77503f5b0710219f6ddf041229760a6960919472d9124cb3e422609c4bd8e",
            "2c9ca80a8af599d552ff8ad8afd44ac639b060f45e2bc8b9f25fc879e061bc0e",
            "3a178f239889359055d23ec615178543c9a2771ec3d41da5e7cdf83ce1bddf73",
            "0793e029257311f587a5cae30e2e73b6322a863d7b698718d02f8267f8e4020b",
            "bb2d732598394569b930bd99830ebb93bd10e15ba7929adb2748752ea3e30483",
            "af2586c911ed4716e8683387ea657c2662c0f934ae72833a0d266896102d55e9");

    /** .env.example 등의 자리표시자 조각 */
    private static final List<String> PLACEHOLDER_MARKERS =
            List.of("<", ">", "generate", "change_me", "changeme", "your_", "your-", "placeholder", "replace");

    private static final Set<String> DEVELOPMENT_PROFILES = Set.of("local", "test");

    private KnownDevelopmentKeys() {}

    private static String sha256Hex(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 을 쓸 수 없습니다", e);
        }
    }

    public static boolean isKnownOrPlaceholder(String key) {
        if (key == null) {
            return false;
        }
        String trimmed = key.trim();
        if (KNOWN_KEY_SHA256.contains(sha256Hex(trimmed))) {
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

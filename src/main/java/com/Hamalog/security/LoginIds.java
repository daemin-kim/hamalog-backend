package com.Hamalog.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.Normalizer;
import java.util.HexFormat;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * 로그인 ID(이메일) 규칙 모음
 *
 * <ul>
 *   <li>소셜 로그인 회원의 내부 loginId 도메인({@value #SOCIAL_INTERNAL_DOMAIN}) — 이메일 가입에 쓸 수 없다.
 *       예전에는 {@code kakao_<id>@oauth2.internal} 로 먼저 가입해 두면 그 카카오 사용자의 첫 로그인이
 *       공격자가 비밀번호를 아는 계정으로 이어졌다.</li>
 *   <li>비교용 정규형 — MySQL {@code utf8mb4_unicode_ci} 는 대소문자·악센트·무시 문자만 다른 값을 같다고 본다.
 *       예약 도메인 검사와 로그인 실패 횟수 키는 이 정규형으로 비교해 "다른 글자처럼 보이는 같은 계정" 으로 우회하지 못하게 한다.</li>
 * </ul>
 */
public final class LoginIds {

    /** 소셜 로그인 회원의 내부 loginId 도메인 ({@code kakao_<회원번호>@oauth2.internal}, {@code apple_<sub>@oauth2.internal}) */
    public static final String SOCIAL_INTERNAL_DOMAIN = "oauth2.internal";

    /** NFKD 분해 후 지울 문자: 결합 기호(악센트), 서식 문자(폭 없는 공백 등), 제어 문자 */
    private static final Pattern IGNORABLE = Pattern.compile("[\\p{M}\\p{Cf}\\p{Cc}]");

    private LoginIds() {}

    /**
     * 비교용 정규형. 앞뒤 공백 제거 → NFKD → 결합 기호·서식·제어 문자 제거 → 소문자.
     * 화면 표시·저장에는 쓰지 않는다 (비교·해시 키 전용).
     */
    public static String canonical(String loginId) {
        if (loginId == null) {
            return "";
        }
        String decomposed = Normalizer.normalize(loginId.strip(), Normalizer.Form.NFKD);
        return IGNORABLE.matcher(decomposed).replaceAll("").toLowerCase(Locale.ROOT).strip();
    }

    /**
     * 이메일 가입·가입 여부 확인에 쓸 수 없는 loginId 인지 (소셜 로그인 내부 도메인과 그 하위 도메인).
     */
    public static boolean isReservedSocialLoginId(String loginId) {
        String canonical = canonical(loginId);
        int at = canonical.lastIndexOf('@');
        if (at < 0) {
            return false;
        }
        String domain = canonical.substring(at + 1);
        while (domain.endsWith(".")) {
            domain = domain.substring(0, domain.length() - 1);
        }
        return domain.equals(SOCIAL_INTERNAL_DOMAIN) || domain.endsWith("." + SOCIAL_INTERNAL_DOMAIN);
    }

    /**
     * 정규형의 SHA-256 hex. Redis 키 등 로그·저장소에 이메일 원문을 남기지 않을 때 쓴다.
     */
    public static String canonicalHash(String loginId) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(canonical(loginId).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}

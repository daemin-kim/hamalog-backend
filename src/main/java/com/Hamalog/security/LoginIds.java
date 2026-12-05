package com.Hamalog.security;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * 로그인 ID(이메일) 규칙 모음
 *
 * <ul>
 *   <li>소셜 로그인 회원의 내부 loginId 도메인({@value #SOCIAL_INTERNAL_DOMAIN}) — 이메일 가입에 쓸 수 없다.
 *       예전에는 {@code kakao_<id>@oauth2.internal} 로 먼저 가입해 두면 그 카카오 사용자의 첫 로그인이
 *       공격자가 비밀번호를 아는 계정으로 이어졌다.</li>
 *   <li>받는 형식({@link #PATTERN}) — 출력 가능한 ASCII 이메일만. MySQL {@code utf8mb4_unicode_ci} 는 대소문자·악센트·
 *       무시 문자(U+06DE 등)·{@code ß}={@code ss}·아라비아 숫자·결합 라틴 글자(U+0363~036F)까지 같다고 보는데, 자바 쪽
 *       정규형으로는 그 규칙을 다 따라갈 수 없다 (2026-11 보안 점검: 잠긴 계정에 그런 변형 ID 로 새 실패 횟수를 받아 로그인).
 *       ASCII 만 받고 {@link #normalize 소문자로 정규화}하면 자바의 같음과 DB 의 같음이 일치한다
 *       (ASCII 에서 이 콜레이션이 더 같다고 보는 것은 대소문자와 뒤 공백뿐 — 둘 다 정규화·형식에서 걸러진다).
 *       한글 도메인(IDN)은 punycode({@code xn--…})로 받는다.</li>
 *   <li>비교용 정규형({@link #canonical}) — 형식 검사 전 단계(레이트 리밋 키, 없는 이메일의 잠금 키)용. 로그인 잠금은
 *       DB 가 찾은 회원 ID 로 세므로 정규형이 콜레이션과 달라도 한 계정의 횟수가 갈리지 않는다.</li>
 * </ul>
 */
public final class LoginIds {

    /** 소셜 로그인 회원의 내부 loginId 도메인 ({@code google_<sub>@oauth2.internal}, 예전 {@code kakao_<회원번호>@…}·{@code apple_<sub>@…}) */
    public static final String SOCIAL_INTERNAL_DOMAIN = "oauth2.internal";

    /** 로그인 ID 최대 길이 (member.login_id VARCHAR(100)) */
    public static final int MAX_LENGTH = 100;

    /**
     * 로그인 ID(이메일)로 받는 형식 — {@link #normalize} 뒤의 값에 적용한다 (요청 DTO 의 {@code @Pattern}).
     * 로컬 부분은 '@' 를 뺀 출력 가능한 ASCII(0x21~0x7E), 도메인은 영문·숫자·점·하이픈, 최상위 도메인은 영문 2자 이상
     * 또는 punycode({@code xn--…}). 공백·제어 문자·비ASCII(결합 기호·전각·다른 문자 체계의 숫자 등)는 받지 않는다.
     */
    public static final String PATTERN =
            "^[\\x21-\\x3F\\x41-\\x7E]++@[A-Za-z0-9.-]+\\.(?:[A-Za-z]{2,}|xn--[A-Za-z0-9-]+)$";

    private static final Pattern COMPILED_PATTERN = Pattern.compile(PATTERN);

    /** NFKD 분해 후 지울 문자: 결합 기호(악센트), 서식 문자(폭 없는 공백 등), 제어 문자 */
    private static final Pattern IGNORABLE = Pattern.compile("[\\p{M}\\p{Cf}\\p{Cc}]");

    private LoginIds() {}

    /**
     * 요청으로 받은 로그인 ID 정규화: 앞뒤 공백 제거 → 소문자(Locale.ROOT). 형식({@link #PATTERN}) 검사와 저장·조회는 이 값으로 한다.
     * null 은 그대로 둔다 ({@code @NotBlank} 가 잡는다).
     */
    public static String normalize(String loginId) {
        return loginId == null ? null : loginId.strip().toLowerCase(Locale.ROOT);
    }

    /** {@link #normalize} 한 값이 받는 형식({@link #PATTERN}, 최대 {@value #MAX_LENGTH}자)인지 */
    public static boolean isAcceptable(String normalizedLoginId) {
        return normalizedLoginId != null && normalizedLoginId.length() <= MAX_LENGTH
                && COMPILED_PATTERN.matcher(normalizedLoginId).matches();
    }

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
        return TokenDigests.sha256Hex(canonical(loginId));
    }
}

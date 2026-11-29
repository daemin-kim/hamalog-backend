package com.Hamalog.domain.report;

/**
 * 받침에 따라 바뀌는 조사 (이에요/예요, 이고/고, 이/가)
 *
 * 증상·기분 이름은 사용자가 직접 입력할 수 있어 문장 템플릿에 조사를 고정할 수 없다.
 * 판단 기준은 이름의 마지막 글자이며, 끝의 괄호·따옴표·공백 같은 기호는 건너뛴다 ("주의력 저하(멍함)" → "함").
 * 한글이 아닌 끝 글자는 숫자만 읽는 법으로 판단하고(0·1·3·6·7·8 은 받침 있음), 영문 등은 받침 없음으로 본다.
 */
public enum KoreanParticle {

    /** 이에요 / 예요 */
    COPULA("이에요", "예요"),

    /** 이고 / 고 */
    AND("이고", "고"),

    /** 이 / 가 */
    SUBJECT("이", "가"),

    /** 과 / 와 */
    WITH("과", "와");

    private final String withFinalConsonant;
    private final String withoutFinalConsonant;

    KoreanParticle(String withFinalConsonant, String withoutFinalConsonant) {
        this.withFinalConsonant = withFinalConsonant;
        this.withoutFinalConsonant = withoutFinalConsonant;
    }

    /**
     * 템플릿에 쓰는 표기 (받침 있는 쪽)
     */
    public String token() {
        return withFinalConsonant;
    }

    /**
     * 단어 뒤에 붙일 조사
     */
    public String after(CharSequence word) {
        return hasFinalConsonant(word) ? withFinalConsonant : withoutFinalConsonant;
    }

    public static KoreanParticle fromToken(String token) {
        for (KoreanParticle particle : values()) {
            if (particle.withFinalConsonant.equals(token)) {
                return particle;
            }
        }
        throw new IllegalArgumentException("알 수 없는 조사: " + token);
    }

    /**
     * 마지막 글자에 받침이 있는지
     */
    public static boolean hasFinalConsonant(CharSequence word) {
        for (int i = word.length() - 1; i >= 0; i--) {
            char c = word.charAt(i);
            if (c >= '가' && c <= '힣') {
                return (c - '가') % 28 != 0;
            }
            if (c >= '0' && c <= '9') {
                return "013678".indexOf(c) >= 0;
            }
            if (Character.isLetter(c)) {
                return false;
            }
            // 괄호·따옴표·공백·기호는 건너뛴다
        }
        return false;
    }
}

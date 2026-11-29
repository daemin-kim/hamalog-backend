package com.Hamalog.validation;

import java.text.BreakIterator;
import java.util.Locale;

/**
 * 사용자 입력 글자 수 = 보이는 글자(grapheme cluster) 수 (QA-015 확정).
 *
 * <p>Java {@code String.length()} 는 UTF-16 단위라 이모지 하나("💊")를 2, 가족 이모지("👨‍👩‍👧‍👦")를 11 로 센다.
 * 앱의 글자 수 표시와 맞추려고 {@link BreakIterator#getCharacterInstance()}(JDK 20+ 확장 grapheme cluster 규칙,
 * ZWJ 이모지·국기·피부색 이모지를 한 글자로 셈)로 센다.
 *
 * <p>결합 문자를 수백 개 붙인 '한 글자' 같은 남용을 막고 컬럼 크기를 정하려고, UTF-16 길이도 글자 수 한도 ×
 * {@value #MAX_UTF16_UNITS_PER_GRAPHEME} 까지만 받는다 (평균 기준이라 가족 이모지 같은 긴 글자가 섞여도 충분).
 * 그래서 한도 N 글자 필드의 최악 크기는 UTF-16 8N 단위 = 코드 포인트 8N 개 = UTF-8 24N 바이트다.
 */
public final class TextLength {

    /** 한 글자당 평균 UTF-16 단위 상한 (컬럼 크기 계산 기준) */
    public static final int MAX_UTF16_UNITS_PER_GRAPHEME = 8;

    private TextLength() {
    }

    /**
     * 보이는 글자 수
     */
    public static int graphemes(CharSequence text) {
        if (text == null || text.isEmpty()) {
            return 0;
        }
        BreakIterator iterator = BreakIterator.getCharacterInstance(Locale.ROOT);
        iterator.setText(text.toString());
        int count = 0;
        while (iterator.next() != BreakIterator.DONE) {
            count++;
        }
        return count;
    }

    /**
     * 보이는 글자 수가 max 이하이고, UTF-16 길이가 max × 8 이하인지
     */
    public static boolean fits(CharSequence text, int max) {
        if (text == null) {
            return true;
        }
        return text.length() <= (long) max * MAX_UTF16_UNITS_PER_GRAPHEME && graphemes(text) <= max;
    }

    /**
     * 한도 max 글자 필드의 컬럼 길이 (VARCHAR 문자 수 = UTF-16 단위 기준, H2·MySQL 모두 넉넉)
     */
    public static int columnLength(int max) {
        return max * MAX_UTF16_UNITS_PER_GRAPHEME;
    }
}

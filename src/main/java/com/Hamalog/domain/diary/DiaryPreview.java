package com.Hamalog.domain.diary;

/**
 * 마음 일기 미리보기 (하루 로그 카드의 "내용 첫 줄 말줄임", ux home.md §3)
 *
 * - 자유 형식: 본문, 템플릿 형식: 답변 1~4 중 처음으로 내용이 있는 답변의 첫 줄
 * - 앞뒤 공백을 지우고 최대 {@value #MAX_LENGTH}자(코드 포인트 기준). 넘으면 잘라서 "…" 을 붙인다
 * - 기분만 기록한 일기·내용이 없으면 null (앱이 "기분만 기록했어요" 를 보여줌)
 */
public final class DiaryPreview {

    /** 미리보기 최대 글자 수 ("…" 제외) */
    public static final int MAX_LENGTH = 40;

    private static final String ELLIPSIS = "…";

    private DiaryPreview() {
    }

    public static String of(MoodDiary diary) {
        if (diary == null || diary.getDiaryType() == DiaryType.MOOD_ONLY) {
            return null;
        }
        if (diary.getDiaryType() == DiaryType.TEMPLATE) {
            return firstLine(diary.getTemplateAnswer1(), diary.getTemplateAnswer2(),
                    diary.getTemplateAnswer3(), diary.getTemplateAnswer4());
        }
        return firstLine(diary.getFreeContent());
    }

    /**
     * 처음으로 내용이 있는 글의 첫 줄 (최대 MAX_LENGTH 자)
     */
    static String firstLine(String... texts) {
        for (String text : texts) {
            if (text == null) {
                continue;
            }
            for (String line : text.split("\\R")) {
                String stripped = line.strip();
                if (!stripped.isEmpty()) {
                    return truncate(stripped);
                }
            }
        }
        return null;
    }

    private static String truncate(String line) {
        if (line.codePointCount(0, line.length()) <= MAX_LENGTH) {
            return line;
        }
        int end = line.offsetByCodePoints(0, MAX_LENGTH);
        return line.substring(0, end).stripTrailing() + ELLIPSIS;
    }
}

package com.Hamalog.domain.diary;

import static com.Hamalog.support.RecordTestFixtures.freeFormDiary;
import static com.Hamalog.support.RecordTestFixtures.member;
import static com.Hamalog.support.RecordTestFixtures.moodOnlyDiary;
import static com.Hamalog.support.RecordTestFixtures.templateDiary;
import static org.assertj.core.api.Assertions.assertThat;

import com.Hamalog.domain.member.Member;
import java.time.LocalDate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("마음 일기 미리보기 테스트")
class DiaryPreviewTest {

    private static final LocalDate DATE = LocalDate.of(2026, 11, 29);
    private final Member member = member(1L);

    private String freeForm(String content) {
        return DiaryPreview.of(freeFormDiary(1L, member, DATE, MoodType.PEACEFUL, content));
    }

    @Test
    @DisplayName("기분만 기록한 일기는 null")
    void moodOnlyIsNull() {
        assertThat(DiaryPreview.of(moodOnlyDiary(1L, member, DATE, MoodType.SAD))).isNull();
        assertThat(DiaryPreview.of(null)).isNull();
    }

    @Test
    @DisplayName("자유 형식은 첫 번째 내용 있는 줄을 앞뒤 공백 없이")
    void freeFormFirstLine() {
        assertThat(freeForm("산책했다")).isEqualTo("산책했다");
        assertThat(freeForm("\n   \n  오늘은 산책했다  \n두 번째 줄")).isEqualTo("오늘은 산책했다");
        assertThat(freeForm("   ")).isNull();
    }

    @Test
    @DisplayName("40자까지는 그대로, 넘으면 40자에서 잘라 … 을 붙인다 (이모지도 1자)")
    void truncatesAtFortyCodePoints() {
        String forty = "가".repeat(40);
        assertThat(freeForm(forty)).isEqualTo(forty);
        assertThat(freeForm(forty + "나")).isEqualTo(forty + "…");

        String emojis = "😀".repeat(41);
        assertThat(freeForm(emojis)).isEqualTo("😀".repeat(40) + "…");
    }

    @Test
    @DisplayName("템플릿 형식은 처음으로 내용이 있는 답변의 첫 줄")
    void templateFirstAnsweredQuestion() {
        MoodDiary diary = templateDiary(1L, member, DATE, MoodType.HAPPY, "  ", "친구를 만났다\n즐거웠다", "c", "d");

        assertThat(DiaryPreview.of(diary)).isEqualTo("친구를 만났다");
    }
}

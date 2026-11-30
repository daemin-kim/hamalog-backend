package com.Hamalog.domain.diary;

import com.Hamalog.common.time.AppClock;
import com.Hamalog.domain.member.Member;
import com.Hamalog.security.encryption.EncryptedStringConverter;
import com.Hamalog.validation.MaxGraphemes;
import jakarta.persistence.*;
import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.*;

@Entity
@Getter
@Builder(toBuilder = true)
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
@EqualsAndHashCode(of = "moodDiaryId")
@Table(name = "mood_diary",
       uniqueConstraints = @UniqueConstraint(columnNames = {"member_id", "diary_date"}),
       // member_id 단일 인덱스는 유니크 (member_id, diary_date) 와 겹쳐 V24 에서 지웠다
       indexes = @Index(name = "idx_mood_diary_diary_date", columnList = "diary_date"))
public class MoodDiary {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "mood_diary_id")
    private Long moodDiaryId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "member_id", nullable = false)
    private Member member;

    @Column(name = "diary_date", nullable = false)
    private LocalDate diaryDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "mood_type", nullable = false, length = 20)
    private MoodType moodType;

    @Enumerated(EnumType.STRING)
    @Column(name = "diary_type", nullable = false, length = 20)
    private DiaryType diaryType;

    // 본문은 평문 최대 500자(템플릿 답변)·1500자(자유 형식, 보이는 글자 기준)지만 암호화(AES-GCM + Base64)하면
    // 최악(UTF-16 8단위/글자, UTF-8 24바이트/글자) 16,040자·48,040자가 된다 → 컬럼은 TEXT (V22, 65,535바이트).
    @Column(name = "template_answer1", columnDefinition = "TEXT")
    @MaxGraphemes(value = 500, message = "{moodDiary.templateAnswer1.size}")
    @Convert(converter = EncryptedStringConverter.class)
    private String templateAnswer1;

    @Column(name = "template_answer2", columnDefinition = "TEXT")
    @MaxGraphemes(value = 500, message = "{moodDiary.templateAnswer2.size}")
    @Convert(converter = EncryptedStringConverter.class)
    private String templateAnswer2;

    @Column(name = "template_answer3", columnDefinition = "TEXT")
    @MaxGraphemes(value = 500, message = "{moodDiary.templateAnswer3.size}")
    @Convert(converter = EncryptedStringConverter.class)
    private String templateAnswer3;

    @Column(name = "template_answer4", columnDefinition = "TEXT")
    @MaxGraphemes(value = 500, message = "{moodDiary.templateAnswer4.size}")
    @Convert(converter = EncryptedStringConverter.class)
    private String templateAnswer4;

    @Column(name = "free_content", columnDefinition = "TEXT")
    @MaxGraphemes(value = 1500, message = "{moodDiary.freeContent.size}")
    @Convert(converter = EncryptedStringConverter.class)
    private String freeContent;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Version
    private Long version;

    @PrePersist
    protected void onCreate() {
        this.createdAt = AppClock.now();
        if (this.diaryDate == null) {
            this.diaryDate = AppClock.today();
        }
    }

    public static MoodDiary createTemplateType(Member member, LocalDate diaryDate, MoodType moodType,
                                                String answer1, String answer2, String answer3, String answer4) {
        return MoodDiary.builder()
                .member(member)
                .diaryDate(diaryDate)
                .moodType(moodType)
                .diaryType(DiaryType.TEMPLATE)
                .templateAnswer1(answer1)
                .templateAnswer2(answer2)
                .templateAnswer3(answer3)
                .templateAnswer4(answer4)
                .build();
    }

    public static MoodDiary createFreeFormType(Member member, LocalDate diaryDate, MoodType moodType, String content) {
        return MoodDiary.builder()
                .member(member)
                .diaryDate(diaryDate)
                .moodType(moodType)
                .diaryType(DiaryType.FREE_FORM)
                .freeContent(content)
                .build();
    }

    public static MoodDiary createMoodOnlyType(Member member, LocalDate diaryDate, MoodType moodType) {
        return MoodDiary.builder()
                .member(member)
                .diaryDate(diaryDate)
                .moodType(moodType)
                .diaryType(DiaryType.MOOD_ONLY)
                .build();
    }

    /**
     * 기분만 남기는 간단 일기로 수정 (본문 삭제)
     */
    public void updateAsMoodOnlyType(MoodType moodType) {
        this.moodType = moodType;
        this.diaryType = DiaryType.MOOD_ONLY;
        this.freeContent = null;
        this.templateAnswer1 = null;
        this.templateAnswer2 = null;
        this.templateAnswer3 = null;
        this.templateAnswer4 = null;
    }

    /**
     * 템플릿 형식으로 일기 내용 수정
     */
    public void updateAsTemplateType(MoodType moodType, String answer1, String answer2,
                                      String answer3, String answer4) {
        this.moodType = moodType;
        this.diaryType = DiaryType.TEMPLATE;
        this.templateAnswer1 = answer1;
        this.templateAnswer2 = answer2;
        this.templateAnswer3 = answer3;
        this.templateAnswer4 = answer4;
        this.freeContent = null;
    }

    /**
     * 자유 형식으로 일기 내용 수정
     */
    public void updateAsFreeFormType(MoodType moodType, String content) {
        this.moodType = moodType;
        this.diaryType = DiaryType.FREE_FORM;
        this.freeContent = content;
        this.templateAnswer1 = null;
        this.templateAnswer2 = null;
        this.templateAnswer3 = null;
        this.templateAnswer4 = null;
    }

    // ========== 도메인 로직 (비즈니스 규칙) ==========

    /**
     * 템플릿 형식 일기인지 확인
     * @return 템플릿 형식이면 true
     */
    public boolean isTemplateType() {
        return this.diaryType == DiaryType.TEMPLATE;
    }

    /**
     * 자유 형식 일기인지 확인
     * @return 자유 형식이면 true
     */
    public boolean isFreeFormType() {
        return this.diaryType == DiaryType.FREE_FORM;
    }

    /**
     * 긍정적인 기분인지 확인
     * @return HAPPY, EXCITED, PEACEFUL 중 하나면 true
     */
    public boolean isPositiveMood() {
        return this.moodType == MoodType.HAPPY
            || this.moodType == MoodType.EXCITED
            || this.moodType == MoodType.PEACEFUL;
    }

    /**
     * 부정적인 기분인지 확인
     * @return ANXIOUS, LETHARGIC, ANGRY, SAD 중 하나면 true
     */
    public boolean isNegativeMood() {
        return this.moodType == MoodType.ANXIOUS
            || this.moodType == MoodType.LETHARGIC
            || this.moodType == MoodType.ANGRY
            || this.moodType == MoodType.SAD;
    }

    /**
     * 오늘 작성된 일기인지 확인
     * @return 오늘 날짜 일기면 true
     */
    public boolean isToday() {
        return this.diaryDate.equals(AppClock.today());
    }

    /**
     * 특정 날짜 범위 내 일기인지 확인
     * @param startDate 시작일 (포함)
     * @param endDate 종료일 (포함)
     * @return 범위 내 일기면 true
     */
    public boolean isWithinDateRange(LocalDate startDate, LocalDate endDate) {
        return !this.diaryDate.isBefore(startDate) && !this.diaryDate.isAfter(endDate);
    }

    /**
     * 일기에 내용이 있는지 확인
     * @return 템플릿 답변 또는 자유 내용이 있으면 true
     */
    public boolean hasContent() {
        if (isTemplateType()) {
            return hasAnyTemplateAnswer();
        }
        return this.freeContent != null && !this.freeContent.isBlank();
    }

    /**
     * 템플릿 답변이 하나라도 있는지 확인
     */
    private boolean hasAnyTemplateAnswer() {
        return (this.templateAnswer1 != null && !this.templateAnswer1.isBlank())
            || (this.templateAnswer2 != null && !this.templateAnswer2.isBlank())
            || (this.templateAnswer3 != null && !this.templateAnswer3.isBlank())
            || (this.templateAnswer4 != null && !this.templateAnswer4.isBlank());
    }

    /**
     * 기분 설명 조회
     * @return 기분 타입의 한글 설명
     */
    public String getMoodDescription() {
        return this.moodType.getDescription();
    }
}

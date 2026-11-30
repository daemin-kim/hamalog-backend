package com.Hamalog.service.diary;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import com.Hamalog.domain.diary.DiaryType;
import com.Hamalog.domain.diary.MoodDiary;
import com.Hamalog.domain.diary.MoodType;
import com.Hamalog.domain.hama.MissionCode;
import com.Hamalog.domain.member.Member;
import com.Hamalog.dto.diary.request.MoodDiaryCreateRequest;
import com.Hamalog.dto.diary.request.MoodDiaryUpdateRequest;
import com.Hamalog.dto.diary.response.MoodDiaryListResponse;
import com.Hamalog.dto.diary.response.MoodDiaryResponse;
import com.Hamalog.dto.hama.response.MissionRewardResponse;
import com.Hamalog.exception.diary.DiaryAlreadyExistsException;
import com.Hamalog.exception.diary.InvalidDiaryTypeException;
import com.Hamalog.exception.diary.MoodDiaryNotFoundException;
import com.Hamalog.exception.member.MemberNotFoundException;
import com.Hamalog.repository.diary.MoodDiaryRepository;
import com.Hamalog.repository.member.MemberRepository;
import com.Hamalog.service.hama.MissionRewardService;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

@ExtendWith(MockitoExtension.class)
@DisplayName("MoodDiaryService 테스트")
class MoodDiaryServiceTest {

    @Mock
    private MoodDiaryRepository moodDiaryRepository;

    @Mock
    private MemberRepository memberRepository;

    @Mock
    private MissionRewardService missionRewardService;

    /** 업무 시각 (오늘 = 2026-11-29) */
    @org.mockito.Spy
    private java.time.Clock clock = java.time.Clock.fixed(
            LocalDateTime.of(2026, 11, 29, 12, 0).atZone(java.time.ZoneId.of("Asia/Seoul")).toInstant(),
            java.time.ZoneId.of("Asia/Seoul"));

    @InjectMocks
    private MoodDiaryService moodDiaryService;

    private Member member;

    @BeforeEach
    void setUp() {
        member = Member.builder()
                .memberId(1L)
                .loginId("user@example.com")
                .password("encoded")
                .name("사용자")
                .phoneNumber("01012345678")
                .nickName("테스터")
                .birth(LocalDate.of(1990, 1, 1))
                .createdAt(LocalDateTime.now())
                .version(0L)
                .build();
    }

    @Test
    @DisplayName("템플릿 마음 일기 생성 성공")
    void createMoodDiary_Template_Success() {
        // given
        MoodDiaryCreateRequest request = new MoodDiaryCreateRequest(
                LocalDate.of(2025, 12, 1),
                MoodType.HAPPY,
                DiaryType.TEMPLATE,
                "A1", "A2", "A3", "A4",
                null
        );

        MoodDiary savedDiary = buildTemplateDiary(10L, request.diaryDate());

        when(memberRepository.findById(1L)).thenReturn(Optional.of(member));
        when(moodDiaryRepository.existsByMemberAndDiaryDate(member, request.diaryDate())).thenReturn(false);
        when(moodDiaryRepository.saveAndFlush(any(MoodDiary.class))).thenReturn(savedDiary);

        // when
        MoodDiaryResponse response = moodDiaryService.createMoodDiary(1L, request);

        // then
        assertThat(response.moodDiaryId()).isEqualTo(10L);
        assertThat(response.diaryType()).isEqualTo(DiaryType.TEMPLATE);
        assertThat(response.templateAnswer1()).isEqualTo("A1");
        assertThat(response.rewards()).isEmpty();

        verify(moodDiaryRepository).saveAndFlush(any(MoodDiary.class));
        verify(missionRewardService).rewardMoodRecorded(1L, request.diaryDate());
        // 중복 확인 한 번만 (예전에는 연속 작성일을 세느라 지난 날짜마다 최대 365번 더 조회했다)
        verify(moodDiaryRepository, times(1)).existsByMemberAndDiaryDate(any(), any());
    }

    @Test
    @DisplayName("마음 일기 생성 시 지급된 기분 기록 보상을 응답에 담는다")
    void createMoodDiary_IncludesMissionReward() {
        // given
        MoodDiaryCreateRequest request = new MoodDiaryCreateRequest(
                LocalDate.of(2025, 12, 3), MoodType.SAD, DiaryType.MOOD_ONLY,
                null, null, null, null, null);
        MoodDiary savedDiary = buildFreeFormDiary(12L, request.diaryDate(), null);
        MissionRewardResponse reward = new MissionRewardResponse(MissionCode.MOOD_RECORDED, "기분 기록", 5, 5);

        when(memberRepository.findById(1L)).thenReturn(Optional.of(member));
        when(moodDiaryRepository.existsByMemberAndDiaryDate(member, request.diaryDate())).thenReturn(false);
        when(moodDiaryRepository.saveAndFlush(any(MoodDiary.class))).thenReturn(savedDiary);
        when(missionRewardService.rewardMoodRecorded(1L, request.diaryDate())).thenReturn(List.of(reward));

        // when
        MoodDiaryResponse response = moodDiaryService.createMoodDiary(1L, request);

        // then
        assertThat(response.rewards()).containsExactly(reward);
    }

    @Test
    @DisplayName("자유 형식 마음 일기 생성 성공")
    void createMoodDiary_FreeForm_Success() {
        // given
        MoodDiaryCreateRequest request = new MoodDiaryCreateRequest(
                LocalDate.of(2025, 12, 2),
                MoodType.PEACEFUL,
                DiaryType.FREE_FORM,
                null, null, null, null,
                "평온한 하루"
        );

        MoodDiary savedDiary = buildFreeFormDiary(11L, request.diaryDate(), "평온한 하루");

        when(memberRepository.findById(1L)).thenReturn(Optional.of(member));
        when(moodDiaryRepository.existsByMemberAndDiaryDate(member, request.diaryDate())).thenReturn(false);
        when(moodDiaryRepository.saveAndFlush(any(MoodDiary.class))).thenReturn(savedDiary);

        // when
        MoodDiaryResponse response = moodDiaryService.createMoodDiary(1L, request);

        // then
        assertThat(response.diaryType()).isEqualTo(DiaryType.FREE_FORM);
        assertThat(response.freeContent()).isEqualTo("평온한 하루");
    }

    @Test
    @DisplayName("하루 1회 제한 위반 시 예외 발생")
    void createMoodDiary_Duplicate_ThrowsException() {
        // given
        MoodDiaryCreateRequest request = new MoodDiaryCreateRequest(
                LocalDate.of(2026, 11, 29),
                MoodType.HAPPY,
                DiaryType.TEMPLATE,
                "A1", "A2", "A3", "A4",
                null
        );

        when(memberRepository.findById(1L)).thenReturn(Optional.of(member));
        when(moodDiaryRepository.existsByMemberAndDiaryDate(member, request.diaryDate())).thenReturn(true);

        // when & then
        assertThatThrownBy(() -> moodDiaryService.createMoodDiary(1L, request))
                .isInstanceOf(DiaryAlreadyExistsException.class);

        verify(moodDiaryRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("같은 날짜 동시 생성: 존재 확인을 통과했어도 유니크 위반이면 DIARY_ALREADY_EXISTS (일반 409 아님)")
    void createMoodDiary_ConcurrentDuplicate_DiaryAlreadyExists() {
        MoodDiaryCreateRequest request = new MoodDiaryCreateRequest(
                LocalDate.of(2025, 12, 5), MoodType.HAPPY, DiaryType.MOOD_ONLY, null, null, null, null, null);
        when(memberRepository.findById(1L)).thenReturn(Optional.of(member));
        when(moodDiaryRepository.existsByMemberAndDiaryDate(member, request.diaryDate())).thenReturn(false);
        when(moodDiaryRepository.saveAndFlush(any(MoodDiary.class))).thenThrow(
                new org.springframework.dao.DataIntegrityViolationException("duplicate",
                        new java.sql.SQLIntegrityConstraintViolationException("Duplicate entry", "23000", 1062)));

        assertThatThrownBy(() -> moodDiaryService.createMoodDiary(1L, request))
                .isInstanceOf(DiaryAlreadyExistsException.class);
        verify(missionRewardService, never()).rewardMoodRecorded(any(), any());
    }

    @Test
    @DisplayName("유니크 위반이 아닌 저장 오류(값이 김 등)는 DIARY_ALREADY_EXISTS 로 덮지 않는다")
    void createMoodDiary_OtherIntegrityError_Propagates() {
        MoodDiaryCreateRequest request = new MoodDiaryCreateRequest(
                LocalDate.of(2025, 12, 6), MoodType.HAPPY, DiaryType.MOOD_ONLY, null, null, null, null, null);
        when(memberRepository.findById(1L)).thenReturn(Optional.of(member));
        when(moodDiaryRepository.existsByMemberAndDiaryDate(member, request.diaryDate())).thenReturn(false);
        when(moodDiaryRepository.saveAndFlush(any(MoodDiary.class))).thenThrow(
                new org.springframework.dao.DataIntegrityViolationException("too long",
                        new java.sql.SQLException("Data too long", "22001", 1406)));

        assertThatThrownBy(() -> moodDiaryService.createMoodDiary(1L, request))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("유효하지 않은 템플릿 답변 시 예외 발생")
    void createMoodDiary_InvalidTemplate_ThrowsException() {
        // given
        MoodDiaryCreateRequest request = new MoodDiaryCreateRequest(
                LocalDate.of(2026, 11, 29),
                MoodType.HAPPY,
                DiaryType.TEMPLATE,
                "A1", null, null, null,
                null
        );

        when(memberRepository.findById(1L)).thenReturn(Optional.of(member));
        when(moodDiaryRepository.existsByMemberAndDiaryDate(eq(member), any())).thenReturn(false);

        // when & then
        assertThatThrownBy(() -> moodDiaryService.createMoodDiary(1L, request))
                .isInstanceOf(InvalidDiaryTypeException.class);
    }

    @Test
    @DisplayName("회원 정보를 찾지 못하면 예외 발생")
    void createMoodDiary_MemberNotFound() {
        // given
        MoodDiaryCreateRequest request = new MoodDiaryCreateRequest(
                LocalDate.of(2026, 11, 29),
                MoodType.HAPPY,
                DiaryType.FREE_FORM,
                null, null, null, null,
                "content"
        );

        when(memberRepository.findById(2L)).thenReturn(Optional.empty());

        // when & then
        assertThatThrownBy(() -> moodDiaryService.createMoodDiary(2L, request))
                .isInstanceOf(MemberNotFoundException.class);
    }

    @Test
    @DisplayName("마음 일기 단건 조회 성공")
    void getMoodDiary_Success() {
        // given
        MoodDiary diary = buildTemplateDiary(5L, LocalDate.of(2025, 12, 1));
        when(moodDiaryRepository.findByIdAndMemberId(5L, 1L)).thenReturn(Optional.of(diary));

        // when
        MoodDiaryResponse response = moodDiaryService.getMoodDiary(5L, 1L);

        // then
        assertThat(response.moodDiaryId()).isEqualTo(5L);
        assertThat(response.memberId()).isEqualTo(member.getMemberId());
    }

    @Test
    @DisplayName("마음 일기 단건 조회 실패")
    void getMoodDiary_NotFound() {
        // given
        when(moodDiaryRepository.findByIdAndMemberId(99L, 1L)).thenReturn(Optional.empty());

        // when & then
        assertThatThrownBy(() -> moodDiaryService.getMoodDiary(99L, 1L))
                .isInstanceOf(MoodDiaryNotFoundException.class);
    }

    @Test
    @DisplayName("마음 일기 목록 조회 시 페이지 크기 최대 100으로 제한")
    void getMoodDiariesByMember_SizeCapped() {
        // given
        LocalDate date = LocalDate.of(2025, 12, 1);
        MoodDiary diary = buildTemplateDiary(3L, date);
        Page<MoodDiary> page = new PageImpl<>(List.of(diary), PageRequest.of(0, 100), 1);

        when(memberRepository.findById(1L)).thenReturn(Optional.of(member));
        when(moodDiaryRepository.findByMemberOrderByDiaryDateDesc(eq(member), any(Pageable.class)))
                .thenReturn(page);

        // when
        MoodDiaryListResponse response = moodDiaryService.getMoodDiariesByMember(1L, 0, 200);

        // then
        assertThat(response.diaries()).hasSize(1);
        assertThat(response.pageSize()).isEqualTo(100);

        ArgumentCaptor<Pageable> captor = ArgumentCaptor.forClass(Pageable.class);
        verify(moodDiaryRepository).findByMemberOrderByDiaryDateDesc(eq(member), captor.capture());
        assertThat(captor.getValue().getPageSize()).isEqualTo(100);
    }

    @Test
    @DisplayName("특정 날짜 마음 일기 조회 성공")
    void getMoodDiaryByDate_Success() {
        // given
        LocalDate diaryDate = LocalDate.of(2025, 12, 3);
        MoodDiary diary = buildTemplateDiary(7L, diaryDate);

        when(memberRepository.findById(1L)).thenReturn(Optional.of(member));
        when(moodDiaryRepository.findByMemberAndDiaryDate(member, diaryDate)).thenReturn(Optional.of(diary));

        // when
        MoodDiaryResponse response = moodDiaryService.getMoodDiaryByDate(1L, diaryDate);

        // then
        assertThat(response.diaryDate()).isEqualTo(diaryDate);
    }

    @Test
    @DisplayName("특정 날짜 마음 일기 조회 실패")
    void getMoodDiaryByDate_NotFound() {
        // given
        LocalDate diaryDate = LocalDate.of(2025, 12, 3);
        when(memberRepository.findById(1L)).thenReturn(Optional.of(member));
        when(moodDiaryRepository.findByMemberAndDiaryDate(member, diaryDate)).thenReturn(Optional.empty());

        // when & then
        assertThatThrownBy(() -> moodDiaryService.getMoodDiaryByDate(1L, diaryDate))
                .isInstanceOf(MoodDiaryNotFoundException.class);
    }

    @Test
    @DisplayName("마음 일기 수정 성공 - 템플릿에서 자유 형식으로 변경")
    void updateMoodDiary_TemplateToFreeForm_Success() {
        // given
        MoodDiary diary = buildTemplateDiary(10L, LocalDate.of(2025, 12, 1));
        MoodDiaryUpdateRequest request = new MoodDiaryUpdateRequest(
                MoodType.SAD,
                DiaryType.FREE_FORM,
                null, null, null, null,
                "오늘은 슬픈 하루였습니다."
        );

        when(moodDiaryRepository.findByIdAndMemberId(10L, 1L)).thenReturn(Optional.of(diary));

        // when
        MoodDiaryResponse response = moodDiaryService.updateMoodDiary(10L, 1L, request);

        // then
        assertThat(response.moodType()).isEqualTo(MoodType.SAD);
        assertThat(response.diaryType()).isEqualTo(DiaryType.FREE_FORM);
        assertThat(response.freeContent()).isEqualTo("오늘은 슬픈 하루였습니다.");
        assertThat(response.templateAnswer1()).isNull();
    }

    @Test
    @DisplayName("마음 일기 수정 성공 - 자유 형식에서 템플릿으로 변경")
    void updateMoodDiary_FreeFormToTemplate_Success() {
        // given
        MoodDiary diary = buildFreeFormDiary(11L, LocalDate.of(2025, 12, 2), "기존 내용");
        MoodDiaryUpdateRequest request = new MoodDiaryUpdateRequest(
                MoodType.EXCITED,
                DiaryType.TEMPLATE,
                "새로운 A1", "새로운 A2", "새로운 A3", "새로운 A4",
                null
        );

        when(moodDiaryRepository.findByIdAndMemberId(11L, 1L)).thenReturn(Optional.of(diary));

        // when
        MoodDiaryResponse response = moodDiaryService.updateMoodDiary(11L, 1L, request);

        // then
        assertThat(response.moodType()).isEqualTo(MoodType.EXCITED);
        assertThat(response.diaryType()).isEqualTo(DiaryType.TEMPLATE);
        assertThat(response.templateAnswer1()).isEqualTo("새로운 A1");
        assertThat(response.freeContent()).isNull();
    }

    @Test
    @DisplayName("마음 일기 수정 실패 - 일기를 찾을 수 없음")
    void updateMoodDiary_NotFound() {
        // given
        MoodDiaryUpdateRequest request = new MoodDiaryUpdateRequest(
                MoodType.HAPPY,
                DiaryType.FREE_FORM,
                null, null, null, null,
                "내용"
        );

        when(moodDiaryRepository.findByIdAndMemberId(99L, 1L)).thenReturn(Optional.empty());

        // when & then
        assertThatThrownBy(() -> moodDiaryService.updateMoodDiary(99L, 1L, request))
                .isInstanceOf(MoodDiaryNotFoundException.class);
    }

    @Test
    @DisplayName("마음 일기 수정 실패 - 유효하지 않은 템플릿 답변")
    void updateMoodDiary_InvalidTemplate() {
        // given
        MoodDiary diary = buildTemplateDiary(12L, LocalDate.of(2025, 12, 3));
        MoodDiaryUpdateRequest request = new MoodDiaryUpdateRequest(
                MoodType.HAPPY,
                DiaryType.TEMPLATE,
                "A1만 있음", null, null, null,
                null
        );

        when(moodDiaryRepository.findByIdAndMemberId(12L, 1L)).thenReturn(Optional.of(diary));

        // when & then
        assertThatThrownBy(() -> moodDiaryService.updateMoodDiary(12L, 1L, request))
                .isInstanceOf(InvalidDiaryTypeException.class);
    }

    @Test
    @DisplayName("마음 일기 수정 실패 - 자유 형식인데 내용 없음")
    void updateMoodDiary_InvalidFreeForm() {
        // given
        MoodDiary diary = buildFreeFormDiary(13L, LocalDate.of(2025, 12, 4), "기존 내용");
        MoodDiaryUpdateRequest request = new MoodDiaryUpdateRequest(
                MoodType.HAPPY,
                DiaryType.FREE_FORM,
                null, null, null, null,
                "   "  // 공백만 있는 경우
        );

        when(moodDiaryRepository.findByIdAndMemberId(13L, 1L)).thenReturn(Optional.of(diary));

        // when & then
        assertThatThrownBy(() -> moodDiaryService.updateMoodDiary(13L, 1L, request))
                .isInstanceOf(InvalidDiaryTypeException.class);
    }

    @Test
    @DisplayName("마음 일기 삭제 성공")
    void deleteMoodDiary_Success() {
        // given
        MoodDiary diary = buildTemplateDiary(9L, LocalDate.of(2026, 11, 29));
        when(moodDiaryRepository.findByIdAndMemberId(9L, 1L)).thenReturn(Optional.of(diary));

        // when
        moodDiaryService.deleteMoodDiary(9L, 1L);

        // then
        verify(moodDiaryRepository).delete(diary);
    }

    @Test
    @DisplayName("마음 일기 삭제 실패")
    void deleteMoodDiary_NotFound() {
        // given
        when(moodDiaryRepository.findByIdAndMemberId(9L, 1L)).thenReturn(Optional.empty());

        // when & then
        assertThatThrownBy(() -> moodDiaryService.deleteMoodDiary(9L, 1L))
                .isInstanceOf(MoodDiaryNotFoundException.class);
    }

    // 소유권: 조회·수정·삭제 모두 findByIdAndMemberId 회원 범위 조회 (다른 회원의 일기 = 없는 일기, CrossMemberAccessE2ETest)

    private MoodDiary buildTemplateDiary(Long id, LocalDate diaryDate) {
        return MoodDiary.builder()
                .moodDiaryId(id)
                .member(member)
                .diaryDate(diaryDate)
                .moodType(MoodType.HAPPY)
                .diaryType(DiaryType.TEMPLATE)
                .templateAnswer1("A1")
                .templateAnswer2("A2")
                .templateAnswer3("A3")
                .templateAnswer4("A4")
                .createdAt(LocalDateTime.of(2025, 12, 1, 10, 0))
                .build();
    }

    private MoodDiary buildFreeFormDiary(Long id, LocalDate diaryDate, String content) {
        return MoodDiary.builder()
                .moodDiaryId(id)
                .member(member)
                .diaryDate(diaryDate)
                .moodType(MoodType.PEACEFUL)
                .diaryType(DiaryType.FREE_FORM)
                .freeContent(content)
                .createdAt(LocalDateTime.of(2025, 12, 2, 10, 0))
                .build();
    }

    @org.junit.jupiter.api.Test
    @org.junit.jupiter.api.DisplayName("미래 날짜(04:00 기준 오늘 뒤) 일기는 400 INVALID_INPUT + violations.diaryDate, 저장하지 않는다")
    void createMoodDiary_FutureDateRejected() {
        MoodDiaryCreateRequest request = new MoodDiaryCreateRequest(
                LocalDate.of(2026, 11, 30), MoodType.HAPPY, DiaryType.MOOD_ONLY, null, null, null, null, null);

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> moodDiaryService.createMoodDiary(1L, request))
                .isInstanceOfSatisfying(com.Hamalog.exception.validation.InvalidInputException.class, e ->
                        org.assertj.core.api.Assertions.assertThat(e.getViolations()).containsOnlyKeys("diaryDate"));
        org.mockito.Mockito.verify(moodDiaryRepository, org.mockito.Mockito.never()).save(org.mockito.ArgumentMatchers.any());
    }
}

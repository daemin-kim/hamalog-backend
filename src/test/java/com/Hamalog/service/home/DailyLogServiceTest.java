package com.Hamalog.service.home;

import static com.Hamalog.support.RecordTestFixtures.clockAt;
import static com.Hamalog.support.RecordTestFixtures.custom;
import static com.Hamalog.support.RecordTestFixtures.freeFormDiary;
import static com.Hamalog.support.RecordTestFixtures.member;
import static com.Hamalog.support.RecordTestFixtures.moodOnlyDiary;
import static com.Hamalog.support.RecordTestFixtures.sleep;
import static com.Hamalog.support.RecordTestFixtures.symptomItem;
import static com.Hamalog.support.RecordTestFixtures.symptomRecord;
import static com.Hamalog.support.RecordTestFixtures.system;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.Hamalog.domain.diary.DiaryType;
import com.Hamalog.domain.diary.MoodType;
import com.Hamalog.domain.member.Member;
import com.Hamalog.domain.sideEffect.SideEffect;
import com.Hamalog.domain.sideEffect.SideEffectRecord;
import com.Hamalog.domain.sideEffect.SideEffectSideEffectRecord;
import com.Hamalog.domain.sideEffect.SystemSideEffect;
import com.Hamalog.domain.sleep.SleepEvaluation;
import com.Hamalog.dto.home.response.DailyLogResponse;
import com.Hamalog.dto.home.response.DailyLogResponse.SymptomLog;
import com.Hamalog.dto.sideEffect.response.SideEffectRecordResponse.SideEffectDetailResponse;
import com.Hamalog.repository.diary.MoodDiaryRepository;
import com.Hamalog.repository.sideEffect.SideEffectSideEffectRecordRepository;
import com.Hamalog.repository.sleep.SleepRecordRepository;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("하루 로그 서비스 테스트")
class DailyLogServiceTest {

    private static final Long MEMBER_ID = 1L;
    private static final LocalDate DAY = LocalDate.of(2026, 11, 29);

    @Mock
    private SideEffectSideEffectRecordRepository sideEffectSideEffectRecordRepository;

    @Mock
    private SleepRecordRepository sleepRecordRepository;

    @Mock
    private MoodDiaryRepository moodDiaryRepository;

    private Member member;
    private SideEffect headache;
    private SideEffect dizziness;
    private SideEffect custom;

    @BeforeEach
    void setUp() {
        member = member(MEMBER_ID);
        headache = system(SystemSideEffect.HEADACHE, 9L);
        dizziness = system(SystemSideEffect.DIZZINESS, 10L);
        custom = custom(member, "눈 떨림", 30L);
    }

    private DailyLogService serviceAt(LocalDateTime now) {
        return new DailyLogService(sideEffectSideEffectRecordRepository, sleepRecordRepository, moodDiaryRepository,
                clockAt(now));
    }

    private void givenSymptoms(LocalDate date, List<SideEffectSideEffectRecord> items) {
        when(sideEffectSideEffectRecordRepository.findWithRecordByMemberIdAndCreatedAtRange(
                MEMBER_ID, date.atTime(4, 0), date.plusDays(1).atTime(4, 0))).thenReturn(items);
    }

    @Test
    @DisplayName("성공: 증상은 기록별로 묶어 기록 시각순, 항목은 심각도 높은 순. 수면·일기 요약을 함께 돌려준다")
    void success_allRecords() {
        // given: 새벽 01:00(다음 날짜지만 같은 하루) 기록과 09:00 기록
        SideEffectRecord lateNight = symptomRecord(32L, member, DAY.plusDays(1).atTime(1, 0));
        SideEffectRecord morning = symptomRecord(31L, member, DAY.atTime(9, 0));
        givenSymptoms(DAY, List.of(
                symptomItem(lateNight, custom, 1),
                symptomItem(morning, dizziness, 2),
                symptomItem(morning, headache, 3)));
        when(sleepRecordRepository.findByMember_MemberIdAndRecordDate(MEMBER_ID, DAY))
                .thenReturn(Optional.of(sleep(5L, member, DAY.minusDays(1).atTime(23, 40), DAY.atTime(7, 30))));
        when(moodDiaryRepository.findByMember_MemberIdAndDiaryDate(MEMBER_ID, DAY))
                .thenReturn(Optional.of(freeFormDiary(7L, member, DAY, MoodType.PEACEFUL, "산책하고 왔다\n좋았다")));

        // when
        DailyLogResponse response = serviceAt(DAY.atTime(12, 0)).getDailyLog(MEMBER_ID, DAY);

        // then
        assertThat(response.date()).isEqualTo(DAY);
        assertThat(response.symptoms()).extracting(SymptomLog::recordId).containsExactly(31L, 32L);
        SymptomLog first = response.symptoms().get(0);
        assertThat(first.createdAt()).isEqualTo(DAY.atTime(9, 0));
        assertThat(first.items()).extracting(SideEffectDetailResponse::code).containsExactly("HEADACHE", "DIZZINESS");
        assertThat(first.items()).extracting(SideEffectDetailResponse::degree).containsExactly(3, 2);
        assertThat(response.symptoms().get(1).items()).singleElement()
                .satisfies(item -> {
                    assertThat(item.name()).isEqualTo("눈 떨림");
                    assertThat(item.isCustom()).isTrue();
                    assertThat(item.code()).isNull();
                });

        assertThat(response.sleep().durationMinutes()).isEqualTo(470);
        assertThat(response.sleep().evaluation()).isEqualTo(SleepEvaluation.GOOD);
        assertThat(response.diary().moodDiaryId()).isEqualTo(7L);
        assertThat(response.diary().diaryType()).isEqualTo(DiaryType.FREE_FORM);
        assertThat(response.diary().preview()).isEqualTo("산책하고 왔다");
    }

    @Test
    @DisplayName("성공: 기록이 없으면 빈 배열과 null, 기분만 기록한 일기는 preview null")
    void success_empty() {
        givenSymptoms(DAY, List.of());
        when(sleepRecordRepository.findByMember_MemberIdAndRecordDate(MEMBER_ID, DAY)).thenReturn(Optional.empty());
        when(moodDiaryRepository.findByMember_MemberIdAndDiaryDate(MEMBER_ID, DAY))
                .thenReturn(Optional.of(moodOnlyDiary(8L, member, DAY, MoodType.LETHARGIC)));

        DailyLogResponse response = serviceAt(DAY.atTime(12, 0)).getDailyLog(MEMBER_ID, DAY);

        assertThat(response.symptoms()).isEmpty();
        assertThat(response.sleep()).isNull();
        assertThat(response.diary().diaryType()).isEqualTo(DiaryType.MOOD_ONLY);
        assertThat(response.diary().preview()).isNull();
    }

    @Test
    @DisplayName("성공: date 생략 시 새벽 03:59 에는 전날, 04:00 부터는 그날")
    void success_defaultDateBoundary() {
        when(sleepRecordRepository.findByMember_MemberIdAndRecordDate(MEMBER_ID, DAY.minusDays(1)))
                .thenReturn(Optional.empty());
        when(sleepRecordRepository.findByMember_MemberIdAndRecordDate(MEMBER_ID, DAY)).thenReturn(Optional.empty());

        assertThat(serviceAt(DAY.atTime(3, 59)).getDailyLog(MEMBER_ID, null).date()).isEqualTo(DAY.minusDays(1));
        assertThat(serviceAt(DAY.atTime(4, 0)).getDailyLog(MEMBER_ID, null).date()).isEqualTo(DAY);

        verify(sideEffectSideEffectRecordRepository).findWithRecordByMemberIdAndCreatedAtRange(
                MEMBER_ID, DAY.minusDays(1).atTime(4, 0), DAY.atTime(4, 0));
        verify(sideEffectSideEffectRecordRepository).findWithRecordByMemberIdAndCreatedAtRange(
                MEMBER_ID, DAY.atTime(4, 0), DAY.plusDays(1).atTime(4, 0));
    }
}

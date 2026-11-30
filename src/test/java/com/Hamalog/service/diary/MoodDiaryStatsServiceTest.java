package com.Hamalog.service.diary;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import com.Hamalog.domain.diary.MoodDiary;
import com.Hamalog.domain.diary.MoodType;
import com.Hamalog.domain.member.Member;
import com.Hamalog.dto.diary.response.MoodDiaryStatsResponse;
import com.Hamalog.repository.diary.MoodDiaryRepository;
import com.Hamalog.repository.member.MemberRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * 마음 일기 통계의 연속 작성일 - 홈 연속 기록일과 같은 규칙 (오늘부터, 오늘 아직 안 썼으면 어제부터)
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("마음 일기 통계 서비스 - 연속 작성일")
class MoodDiaryStatsServiceTest {

    private static final ZoneId ZONE = ZoneId.of("Asia/Seoul");
    private static final LocalDate TODAY = LocalDate.of(2026, 11, 29);
    private static final long MEMBER_ID = 1L;

    @Mock
    private MoodDiaryRepository moodDiaryRepository;

    @Mock
    private MemberRepository memberRepository;

    private MoodDiaryStatsService service;
    private Member member;

    @BeforeEach
    void setUp() {
        // 오늘 12:00 (논리적 날짜 TODAY)
        Clock clock = Clock.fixed(TODAY.atTime(12, 0).atZone(ZONE).toInstant(), ZONE);
        service = new MoodDiaryStatsService(moodDiaryRepository, memberRepository, clock);
        member = org.mockito.Mockito.mock(Member.class);
        when(memberRepository.existsById(MEMBER_ID)).thenReturn(true);
    }

    private MoodDiary diary(LocalDate date) {
        return MoodDiary.createMoodOnlyType(member, date, MoodType.PEACEFUL);
    }

    private void diaries(LocalDate from, LocalDate to, LocalDate... dates) {
        when(moodDiaryRepository.findByMemberIdAndDateRange(MEMBER_ID, from, to))
                .thenReturn(java.util.Arrays.stream(dates).map(this::diary).toList());
    }

    @Test
    @DisplayName("이번 달(미래 날짜 포함) 기간이어도 오늘부터 센다 - 오늘 아직 안 썼으면 어제부터 (예전엔 끝 날부터라 0)")
    void countsFromTodayOrYesterday() {
        LocalDate monthStart = TODAY.withDayOfMonth(1);
        LocalDate monthEnd = TODAY.withDayOfMonth(30);
        diaries(monthStart, monthEnd, TODAY.minusDays(1), TODAY.minusDays(2), TODAY.minusDays(4));

        MoodDiaryStatsResponse stats = service.getStats(MEMBER_ID, monthStart, monthEnd);

        assertThat(stats.consecutiveDays()).isEqualTo(2);
    }

    @Test
    @DisplayName("오늘 썼으면 오늘부터, 연속이 조회 기간 앞으로 이어지면 그 앞 일기도 읽어 센다")
    void extendsBeforeRange() {
        LocalDate from = TODAY.minusDays(2);
        diaries(from, TODAY, TODAY, TODAY.minusDays(1), TODAY.minusDays(2));
        when(moodDiaryRepository.findDiaryDatesByMemberId(eq(MEMBER_ID), any(), eq(from.minusDays(1))))
                .thenReturn(List.of(from.minusDays(1), from.minusDays(2)));

        assertThat(service.getStats(MEMBER_ID, from, TODAY).consecutiveDays()).isEqualTo(5);
    }

    @Test
    @DisplayName("오늘·어제 모두 안 썼으면 0")
    void zeroWhenBroken() {
        LocalDate from = TODAY.minusDays(6);
        diaries(from, TODAY, TODAY.minusDays(2), TODAY.minusDays(3));

        assertThat(service.getStats(MEMBER_ID, from, TODAY).consecutiveDays()).isZero();
    }

    @Test
    @DisplayName("지난 기간은 그 끝 날을 기준일로 (끝 날에 안 썼으면 그 전날부터)")
    void pastRangeAnchorsAtEndDate() {
        LocalDate from = TODAY.minusDays(20);
        LocalDate to = TODAY.minusDays(10);
        diaries(from, to, to.minusDays(1), to.minusDays(2), to.minusDays(3));

        assertThat(service.getStats(MEMBER_ID, from, to).consecutiveDays()).isEqualTo(3);
    }

    @Test
    @DisplayName("조회 기간이 오늘보다 뒤여도 오늘 쓴 일기부터 센다 (리뷰: 미래 기간이면 오늘이 빠져 1 이었다)")
    void futureRangeStillCountsToday() {
        LocalDate from = TODAY.plusDays(2);
        LocalDate to = TODAY.plusDays(20);
        diaries(from, to);
        when(moodDiaryRepository.findDiaryDatesByMemberId(MEMBER_ID, TODAY, TODAY)).thenReturn(List.of(TODAY));
        when(moodDiaryRepository.findDiaryDatesByMemberId(eq(MEMBER_ID), any(), eq(TODAY.minusDays(1))))
                .thenReturn(List.of(TODAY.minusDays(1)));

        assertThat(service.getStats(MEMBER_ID, from, to).consecutiveDays()).isEqualTo(2);
    }

    @Test
    @DisplayName("04:00 전이면 어제가 오늘 (논리적 날짜)")
    void logicalDayBoundary() {
        Clock earlyMorning = Clock.fixed(LocalDateTime.of(2026, 11, 30, 3, 0).atZone(ZONE).toInstant(), ZONE);
        service = new MoodDiaryStatsService(moodDiaryRepository, memberRepository, earlyMorning);
        LocalDate from = TODAY.minusDays(6);
        LocalDate to = TODAY.plusDays(1);
        diaries(from, to, TODAY, TODAY.minusDays(1));

        assertThat(service.getStats(MEMBER_ID, from, to).consecutiveDays()).isEqualTo(2);
    }
}

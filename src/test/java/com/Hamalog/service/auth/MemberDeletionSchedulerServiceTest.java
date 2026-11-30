package com.Hamalog.service.auth;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.Hamalog.domain.member.Member;
import com.Hamalog.repository.member.MemberRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("회원 탈퇴 스케줄러 서비스 테스트")
class MemberDeletionSchedulerServiceTest {

    @Mock
    private MemberRepository memberRepository;

    @Mock
    private MemberDataPurgeService memberDataPurgeService;

    /** 업무 시각은 주입받은 Clock 으로 읽는다 */
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 29, 12, 0);

    @Spy
    private Clock clock = Clock.fixed(NOW.atZone(ZoneId.of("Asia/Seoul")).toInstant(), ZoneId.of("Asia/Seoul"));

    @InjectMocks
    private MemberDeletionSchedulerService scheduler;

    private static Member dueMember(long id) {
        return Member.builder()
                .memberId(id)
                .loginId("user" + id + "@example.com")
                .deletionScheduled(true)
                .deletionDueAt(NOW.minusDays(1))
                .build();
    }

    @Test
    @DisplayName("만기 대상이 없으면 아무 것도 지우지 않는다")
    void noTargets() {
        when(memberRepository.findAllByDeletionScheduledTrueAndDeletionDueAtBefore(any())).thenReturn(List.of());

        scheduler.purgeScheduledMembers();

        verify(memberDataPurgeService, never()).purgeIfStillDue(any(), any());
    }

    @Test
    @DisplayName("만기 회원마다 따로 지우고, 한 명이 실패해도 다음 회원을 계속 지운다")
    void continuesAfterFailure() {
        when(memberRepository.findAllByDeletionScheduledTrueAndDeletionDueAtBefore(any()))
                .thenReturn(List.of(dueMember(1L), dueMember(2L)));
        when(memberDataPurgeService.purgeIfStillDue(eq(1L), any())).thenThrow(new IllegalStateException("FK 오류"));
        when(memberDataPurgeService.purgeIfStillDue(eq(2L), any())).thenReturn(true);

        scheduler.purgeScheduledMembers();

        // 목록을 뽑은 뒤 탈퇴를 취소했을 수 있으므로 회원마다 잠그고 다시 확인하는 메서드로 지운다
        verify(memberDataPurgeService).purgeIfStillDue(eq(1L), any());
        verify(memberDataPurgeService).purgeIfStillDue(eq(2L), any());
        verify(memberDataPurgeService, never()).purge(any());
    }
}

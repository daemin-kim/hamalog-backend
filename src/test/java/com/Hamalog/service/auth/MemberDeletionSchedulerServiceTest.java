package com.Hamalog.service.auth;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.Hamalog.domain.member.Member;
import com.Hamalog.repository.member.MemberRepository;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("회원 탈퇴 스케줄러 서비스 테스트")
class MemberDeletionSchedulerServiceTest {

    @Mock
    private MemberRepository memberRepository;

    @Mock
    private MemberDataPurgeService memberDataPurgeService;

    @InjectMocks
    private MemberDeletionSchedulerService scheduler;

    private static Member dueMember(long id) {
        return Member.builder()
                .memberId(id)
                .loginId("user" + id + "@example.com")
                .deletionScheduled(true)
                .deletionDueAt(LocalDateTime.now().minusDays(1))
                .build();
    }

    @Test
    @DisplayName("만기 대상이 없으면 아무 것도 지우지 않는다")
    void noTargets() {
        when(memberRepository.findAllByDeletionScheduledTrueAndDeletionDueAtBefore(any())).thenReturn(List.of());

        scheduler.purgeScheduledMembers();

        verify(memberDataPurgeService, never()).purge(any());
    }

    @Test
    @DisplayName("만기 회원마다 따로 지우고, 한 명이 실패해도 다음 회원을 계속 지운다")
    void continuesAfterFailure() {
        when(memberRepository.findAllByDeletionScheduledTrueAndDeletionDueAtBefore(any()))
                .thenReturn(List.of(dueMember(1L), dueMember(2L)));
        when(memberDataPurgeService.purge(1L)).thenThrow(new IllegalStateException("FK 오류"));
        when(memberDataPurgeService.purge(2L)).thenReturn(true);

        scheduler.purgeScheduledMembers();

        verify(memberDataPurgeService).purge(1L);
        verify(memberDataPurgeService).purge(2L);
    }
}

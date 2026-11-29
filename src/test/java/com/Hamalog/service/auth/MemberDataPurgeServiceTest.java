package com.Hamalog.service.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.Hamalog.domain.member.Member;
import com.Hamalog.repository.diary.MoodDiaryRepository;
import com.Hamalog.repository.medication.MedicationRecordRepository;
import com.Hamalog.repository.medication.MedicationScheduleGroupRepository;
import com.Hamalog.repository.medication.MedicationScheduleMedicationScheduleGroupRepository;
import com.Hamalog.repository.medication.MedicationScheduleRepository;
import com.Hamalog.repository.medication.MedicationTimeRepository;
import com.Hamalog.repository.member.MemberConsentRepository;
import com.Hamalog.repository.member.MemberRepository;
import com.Hamalog.repository.notification.NotificationSettingsRepository;
import com.Hamalog.repository.security.LoginHistoryRepository;
import com.Hamalog.repository.security.RefreshTokenRepository;
import com.Hamalog.repository.sideEffect.SideEffectRecentHideRepository;
import com.Hamalog.repository.sideEffect.SideEffectRecordRepository;
import com.Hamalog.repository.sideEffect.SideEffectRepository;
import com.Hamalog.repository.sideEffect.SideEffectSideEffectRecordRepository;
import com.Hamalog.repository.sleep.SleepRecordRepository;
import com.Hamalog.service.hama.HamaMemberDataService;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("회원 데이터 최종 삭제 (FK 순서)")
class MemberDataPurgeServiceTest {

    @Mock private MemberRepository memberRepository;
    @Mock private RefreshTokenRepository refreshTokenRepository;
    @Mock private LoginHistoryRepository loginHistoryRepository;
    @Mock private NotificationSettingsRepository notificationSettingsRepository;
    @Mock private MemberConsentRepository memberConsentRepository;
    @Mock private HamaMemberDataService hamaMemberDataService;
    @Mock private SideEffectSideEffectRecordRepository sideEffectSideEffectRecordRepository;
    @Mock private SideEffectRecordRepository sideEffectRecordRepository;
    @Mock private SideEffectRecentHideRepository sideEffectRecentHideRepository;
    @Mock private SideEffectRepository sideEffectRepository;
    @Mock private SleepRecordRepository sleepRecordRepository;
    @Mock private MoodDiaryRepository moodDiaryRepository;
    @Mock private MedicationScheduleMedicationScheduleGroupRepository scheduleGroupLinkRepository;
    @Mock private MedicationScheduleGroupRepository medicationScheduleGroupRepository;
    @Mock private MedicationRecordRepository medicationRecordRepository;
    @Mock private MedicationTimeRepository medicationTimeRepository;
    @Mock private MedicationScheduleRepository medicationScheduleRepository;
    @Mock private com.Hamalog.service.medication.FileStorageService fileStorageService;

    @InjectMocks
    private MemberDataPurgeService service;

    @Test
    @DisplayName("로그인 세션·약관·알림부터 지우고, 복약은 그룹 연결 → 그룹 → 기록 → 시각 → 스케줄, 마지막에 회원")
    void purgeInForeignKeyOrder() {
        Member member = Member.builder().memberId(1L).loginId("user@example.com").build();
        when(memberRepository.findById(1L)).thenReturn(Optional.of(member));
        when(medicationScheduleRepository.findIdsByMemberId(1L)).thenReturn(List.of(10L));

        assertThat(service.purge(1L)).isTrue();

        InOrder order = inOrder(refreshTokenRepository, loginHistoryRepository, memberConsentRepository,
                sideEffectSideEffectRecordRepository, sideEffectRecordRepository, sideEffectRecentHideRepository,
                sideEffectRepository, scheduleGroupLinkRepository, medicationScheduleGroupRepository,
                medicationRecordRepository, medicationTimeRepository, medicationScheduleRepository, memberRepository);
        order.verify(refreshTokenRepository).deleteByMemberId(1L);
        order.verify(loginHistoryRepository).deleteByMemberId(1L);
        order.verify(memberConsentRepository).deleteByMemberId(1L);
        order.verify(sideEffectSideEffectRecordRepository).deleteByMemberId(1L);
        order.verify(sideEffectRecordRepository).deleteByMemberId(1L);
        order.verify(sideEffectRecentHideRepository).deleteByMemberId(1L);
        order.verify(sideEffectRepository).deleteByMemberId(1L);
        order.verify(scheduleGroupLinkRepository).deleteByMemberId(1L);
        order.verify(medicationScheduleGroupRepository).deleteByMemberId(1L);
        order.verify(medicationRecordRepository).deleteByScheduleIds(List.of(10L));
        order.verify(medicationTimeRepository).deleteByScheduleIds(List.of(10L));
        order.verify(medicationScheduleRepository).deleteByMemberId(1L);
        order.verify(memberRepository).delete(member);

        verify(notificationSettingsRepository).deleteByMember_MemberId(1L);
        verify(hamaMemberDataService).deleteAllByMemberId(1L);
        verify(sleepRecordRepository).deleteByMemberId(1L);
        verify(moodDiaryRepository).deleteByMember_MemberId(1L);
    }

    @Test
    @DisplayName("약 사진 파일은 스케줄을 지우기 전에 경로를 모아 두고, 스케줄을 지운 뒤 커밋 후 삭제로 등록한다")
    void purgeDeletesImageFilesAfterCommit() {
        Member member = Member.builder().memberId(4L).loginId("photo@example.com").build();
        when(memberRepository.findById(4L)).thenReturn(Optional.of(member));
        when(medicationScheduleRepository.findIdsByMemberId(4L)).thenReturn(List.of(40L, 41L));
        when(medicationScheduleRepository.findImagePathsByMemberId(4L)).thenReturn(List.of("a.png", "b.jpg"));

        service.purge(4L);

        InOrder order = inOrder(medicationScheduleRepository, fileStorageService);
        order.verify(medicationScheduleRepository).findImagePathsByMemberId(4L);
        order.verify(medicationScheduleRepository).deleteByMemberId(4L);
        order.verify(fileStorageService).deleteAfterCommit("a.png");
        order.verify(fileStorageService).deleteAfterCommit("b.jpg");
        verify(fileStorageService, never()).delete(any());
    }

    @Test
    @DisplayName("스케줄이 없으면 기록·시각 삭제를 건너뛴다")
    void noSchedules() {
        Member member = Member.builder().memberId(2L).loginId("user2@example.com").build();
        when(memberRepository.findById(2L)).thenReturn(Optional.of(member));
        when(medicationScheduleRepository.findIdsByMemberId(2L)).thenReturn(List.of());

        service.purge(2L);

        verify(medicationRecordRepository, never()).deleteByScheduleIds(any());
        verify(medicationTimeRepository, never()).deleteByScheduleIds(any());
        verify(memberRepository).delete(member);
    }

    @Test
    @DisplayName("스케줄러용: 회원 행을 잠그고 다시 봤을 때 탈퇴가 취소됐거나 예정 시각 전이면 지우지 않는다")
    void purgeIfStillDue_SkipsRestoredOrNotYetDue() {
        java.time.LocalDateTime now = java.time.LocalDateTime.of(2026, 12, 30, 3, 0);
        Member restored = Member.builder().memberId(4L).loginId("back@example.com").build();
        Member notYet = Member.builder().memberId(5L).loginId("soon@example.com").build();
        notYet.scheduleDeletion(now.minusDays(29), 30);
        when(memberRepository.findByIdForUpdate(4L)).thenReturn(Optional.of(restored));
        when(memberRepository.findByIdForUpdate(5L)).thenReturn(Optional.of(notYet));
        when(memberRepository.findByIdForUpdate(6L)).thenReturn(Optional.empty());

        assertThat(service.purgeIfStillDue(4L, now)).isFalse();
        assertThat(service.purgeIfStillDue(5L, now)).isFalse();
        assertThat(service.purgeIfStillDue(6L, now)).isFalse();
        verify(refreshTokenRepository, never()).deleteByMemberId(any());
        verify(memberRepository, never()).delete(any());
    }

    @Test
    @DisplayName("스케줄러용: 아직 탈퇴 예약 중이고 예정 시각이 지났으면 지운다")
    void purgeIfStillDue_PurgesDueMember() {
        java.time.LocalDateTime now = java.time.LocalDateTime.of(2026, 12, 30, 3, 0);
        Member due = Member.builder().memberId(7L).loginId("bye@example.com").build();
        due.scheduleDeletion(now.minusDays(31), 30);
        when(memberRepository.findByIdForUpdate(7L)).thenReturn(Optional.of(due));
        when(memberRepository.findById(7L)).thenReturn(Optional.of(due));
        when(medicationScheduleRepository.findIdsByMemberId(7L)).thenReturn(List.of());

        assertThat(service.purgeIfStillDue(7L, now)).isTrue();
        verify(memberRepository).delete(due);
    }

    @Test
    @DisplayName("이미 없는 회원이면 false")
    void alreadyDeleted() {
        when(memberRepository.findById(3L)).thenReturn(Optional.empty());

        assertThat(service.purge(3L)).isFalse();
        verify(refreshTokenRepository, never()).deleteByMemberId(any());
    }
}

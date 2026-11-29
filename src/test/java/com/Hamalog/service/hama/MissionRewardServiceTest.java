package com.Hamalog.service.hama;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.Hamalog.domain.hama.CoinLedger;
import com.Hamalog.domain.hama.MemberWallet;
import com.Hamalog.domain.hama.MissionCode;
import com.Hamalog.domain.hama.MissionCompletion;
import com.Hamalog.domain.hama.MissionDefinition;
import com.Hamalog.domain.medication.DoseSlot;
import com.Hamalog.domain.medication.DoseStatus;
import com.Hamalog.domain.medication.MedicationDose;
import com.Hamalog.domain.medication.MedicationRecord;
import com.Hamalog.domain.medication.MedicationSchedule;
import com.Hamalog.domain.medication.MedicationTime;
import com.Hamalog.dto.hama.response.AttendanceResponse;
import com.Hamalog.dto.hama.response.MissionRewardResponse;
import com.Hamalog.repository.hama.MissionCompletionRepository;
import com.Hamalog.repository.hama.MissionDefinitionRepository;
import com.Hamalog.service.medication.MedicationDoseReader;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
@DisplayName("미션 보상 지급 서비스 테스트")
class MissionRewardServiceTest {

    private static final Long MEMBER_ID = 1L;
    private static final ZoneId ZONE = ZoneId.of("Asia/Seoul");
    private static final LocalDate TODAY = LocalDate.of(2026, 11, 29);
    private static final LocalDateTime NOW = TODAY.atTime(12, 0);
    private static final String PERIOD = "2026-11-29";

    @Mock
    private MissionDefinitionRepository missionDefinitionRepository;

    @Mock
    private MissionCompletionRepository missionCompletionRepository;

    @Mock
    private HamaWalletService hamaWalletService;

    @Mock
    private MedicationDoseReader medicationDoseReader;

    private MissionRewardService service;
    private MemberWallet wallet;
    private final List<MissionCompletion> completions = new ArrayList<>();

    @BeforeEach
    void setUp() {
        service = newService(NOW);
        wallet = new MemberWallet(MEMBER_ID, NOW);

        for (MissionCode code : MissionCode.values()) {
            lenient().when(missionDefinitionRepository.findById(code.name()))
                    .thenReturn(Optional.of(MissionDefinition.defaultOf(code)));
        }
        lenient().when(hamaWalletService.lockWallet(MEMBER_ID)).thenReturn(wallet);
        lenient().when(missionCompletionRepository.findByMemberIdAndPeriodKey(eq(MEMBER_ID), anyString()))
                .thenReturn(completions);
        lenient().when(missionCompletionRepository.save(any(MissionCompletion.class))).thenAnswer(invocation -> {
            MissionCompletion completion = invocation.getArgument(0);
            ReflectionTestUtils.setField(completion, "missionCompletionId", 100L);
            return completion;
        });
        lenient().when(hamaWalletService.creditMission(any(), anyInt(), anyString(), anyLong(), anyString(), any()))
                .thenAnswer(invocation -> {
                    int coins = invocation.getArgument(1);
                    int balanceAfter = wallet.credit(coins, NOW);
                    CoinLedger ledger = CoinLedger.mission(MEMBER_ID, coins, invocation.getArgument(2),
                            invocation.getArgument(3), invocation.getArgument(4), balanceAfter, NOW);
                    ReflectionTestUtils.setField(ledger, "coinLedgerId", 500L);
                    return ledger;
                });
        lenient().when(hamaWalletService.getBalance(MEMBER_ID)).thenAnswer(invocation -> wallet.getBalance());
    }

    private MissionRewardService newService(LocalDateTime now) {
        return new MissionRewardService(missionDefinitionRepository, missionCompletionRepository,
                hamaWalletService, medicationDoseReader, Clock.fixed(now.atZone(ZONE).toInstant(), ZONE));
    }

    private MissionCompletion completed(MissionCode code, int coins) {
        return new MissionCompletion(MEMBER_ID, code, PERIOD, coins, NOW);
    }

    private MedicationDose dose(MedicationRecord record, DoseStatus status) {
        return new MedicationDose(mock(MedicationSchedule.class), mock(MedicationTime.class), TODAY,
                TODAY.atTime(9, 0), DoseSlot.MORNING, record, status);
    }

    @Nested
    @DisplayName("출석")
    class Attendance {

        @Test
        @DisplayName("성공: 오늘 첫 출석이면 5코인 지급, 내역 멱등 키는 MISSION:ATTENDANCE:{기간}")
        void success_firstAttendance() {
            // when
            AttendanceResponse response = service.attend(MEMBER_ID);

            // then
            assertThat(response.awarded()).isTrue();
            assertThat(response.reward()).isEqualTo(5);
            assertThat(response.balance()).isEqualTo(5);
            assertThat(response.rewards()).containsExactly(
                    new MissionRewardResponse(MissionCode.ATTENDANCE, "출석", 5, 5));
            verify(hamaWalletService).creditMission(eq(wallet), eq(5), eq("출석"), eq(100L),
                    eq("MISSION:ATTENDANCE:" + PERIOD), eq(NOW));
        }

        @Test
        @DisplayName("멱등: 오늘 이미 출석했으면 지급 없이 awarded=false")
        void alreadyAttended() {
            completions.add(completed(MissionCode.ATTENDANCE, 5));
            wallet.credit(5, NOW);

            AttendanceResponse response = service.attend(MEMBER_ID);

            assertThat(response.awarded()).isFalse();
            assertThat(response.reward()).isZero();
            assertThat(response.balance()).isEqualTo(5);
            assertThat(response.rewards()).isEmpty();
            verify(missionCompletionRepository, never()).save(any());
        }

        @Test
        @DisplayName("새벽 04:00 전에는 전날 기간으로 지급한다")
        void beforeDayStartUsesPreviousPeriod() {
            ArgumentCaptor<String> period = ArgumentCaptor.forClass(String.class);

            newService(TODAY.plusDays(1).atTime(3, 30)).attend(MEMBER_ID);

            verify(missionCompletionRepository).findByMemberIdAndPeriodKey(eq(MEMBER_ID), period.capture());
            assertThat(period.getValue()).isEqualTo(PERIOD);
        }

        @Test
        @DisplayName("미션이 꺼져 있으면(active=false) 지갑을 잠그지 않고 지급하지 않는다")
        void inactiveMission() {
            MissionDefinition inactive = MissionDefinition.defaultOf(MissionCode.ATTENDANCE);
            ReflectionTestUtils.setField(inactive, "active", false);
            when(missionDefinitionRepository.findById("ATTENDANCE")).thenReturn(Optional.of(inactive));

            AttendanceResponse response = service.attend(MEMBER_ID);

            assertThat(response.awarded()).isFalse();
            verify(hamaWalletService, never()).lockWallet(any());
        }
    }

    @Nested
    @DisplayName("오늘 약 기록")
    class DoseAllRecorded {

        @Test
        @DisplayName("성공: 오늘 회차가 모두 기록(먹음·안 먹음)되면 10코인")
        void success_allRecordedIncludingSkipped() {
            when(medicationDoseReader.readDoses(MEMBER_ID, TODAY, TODAY, NOW)).thenReturn(List.of(
                    dose(mock(MedicationRecord.class), DoseStatus.TAKEN),
                    dose(mock(MedicationRecord.class), DoseStatus.SKIPPED)));

            List<MissionRewardResponse> rewards = service.rewardDoseRecorded(MEMBER_ID, TODAY);

            assertThat(rewards).containsExactly(
                    new MissionRewardResponse(MissionCode.DOSE_ALL_RECORDED, "오늘 약 기록", 10, 10));
        }

        @Test
        @DisplayName("기록 안 된 회차가 하나라도 있으면 지급 없음")
        void notAllRecorded() {
            when(medicationDoseReader.readDoses(MEMBER_ID, TODAY, TODAY, NOW)).thenReturn(List.of(
                    dose(mock(MedicationRecord.class), DoseStatus.TAKEN),
                    dose(null, DoseStatus.UPCOMING)));

            assertThat(service.rewardDoseRecorded(MEMBER_ID, TODAY)).isEmpty();
            verify(missionCompletionRepository, never()).save(any());
        }

        @Test
        @DisplayName("오늘 예정 회차가 없으면 지급 없음")
        void noDosesToday() {
            when(medicationDoseReader.readDoses(MEMBER_ID, TODAY, TODAY, NOW)).thenReturn(List.of());

            assertThat(service.rewardDoseRecorded(MEMBER_ID, TODAY)).isEmpty();
        }

        @Test
        @DisplayName("지난 날짜 회차 기록은 판정도 하지 않는다 (소급 지급 없음)")
        void pastDate() {
            assertThat(service.rewardDoseRecorded(MEMBER_ID, TODAY.minusDays(1))).isEmpty();
            verifyNoInteractions(hamaWalletService, medicationDoseReader, missionCompletionRepository);
        }

        @Test
        @DisplayName("이미 받았으면 다시 채워도 재지급 없음 (조건 판정 전에 끝냄)")
        void alreadyRewarded() {
            completions.add(completed(MissionCode.DOSE_ALL_RECORDED, 10));

            assertThat(service.rewardDoseRecorded(MEMBER_ID, TODAY)).isEmpty();
            verifyNoInteractions(medicationDoseReader);
            verify(hamaWalletService, never()).creditMission(any(), anyInt(), anyString(), anyLong(), anyString(), any());
        }
    }

    @Nested
    @DisplayName("기분 기록 · 하루 상한")
    class MoodAndCap {

        @Test
        @DisplayName("성공: 오늘 날짜 일기면 5코인, 지난 날짜면 없음")
        void moodToday() {
            assertThat(service.rewardMoodRecorded(MEMBER_ID, TODAY.minusDays(1))).isEmpty();
            assertThat(service.rewardMoodRecorded(MEMBER_ID, TODAY)).extracting(MissionRewardResponse::amount)
                    .containsExactly(5);
        }

        @Test
        @DisplayName("상한: 오늘 18코인 받았으면 남은 2코인만 지급")
        void capClipsReward() {
            MissionDefinition bigMood = MissionDefinition.defaultOf(MissionCode.MOOD_RECORDED);
            bigMood.changeReward(15);
            when(missionDefinitionRepository.findById("MOOD_RECORDED")).thenReturn(Optional.of(bigMood));
            completions.add(completed(MissionCode.ATTENDANCE, 8));
            completions.add(completed(MissionCode.DOSE_ALL_RECORDED, 10));

            List<MissionRewardResponse> rewards = service.rewardMoodRecorded(MEMBER_ID, TODAY);

            assertThat(rewards).extracting(MissionRewardResponse::amount).containsExactly(2);
        }

        @Test
        @DisplayName("상한: 이미 20코인이면 달성만 기록하고 코인·보상 응답은 없음")
        void capReached() {
            completions.add(completed(MissionCode.ATTENDANCE, 10));
            completions.add(completed(MissionCode.DOSE_ALL_RECORDED, 10));
            ArgumentCaptor<MissionCompletion> saved = ArgumentCaptor.forClass(MissionCompletion.class);

            List<MissionRewardResponse> rewards = service.rewardMoodRecorded(MEMBER_ID, TODAY);

            assertThat(rewards).isEmpty();
            verify(missionCompletionRepository).save(saved.capture());
            assertThat(saved.getValue().getCoins()).isZero();
            assertThat(saved.getValue().getLedgerId()).isNull();
            verify(hamaWalletService, never()).creditMission(any(), anyInt(), anyString(), anyLong(), anyString(), any());
        }

        @Test
        @DisplayName("지급하면 달성 기록에 내역 ID 를 남긴다")
        void linksLedger() {
            ArgumentCaptor<MissionCompletion> saved = ArgumentCaptor.forClass(MissionCompletion.class);

            service.rewardMoodRecorded(MEMBER_ID, TODAY);

            verify(missionCompletionRepository).save(saved.capture());
            assertThat(saved.getValue().getLedgerId()).isEqualTo(500L);
            assertThat(saved.getValue().getPeriodKey()).isEqualTo(PERIOD);
        }
    }
}

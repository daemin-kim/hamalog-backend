package com.Hamalog.service.hama;

import static com.Hamalog.domain.hama.HamaDomainFixtures.smallCatalog;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.Hamalog.domain.hama.AvatarSlot;
import com.Hamalog.domain.hama.CoinLedger;
import com.Hamalog.domain.hama.CoinLedgerType;
import com.Hamalog.domain.hama.MemberItem;
import com.Hamalog.domain.hama.MemberWallet;
import com.Hamalog.domain.hama.MissionCode;
import com.Hamalog.domain.hama.MissionCompletion;
import com.Hamalog.domain.hama.MissionDefinition;
import com.Hamalog.domain.hama.MissionStatus;
import com.Hamalog.domain.medication.MedicationDose;
import com.Hamalog.dto.hama.response.AvatarItemResponse;
import com.Hamalog.dto.hama.response.CoinHistoryResponse;
import com.Hamalog.dto.hama.response.HamaResponse;
import com.Hamalog.dto.hama.response.MissionStatusResponse;
import com.Hamalog.repository.hama.AvatarItemRepository;
import com.Hamalog.repository.hama.CoinLedgerRepository;
import com.Hamalog.repository.hama.MemberAvatarRepository;
import com.Hamalog.repository.hama.MemberItemRepository;
import com.Hamalog.repository.hama.MemberWalletRepository;
import com.Hamalog.repository.hama.MissionCompletionRepository;
import com.Hamalog.repository.hama.MissionDefinitionRepository;
import com.Hamalog.service.medication.MedicationDoseReader;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.stream.LongStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Pageable;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
@DisplayName("하마씨 조회 서비스 테스트")
class HamaQueryServiceTest {

    private static final Long MEMBER_ID = 1L;
    private static final ZoneId ZONE = ZoneId.of("Asia/Seoul");
    private static final LocalDate TODAY = LocalDate.of(2026, 11, 29);
    private static final LocalDateTime NOW = TODAY.atTime(12, 0);

    @Mock
    private MemberWalletRepository memberWalletRepository;
    @Mock
    private CoinLedgerRepository coinLedgerRepository;
    @Mock
    private MissionDefinitionRepository missionDefinitionRepository;
    @Mock
    private MissionCompletionRepository missionCompletionRepository;
    @Mock
    private MedicationDoseReader medicationDoseReader;
    @Mock
    private AvatarItemRepository avatarItemRepository;
    @Mock
    private MemberItemRepository memberItemRepository;
    @Mock
    private MemberAvatarRepository memberAvatarRepository;

    private HamaQueryService service;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(NOW.atZone(ZONE).toInstant(), ZONE);
        HamaWalletService walletService = new HamaWalletService(memberWalletRepository, coinLedgerRepository, clock);
        AvatarItemReader reader = new AvatarItemReader(avatarItemRepository, memberItemRepository, memberAvatarRepository);
        service = new HamaQueryService(memberWalletRepository, coinLedgerRepository, missionDefinitionRepository,
                missionCompletionRepository, walletService, reader, medicationDoseReader, clock);

        lenient().when(avatarItemRepository.findByActiveTrue()).thenReturn(smallCatalog());
        lenient().when(memberAvatarRepository.findById(MEMBER_ID)).thenReturn(Optional.empty());
        lenient().when(missionDefinitionRepository.findByActiveTrueOrderBySortOrderAsc()).thenReturn(
                Arrays.stream(MissionCode.values()).map(MissionDefinition::defaultOf).toList());
    }

    private CoinLedger ledger(long id) {
        CoinLedger ledger = CoinLedger.mission(MEMBER_ID, 5, "출석", 1L, "MISSION:ATTENDANCE:" + id, 5, NOW);
        ReflectionTestUtils.setField(ledger, "coinLedgerId", id);
        return ledger;
    }

    @Nested
    @DisplayName("하마씨 화면")
    class Hama {

        @Test
        @DisplayName("처음 회원: 잔액 0, 전부 기본 착용, 오늘 복약이 없으면 약 미션은 숨김")
        void newMember() {
            when(memberWalletRepository.findById(MEMBER_ID)).thenReturn(Optional.empty());
            when(missionCompletionRepository.findByMemberIdAndPeriodKey(MEMBER_ID, "2026-11-29")).thenReturn(List.of());
            when(medicationDoseReader.readDoses(MEMBER_ID, TODAY, TODAY, NOW)).thenReturn(List.of());

            HamaResponse response = service.getHama(MEMBER_ID);

            assertThat(response.today()).isEqualTo(TODAY);
            assertThat(response.balance()).isZero();
            assertThat(response.dailyCap()).isEqualTo(20);
            assertThat(response.hasUnseenReward()).isFalse();
            assertThat(response.avatar()).hasSize(4);
            assertThat(response.avatar().get(AvatarSlot.FACE).itemId()).isEqualTo(21L);
            assertThat(response.missions()).extracting(MissionStatusResponse::code)
                    .containsExactly(MissionCode.ATTENDANCE, MissionCode.MOOD_RECORDED);
            assertThat(response.missions()).extracting(MissionStatusResponse::status)
                    .containsOnly(MissionStatus.TODO);
        }

        @Test
        @DisplayName("오늘 달성한 미션은 DONE, 오늘 받은 코인 합계, 이미 달성한 약 미션은 복약이 없어도 보인다")
        void doneMissions() {
            MemberWallet wallet = new MemberWallet(MEMBER_ID, NOW);
            wallet.credit(15, NOW);
            when(memberWalletRepository.findById(MEMBER_ID)).thenReturn(Optional.of(wallet));
            when(missionCompletionRepository.findByMemberIdAndPeriodKey(MEMBER_ID, "2026-11-29")).thenReturn(List.of(
                    new MissionCompletion(MEMBER_ID, MissionCode.ATTENDANCE, "2026-11-29", 5, NOW),
                    new MissionCompletion(MEMBER_ID, MissionCode.DOSE_ALL_RECORDED, "2026-11-29", 10, NOW)));
            CoinLedger reward = CoinLedger.mission(MEMBER_ID, 5, "출석", 1L, "attendance-1", 5, NOW);
            when(coinLedgerRepository.findByMemberIdAndTypeAndCreatedAtGreaterThanEqualOrderByCoinLedgerIdAsc(
                    eq(MEMBER_ID), eq(CoinLedgerType.MISSION), eq(TODAY.atTime(4, 0)), any()))
                    .thenReturn(List.of(reward));

            HamaResponse response = service.getHama(MEMBER_ID);

            assertThat(response.balance()).isEqualTo(15);
            assertThat(response.earnedToday()).isEqualTo(15);
            assertThat(response.hasUnseenReward()).isTrue();
            assertThat(response.unseenRewards()).singleElement().satisfies(item -> {
                assertThat(item.title()).isEqualTo("출석");
                assertThat(item.amount()).isEqualTo(5);
                assertThat(item.date()).isEqualTo(TODAY);
            });
            assertThat(response.missions()).extracting(MissionStatusResponse::code, MissionStatusResponse::status)
                    .containsExactly(
                            org.assertj.core.groups.Tuple.tuple(MissionCode.ATTENDANCE, MissionStatus.DONE),
                            org.assertj.core.groups.Tuple.tuple(MissionCode.DOSE_ALL_RECORDED, MissionStatus.DONE),
                            org.assertj.core.groups.Tuple.tuple(MissionCode.MOOD_RECORDED, MissionStatus.TODO));
            assertThat(response.missions().get(1).target()).isEqualTo("HOME_DOSES");
        }

        @Test
        @DisplayName("오늘 복약이 있으면 약 미션을 TODO 로 보여 준다")
        void doseMissionVisible() {
            when(memberWalletRepository.findById(MEMBER_ID)).thenReturn(Optional.empty());
            when(missionCompletionRepository.findByMemberIdAndPeriodKey(MEMBER_ID, "2026-11-29")).thenReturn(List.of());
            when(medicationDoseReader.readDoses(MEMBER_ID, TODAY, TODAY, NOW))
                    .thenReturn(List.of(mock(MedicationDose.class)));

            assertThat(service.getHama(MEMBER_ID).missions()).extracting(MissionStatusResponse::code)
                    .contains(MissionCode.DOSE_ALL_RECORDED);
        }

        @Test
        @DisplayName("점 배지: 마지막으로 본 내역 ID 이후의 미션 보상만 본다")
        void unseenAfterLastSeen() {
            MemberWallet wallet = new MemberWallet(MEMBER_ID, NOW);
            wallet.markSeen(30L);
            when(memberWalletRepository.findById(MEMBER_ID)).thenReturn(Optional.of(wallet));
            when(missionCompletionRepository.findByMemberIdAndPeriodKey(MEMBER_ID, "2026-11-29")).thenReturn(List.of());
            when(coinLedgerRepository.findByMemberIdAndTypeAndCoinLedgerIdGreaterThanOrderByCoinLedgerIdAsc(
                    eq(MEMBER_ID), eq(CoinLedgerType.MISSION), eq(30L), any()))
                    .thenReturn(List.of());

            HamaResponse response = service.getHama(MEMBER_ID);
            assertThat(response.hasUnseenReward()).isFalse();
            assertThat(response.unseenRewards()).isEmpty();
        }
    }

    @Nested
    @DisplayName("코인 내역")
    class CoinHistory {

        @Test
        @DisplayName("한 개 더 읽어 다음 페이지를 판단하고, nextCursor = 이번 페이지 마지막 ID")
        void pagination() {
            when(coinLedgerRepository.findByMemberIdOrderByCoinLedgerIdDesc(eq(MEMBER_ID), any()))
                    .thenReturn(LongStream.rangeClosed(1, 3).map(i -> 13 - i).mapToObj(HamaQueryServiceTest.this::ledger)
                            .toList());
            when(memberWalletRepository.findById(MEMBER_ID)).thenReturn(Optional.empty());
            ArgumentCaptor<Pageable> page = ArgumentCaptor.forClass(Pageable.class);

            CoinHistoryResponse response = service.getCoinHistory(MEMBER_ID, null, 2);

            verify(coinLedgerRepository).findByMemberIdOrderByCoinLedgerIdDesc(eq(MEMBER_ID), page.capture());
            assertThat(page.getValue().getPageSize()).isEqualTo(3);
            assertThat(response.items()).extracting(item -> item.id()).containsExactly(12L, 11L);
            assertThat(response.hasNext()).isTrue();
            assertThat(response.nextCursor()).isEqualTo(11L);
        }

        @Test
        @DisplayName("커서 다음 페이지가 마지막이면 nextCursor=null, 크기는 기본 30·최대 100")
        void lastPage() {
            when(coinLedgerRepository.findByMemberIdAndCoinLedgerIdLessThanOrderByCoinLedgerIdDesc(
                    eq(MEMBER_ID), eq(11L), any())).thenReturn(List.of(ledger(10L)));
            when(memberWalletRepository.findById(MEMBER_ID)).thenReturn(Optional.empty());
            ArgumentCaptor<Pageable> page = ArgumentCaptor.forClass(Pageable.class);

            CoinHistoryResponse response = service.getCoinHistory(MEMBER_ID, 11L, 500);

            verify(coinLedgerRepository).findByMemberIdAndCoinLedgerIdLessThanOrderByCoinLedgerIdDesc(
                    eq(MEMBER_ID), eq(11L), page.capture());
            assertThat(page.getValue().getPageSize()).isEqualTo(101);
            assertThat(response.hasNext()).isFalse();
            assertThat(response.nextCursor()).isNull();
            assertThat(service.getCoinHistory(MEMBER_ID, 11L, null).items()).hasSize(1);
        }
    }

    @Nested
    @DisplayName("상점 목록")
    class Items {

        @Test
        @DisplayName("기본 아이템과 구매한 아이템은 보유, 착용 중인 것은 equipped, 슬롯 필터")
        void ownedAndEquipped() {
            when(memberItemRepository.findByMemberId(MEMBER_ID)).thenReturn(List.of(new MemberItem(MEMBER_ID, 22L, 1L, NOW)));

            List<AvatarItemResponse> faces = service.getItems(MEMBER_ID, AvatarSlot.FACE);

            assertThat(faces).extracting(AvatarItemResponse::itemId).containsExactly(21L, 22L, 23L);
            assertThat(faces).extracting(AvatarItemResponse::owned).containsExactly(true, true, false);
            assertThat(faces).extracting(AvatarItemResponse::equipped).containsExactly(true, false, false);
            assertThat(faces.get(0).isDefault()).isTrue();
            assertThat(faces.get(0).slotName()).isEqualTo("얼굴");
            assertThat(service.getItems(MEMBER_ID, null)).hasSize(12);
        }
    }
}

package com.Hamalog.service.hama;

import static com.Hamalog.domain.hama.HamaDomainFixtures.smallCatalog;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.Hamalog.domain.hama.AvatarCatalog;
import com.Hamalog.domain.hama.AvatarItem;
import com.Hamalog.domain.hama.AvatarSlot;
import com.Hamalog.domain.hama.CoinLedger;
import com.Hamalog.domain.hama.MemberAvatar;
import com.Hamalog.domain.hama.MemberItem;
import com.Hamalog.domain.hama.MemberWallet;
import com.Hamalog.domain.hama.Purchase;
import com.Hamalog.dto.hama.request.HamaAvatarUpdateRequest;
import com.Hamalog.dto.hama.request.HamaPurchaseRequest;
import com.Hamalog.dto.hama.response.EquippedItemResponse;
import com.Hamalog.dto.hama.response.HamaAvatarResponse;
import com.Hamalog.dto.hama.response.HamaPurchaseResponse;
import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.exception.hama.InsufficientCoinsException;
import com.Hamalog.repository.hama.AvatarItemRepository;
import com.Hamalog.repository.hama.MemberAvatarRepository;
import com.Hamalog.repository.hama.MemberItemRepository;
import com.Hamalog.repository.hama.PurchaseRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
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

/**
 * 상점: 구매(HamaPurchaseService) · 착용(HamaAvatarService)
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("하마씨 상점 서비스 테스트 (구매 · 착용)")
class HamaShopServiceTest {

    private static final Long MEMBER_ID = 1L;
    private static final ZoneId ZONE = ZoneId.of("Asia/Seoul");
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 29, 12, 0);

    @Mock
    private PurchaseRepository purchaseRepository;

    @Mock
    private MemberItemRepository memberItemRepository;

    @Mock
    private MemberAvatarRepository memberAvatarRepository;

    @Mock
    private AvatarItemRepository avatarItemRepository;

    @Mock
    private HamaWalletService hamaWalletService;

    private HamaPurchaseService purchaseService;
    private HamaAvatarService avatarService;
    private MemberWallet wallet;
    private final List<MemberItem> ownedRows = new ArrayList<>();

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(NOW.atZone(ZONE).toInstant(), ZONE);
        AvatarItemReader reader = new AvatarItemReader(avatarItemRepository, memberItemRepository, memberAvatarRepository);
        avatarService = new HamaAvatarService(memberAvatarRepository, reader, hamaWalletService, clock);
        purchaseService = new HamaPurchaseService(purchaseRepository, memberItemRepository, reader,
                hamaWalletService, avatarService, clock);

        wallet = new MemberWallet(MEMBER_ID, NOW);
        lenient().when(avatarItemRepository.findByActiveTrue()).thenReturn(smallCatalog());
        lenient().when(memberItemRepository.findByMemberId(MEMBER_ID)).thenReturn(ownedRows);
        lenient().when(memberAvatarRepository.findById(MEMBER_ID)).thenReturn(Optional.empty());
        lenient().when(hamaWalletService.lockWallet(MEMBER_ID)).thenReturn(wallet);
        lenient().when(purchaseRepository.findByMemberIdAndIdempotencyKey(eq(MEMBER_ID), anyString()))
                .thenReturn(Optional.empty());
        lenient().when(purchaseRepository.save(any(Purchase.class))).thenAnswer(invocation -> {
            Purchase purchase = invocation.getArgument(0);
            ReflectionTestUtils.setField(purchase, "purchaseId", 7L);
            return purchase;
        });
        lenient().when(hamaWalletService.debitPurchase(any(), anyInt(), anyString(), anyLong(), anyString(), any()))
                .thenAnswer(invocation -> {
                    int price = invocation.getArgument(1);
                    int balanceAfter = wallet.debit(price, NOW);
                    return CoinLedger.purchase(MEMBER_ID, price, invocation.getArgument(2),
                            invocation.getArgument(3), invocation.getArgument(4), balanceAfter, NOW);
                });
    }

    private static Map<AvatarSlot, Long> slotIds(Map<AvatarSlot, EquippedItemResponse> avatar) {
        Map<AvatarSlot, Long> ids = new java.util.EnumMap<>(AvatarSlot.class);
        avatar.forEach((slot, item) -> ids.put(slot, item.itemId()));
        return ids;
    }

    @Nested
    @DisplayName("구매")
    class Purchasing {

        @Test
        @DisplayName("성공: 차감 · 지급 · 착용을 한 번에, 내역 문구는 '첫 아이템 외 n개 구매'")
        void success_debitGrantEquip() {
            // given: 잔액 40, 얼굴(10) + 액세서리(15)
            wallet.credit(40, NOW);
            var request = new HamaPurchaseRequest(List.of(22L, 12L), Map.of(AvatarSlot.FACE, 22L));

            // when
            HamaPurchaseResponse response = purchaseService.purchase(MEMBER_ID, "key-1", request);

            // then
            assertThat(response.purchasedItemIds()).containsExactly(22L, 12L);
            assertThat(response.totalPrice()).isEqualTo(25);
            assertThat(response.balance()).isEqualTo(15);
            assertThat(slotIds(response.avatar())).containsEntry(AvatarSlot.FACE, 22L)
                    .containsEntry(AvatarSlot.ACCESSORY, 11L);
            verify(hamaWalletService).debitPurchase(eq(wallet), eq(25), eq("face_a 이름 외 1개 구매"), eq(7L),
                    eq("PURCHASE:key-1"), eq(NOW));
            ArgumentCaptor<List<MemberItem>> granted = ArgumentCaptor.forClass(List.class);
            verify(memberItemRepository).saveAll(granted.capture());
            assertThat(granted.getValue()).extracting(MemberItem::getAvatarItemId).containsExactly(22L, 12L);
            verify(memberAvatarRepository).save(any(MemberAvatar.class));
        }

        @Test
        @DisplayName("멱등: 같은 키로 다시 요청하면 결제하지 않고 첫 결과(아이템·금액·결제 직후 잔액)를 돌려준다")
        void sameKeyReturnsFirstResult() {
            Purchase first = new Purchase(MEMBER_ID, "key-1", List.of(22L), 10, 5, NOW);
            when(purchaseRepository.findByMemberIdAndIdempotencyKey(MEMBER_ID, "key-1")).thenReturn(Optional.of(first));

            HamaPurchaseResponse response = purchaseService.purchase(MEMBER_ID, "key-1",
                    new HamaPurchaseRequest(List.of(22L), null));

            assertThat(response.purchasedItemIds()).containsExactly(22L);
            assertThat(response.totalPrice()).isEqualTo(10);
            assertThat(response.balance()).isEqualTo(5);
            verify(hamaWalletService, never()).debitPurchase(any(), anyInt(), anyString(), anyLong(), anyString(), any());
            verify(memberItemRepository, never()).saveAll(anyList());
        }

        @Test
        @DisplayName("잔액 부족: 409 INSUFFICIENT_COINS + 부족한 코인, 아무것도 저장하지 않음")
        void insufficientCoins() {
            wallet.credit(15, NOW);

            assertThatThrownBy(() -> purchaseService.purchase(MEMBER_ID, "key-1",
                    new HamaPurchaseRequest(List.of(32L), null)))
                    .isInstanceOfSatisfying(InsufficientCoinsException.class, e -> {
                        assertThat(e.getErrorCode()).isEqualTo(ErrorCode.INSUFFICIENT_COINS);
                        assertThat(e.getShortfall()).isEqualTo(15);
                        assertThat(e.details()).containsEntry("shortfall", 15)
                                .containsEntry("balance", 15).containsEntry("required", 30);
                    });
            verify(purchaseRepository, never()).save(any());
        }

        @Test
        @DisplayName("이미 보유한 아이템은 결제하지 않고 무시 (기본 아이템 포함)")
        void ownedItemsIgnored() {
            wallet.credit(10, NOW);
            ownedRows.add(new MemberItem(MEMBER_ID, 2L, 3L, NOW));

            HamaPurchaseResponse response = purchaseService.purchase(MEMBER_ID, "key-2",
                    new HamaPurchaseRequest(List.of(2L, 21L, 22L, 22L), null));

            assertThat(response.purchasedItemIds()).containsExactly(22L);
            assertThat(response.totalPrice()).isEqualTo(10);
            assertThat(response.balance()).isZero();
        }

        @Test
        @DisplayName("모두 보유했으면 결제·구매 기록 없이 착용만 적용")
        void allOwnedOnlyEquips() {
            ownedRows.add(new MemberItem(MEMBER_ID, 2L, 3L, NOW));

            HamaPurchaseResponse response = purchaseService.purchase(MEMBER_ID, "key-3",
                    new HamaPurchaseRequest(List.of(2L), Map.of(AvatarSlot.CLOTHES, 2L)));

            assertThat(response.purchasedItemIds()).isEmpty();
            assertThat(slotIds(response.avatar())).containsEntry(AvatarSlot.CLOTHES, 2L);
            verify(purchaseRepository, never()).save(any());
        }

        @Test
        @DisplayName("실패: 없는 아이템 404, 멱등 키 누락·형식 오류 400")
        void invalidRequests() {
            assertThatThrownBy(() -> purchaseService.purchase(MEMBER_ID, "key-4",
                    new HamaPurchaseRequest(List.of(999L), null)))
                    .hasFieldOrPropertyWithValue("errorCode", ErrorCode.AVATAR_ITEM_NOT_FOUND);
            assertThatThrownBy(() -> purchaseService.purchase(MEMBER_ID, null,
                    new HamaPurchaseRequest(List.of(22L), null)))
                    .hasFieldOrPropertyWithValue("errorCode", ErrorCode.IDEMPOTENCY_KEY_REQUIRED);
            assertThatThrownBy(() -> purchaseService.purchase(MEMBER_ID, "키 공백",
                    new HamaPurchaseRequest(List.of(22L), null)))
                    .hasFieldOrPropertyWithValue("errorCode", ErrorCode.IDEMPOTENCY_KEY_REQUIRED);
            assertThatThrownBy(() -> purchaseService.purchase(MEMBER_ID, "k".repeat(101),
                    new HamaPurchaseRequest(List.of(22L), null)))
                    .hasFieldOrPropertyWithValue("errorCode", ErrorCode.IDEMPOTENCY_KEY_REQUIRED);
            verify(purchaseRepository, never()).save(any());
        }

        @Test
        @DisplayName("실패: 구매하지 않은 아이템을 같이 착용하려 하면 409 ITEM_NOT_OWNED")
        void equipUnpurchased() {
            wallet.credit(20, NOW);

            assertThatThrownBy(() -> purchaseService.purchase(MEMBER_ID, "key-5",
                    new HamaPurchaseRequest(List.of(22L), Map.of(AvatarSlot.FACE, 23L))))
                    .hasFieldOrPropertyWithValue("errorCode", ErrorCode.ITEM_NOT_OWNED);
        }

        @Test
        @DisplayName("내역 문구: 1개면 '이름 구매'")
        void titleForSingleItem() {
            AvatarCatalog catalog = AvatarCatalog.of(smallCatalog());
            AvatarItem item = catalog.find(2L).orElseThrow();

            assertThat(HamaPurchaseService.purchaseTitle(List.of(item))).isEqualTo("clothes_a 이름 구매");
        }
    }

    @Nested
    @DisplayName("착용 저장")
    class Equipping {

        @Test
        @DisplayName("성공: 보유 아이템을 착용하면 보낸 슬롯만 바뀌고 나머지는 기본")
        void success_equipOwned() {
            ownedRows.add(new MemberItem(MEMBER_ID, 32L, 3L, NOW));
            ArgumentCaptor<MemberAvatar> saved = ArgumentCaptor.forClass(MemberAvatar.class);

            HamaAvatarResponse response = avatarService.updateAvatar(MEMBER_ID,
                    new HamaAvatarUpdateRequest(Map.of(AvatarSlot.BACKGROUND, 32L)));

            assertThat(slotIds(response.avatar())).hasSize(4).containsAllEntriesOf(Map.of(
                    AvatarSlot.CLOTHES, 1L, AvatarSlot.ACCESSORY, 11L, AvatarSlot.FACE, 21L, AvatarSlot.BACKGROUND, 32L));
            verify(hamaWalletService).lockWallet(MEMBER_ID);
            verify(memberAvatarRepository).save(saved.capture());
            assertThat(saved.getValue().itemIdOf(AvatarSlot.BACKGROUND)).isEqualTo(32L);
        }

        @Test
        @DisplayName("성공: 이미 착용 기록이 있으면 그 행을 고친다 (기본으로 되돌리기 포함)")
        void success_updateExisting() {
            ownedRows.add(new MemberItem(MEMBER_ID, 22L, 3L, NOW));
            MemberAvatar existing = new MemberAvatar(MEMBER_ID, Map.of(
                    AvatarSlot.CLOTHES, 1L, AvatarSlot.ACCESSORY, 11L, AvatarSlot.FACE, 22L,
                    AvatarSlot.BACKGROUND, 31L), NOW);
            when(memberAvatarRepository.findById(MEMBER_ID)).thenReturn(Optional.of(existing));

            avatarService.updateAvatar(MEMBER_ID, new HamaAvatarUpdateRequest(Map.of(AvatarSlot.FACE, 21L)));

            assertThat(existing.itemIdOf(AvatarSlot.FACE)).isEqualTo(21L);
            verify(memberAvatarRepository, never()).save(any());
        }

        @Test
        @DisplayName("실패: 보유하지 않은 아이템 409, 다른 슬롯 아이템 400, 없는 아이템 404")
        void failures() {
            assertThatThrownBy(() -> avatarService.updateAvatar(MEMBER_ID,
                    new HamaAvatarUpdateRequest(Map.of(AvatarSlot.FACE, 22L))))
                    .isInstanceOf(CustomException.class)
                    .hasFieldOrPropertyWithValue("errorCode", ErrorCode.ITEM_NOT_OWNED);
            assertThatThrownBy(() -> avatarService.updateAvatar(MEMBER_ID,
                    new HamaAvatarUpdateRequest(Map.of(AvatarSlot.FACE, 1L))))
                    .hasFieldOrPropertyWithValue("errorCode", ErrorCode.ITEM_SLOT_MISMATCH);
            assertThatThrownBy(() -> avatarService.updateAvatar(MEMBER_ID,
                    new HamaAvatarUpdateRequest(Map.of(AvatarSlot.FACE, 999L))))
                    .hasFieldOrPropertyWithValue("errorCode", ErrorCode.AVATAR_ITEM_NOT_FOUND);
            verify(memberAvatarRepository, never()).save(any());
        }
    }
}

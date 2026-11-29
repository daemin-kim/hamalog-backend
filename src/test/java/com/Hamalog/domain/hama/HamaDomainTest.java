package com.Hamalog.domain.hama;

import static com.Hamalog.domain.hama.HamaDomainFixtures.item;
import static com.Hamalog.domain.hama.HamaDomainFixtures.smallCatalog;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

@DisplayName("하마씨 도메인 규칙 테스트")
class HamaDomainTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 29, 12, 0);

    @Nested
    @DisplayName("미션 기간 · 상한 (MissionPolicy)")
    class Policy {

        @Test
        @DisplayName("기간은 04:00 에 바뀐다: 03:59 는 전날, 04:00 은 그날")
        void periodChangesAtFour() {
            assertThat(MissionPolicy.periodOf(LocalDateTime.of(2026, 11, 30, 3, 59)))
                    .isEqualTo(LocalDate.of(2026, 11, 29));
            assertThat(MissionPolicy.periodOf(LocalDateTime.of(2026, 11, 30, 4, 0)))
                    .isEqualTo(LocalDate.of(2026, 11, 30));
            assertThat(MissionPolicy.periodKey(LocalDate.of(2026, 11, 29))).isEqualTo("2026-11-29");
        }

        @Test
        @DisplayName("하루 상한 20: 남은 만큼만 지급하고, 다 찼으면 0")
        void dailyCap() {
            assertThat(MissionPolicy.coinsToGrant(10, 0)).isEqualTo(10);
            assertThat(MissionPolicy.coinsToGrant(10, 15)).isEqualTo(5);
            assertThat(MissionPolicy.coinsToGrant(5, 20)).isZero();
            assertThat(MissionPolicy.coinsToGrant(5, 25)).isZero();
        }
    }

    @Nested
    @DisplayName("지갑 (MemberWallet)")
    class Wallet {

        @Test
        @DisplayName("적립·차감 후 잔액을 돌려주고, 잔액보다 많이 차감할 수 없다")
        void creditAndDebit() {
            MemberWallet wallet = new MemberWallet(1L, NOW);

            assertThat(wallet.credit(20, NOW)).isEqualTo(20);
            assertThat(wallet.debit(15, NOW)).isEqualTo(5);
            assertThat(wallet.shortfallFor(30)).isEqualTo(25);
            assertThat(wallet.shortfallFor(5)).isZero();
            assertThatThrownBy(() -> wallet.debit(6, NOW)).isInstanceOf(IllegalStateException.class);
            assertThatThrownBy(() -> wallet.credit(0, NOW)).isInstanceOf(IllegalArgumentException.class);
            assertThat(wallet.getBalance()).isEqualTo(5);
        }
    }

    @Nested
    @DisplayName("카탈로그 (AvatarCatalog)")
    class Catalog {

        @Test
        @DisplayName("슬롯(옷 → 액세서리 → 얼굴 → 배경) → 슬롯 안 순서로 정렬하고 슬롯별 기본 아이템을 찾는다")
        void orderAndDefaults() {
            AvatarCatalog catalog = AvatarCatalog.of(List.copyOf(smallCatalog()).reversed());

            assertThat(catalog.items()).extracting(AvatarItem::getAvatarItemId)
                    .containsExactly(1L, 2L, 3L, 11L, 12L, 13L, 21L, 22L, 23L, 31L, 32L, 33L);
            assertThat(catalog.defaultOf(AvatarSlot.FACE).getAvatarItemId()).isEqualTo(21L);
            assertThat(catalog.defaultItemIds()).containsExactlyInAnyOrder(1L, 11L, 21L, 31L);
        }

        @Test
        @DisplayName("저장된 착용이 없으면 전부 기본, 판매 중단·슬롯 불일치 아이템은 기본으로 되돌린다")
        void resolveEquipped() {
            AvatarCatalog catalog = AvatarCatalog.of(smallCatalog());

            assertThat(catalog.resolveEquipped(null).values()).extracting(AvatarItem::getAvatarItemId)
                    .containsExactly(1L, 11L, 21L, 31L);

            Map<AvatarSlot, Long> saved = new EnumMap<>(AvatarSlot.class);
            saved.put(AvatarSlot.CLOTHES, 2L);
            saved.put(AvatarSlot.ACCESSORY, 999L); // 판매 중단
            saved.put(AvatarSlot.FACE, 32L);       // 다른 슬롯 아이템
            saved.put(AvatarSlot.BACKGROUND, 33L);
            assertThat(catalog.resolveEquipped(saved).values()).extracting(AvatarItem::getAvatarItemId)
                    .containsExactly(2L, 11L, 21L, 33L);
        }

        @Test
        @DisplayName("기본 아이템이 없는 슬롯은 설정 오류")
        void missingDefault() {
            AvatarCatalog catalog = AvatarCatalog.of(List.of(item(1L, "c", AvatarSlot.CLOTHES, 0, true, 0)));

            assertThatThrownBy(() -> catalog.defaultOf(AvatarSlot.FACE)).isInstanceOf(IllegalStateException.class);
        }
    }

    @Nested
    @DisplayName("착용 · 구매 엔티티")
    class Entities {

        @Test
        @DisplayName("착용은 모든 슬롯이 있어야 만들 수 있고 슬롯별로 바꾼다")
        void memberAvatar() {
            Map<AvatarSlot, Long> ids = new EnumMap<>(AvatarSlot.class);
            ids.put(AvatarSlot.CLOTHES, 1L);
            ids.put(AvatarSlot.ACCESSORY, 11L);
            ids.put(AvatarSlot.FACE, 21L);
            assertThatThrownBy(() -> new MemberAvatar(1L, ids, NOW)).isInstanceOf(IllegalArgumentException.class);

            ids.put(AvatarSlot.BACKGROUND, 31L);
            MemberAvatar avatar = new MemberAvatar(1L, ids, NOW);
            avatar.equip(AvatarSlot.FACE, 22L, NOW);

            assertThat(avatar.itemIds()).containsEntry(AvatarSlot.FACE, 22L).containsEntry(AvatarSlot.CLOTHES, 1L);
        }

        @Test
        @DisplayName("구매는 결제 아이템 ID 를 순서대로 보관하고 멱등 키로 내역 키를 만든다")
        void purchase() {
            Purchase purchase = new Purchase(1L, "key-1", List.of(22L, 12L), 25, 5, NOW);

            assertThat(purchase.itemIdList()).containsExactly(22L, 12L);
            assertThat(purchase.ledgerKey()).isEqualTo("PURCHASE:key-1");
            assertThat(MissionCode.DOSE_ALL_RECORDED.ledgerKey("2026-11-29"))
                    .isEqualTo("MISSION:DOSE_ALL_RECORDED:2026-11-29");
        }

        @Test
        @DisplayName("items.json 슬롯 키로 슬롯을 찾는다")
        void slotFromKey() {
            assertThat(AvatarSlot.fromKey("clothes")).isEqualTo(AvatarSlot.CLOTHES);
            assertThatThrownBy(() -> AvatarSlot.fromKey("outfit")).isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("아이템은 카탈로그 원본과 다를 때만 갱신한다")
        void itemSync() {
            AvatarItem item = item(1L, "face_smile", AvatarSlot.FACE, 10, false, 1);
            AvatarItemDefinition same = new AvatarItemDefinition(
                    "face_smile", "face_smile 이름", AvatarSlot.FACE, 10, false, 1, "face/face_smile.svg");

            assertThat(item.syncWith(same)).isFalse();
            assertThat(item.syncWith(new AvatarItemDefinition(
                    "face_smile", "웃는 얼굴", AvatarSlot.FACE, 12, false, 1, "face/face-smile.svg"))).isTrue();
            assertThat(item.getPrice()).isEqualTo(12);
            assertThat(item.getName()).isEqualTo("웃는 얼굴");
        }
    }
}

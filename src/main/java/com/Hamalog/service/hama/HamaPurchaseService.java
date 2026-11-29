package com.Hamalog.service.hama;

import com.Hamalog.domain.hama.AvatarCatalog;
import com.Hamalog.domain.hama.AvatarItem;
import com.Hamalog.domain.hama.AvatarSlot;
import com.Hamalog.domain.hama.MemberItem;
import com.Hamalog.domain.hama.MemberWallet;
import com.Hamalog.domain.hama.Purchase;
import com.Hamalog.dto.hama.request.HamaPurchaseRequest;
import com.Hamalog.dto.hama.response.EquippedItemResponse;
import com.Hamalog.dto.hama.response.HamaPurchaseResponse;
import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.exception.hama.InsufficientCoinsException;
import com.Hamalog.repository.hama.MemberItemRepository;
import com.Hamalog.repository.hama.PurchaseRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 하마씨 아이템 구매 서비스
 *
 * 차감 · 지급 · 착용을 한 트랜잭션으로 처리한다 (하나라도 실패하면 모두 취소).
 * - Idempotency-Key 필수. 같은 키로 다시 요청하면 결제하지 않고 첫 결과를 돌려준다 (두 번 눌러도 1번만 차감, AC-SHOP-02).
 * - 이미 보유한 아이템은 결제하지 않고 무시한다 (gaps.md H-3 추천안).
 * - 잔액 부족은 409 INSUFFICIENT_COINS + details.shortfall.
 */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
@Slf4j
public class HamaPurchaseService {

    private static final Pattern IDEMPOTENCY_KEY_PATTERN =
            Pattern.compile("^[A-Za-z0-9_.:\\-]{1," + Purchase.MAX_IDEMPOTENCY_KEY_LENGTH + "}$");

    private final PurchaseRepository purchaseRepository;
    private final MemberItemRepository memberItemRepository;
    private final AvatarItemReader avatarItemReader;
    private final HamaWalletService hamaWalletService;
    private final HamaAvatarService hamaAvatarService;
    private final Clock clock;

    /**
     * 아이템 구매 (+ 선택 착용)
     *
     * @throws CustomException IDEMPOTENCY_KEY_REQUIRED(400), AVATAR_ITEM_NOT_FOUND(404),
     *                         ITEM_SLOT_MISMATCH(400), ITEM_NOT_OWNED(409)
     * @throws InsufficientCoinsException 잔액 부족 (409)
     */
    @Transactional(rollbackFor = {Exception.class}, isolation = Isolation.READ_COMMITTED)
    public HamaPurchaseResponse purchase(Long memberId, String idempotencyKey, HamaPurchaseRequest request) {
        String key = validateIdempotencyKey(idempotencyKey);
        LocalDateTime now = LocalDateTime.now(clock);

        MemberWallet wallet = hamaWalletService.lockWallet(memberId);
        AvatarCatalog catalog = avatarItemReader.loadCatalog();

        Optional<Purchase> previous = purchaseRepository.findByMemberIdAndIdempotencyKey(memberId, key);
        if (previous.isPresent()) {
            log.info("구매 재요청 - 첫 결과 반환 - memberId: {}, purchaseId: {}", memberId, previous.get().getPurchaseId());
            return replay(memberId, previous.get(), catalog);
        }

        List<AvatarItem> requested = request.itemIds().stream()
                .distinct()
                .map(itemId -> catalog.find(itemId)
                        .orElseThrow(() -> new CustomException(ErrorCode.AVATAR_ITEM_NOT_FOUND)))
                .toList();
        Set<Long> owned = avatarItemReader.ownedItemIds(memberId, catalog);
        List<AvatarItem> toBuy = requested.stream()
                .filter(item -> !owned.contains(item.getAvatarItemId()))
                .toList();
        int totalPrice = toBuy.stream().mapToInt(AvatarItem::getPrice).sum();

        if (wallet.shortfallFor(totalPrice) > 0) {
            throw new InsufficientCoinsException(wallet.getBalance(), totalPrice);
        }

        List<Long> purchasedIds = toBuy.stream().map(AvatarItem::getAvatarItemId).toList();
        if (!toBuy.isEmpty()) {
            Purchase purchase = purchaseRepository.save(new Purchase(
                    memberId, key, purchasedIds, totalPrice, wallet.getBalance() - totalPrice, now));
            if (totalPrice > 0) {
                hamaWalletService.debitPurchase(wallet, totalPrice, purchaseTitle(toBuy),
                        purchase.getPurchaseId(), purchase.ledgerKey(), now);
            }
            memberItemRepository.saveAll(toBuy.stream()
                    .map(item -> new MemberItem(memberId, item.getAvatarItemId(), purchase.getPurchaseId(), now))
                    .toList());
            log.info("아이템 구매 - memberId: {}, items: {}, price: {}, balance: {}",
                    memberId, purchasedIds, totalPrice, wallet.getBalance());
        }

        Map<AvatarSlot, AvatarItem> avatar;
        if (request.hasEquip()) {
            Set<Long> ownedAfter = new HashSet<>(owned);
            ownedAfter.addAll(purchasedIds);
            avatar = hamaAvatarService.equip(memberId, request.equip(), catalog, ownedAfter, now);
        } else {
            avatar = avatarItemReader.equipped(memberId, catalog);
        }

        return new HamaPurchaseResponse(purchasedIds, totalPrice, wallet.getBalance(), EquippedItemResponse.mapOf(avatar));
    }

    // ========== Private Methods ==========

    private String validateIdempotencyKey(String idempotencyKey) {
        if (idempotencyKey == null || !IDEMPOTENCY_KEY_PATTERN.matcher(idempotencyKey).matches()) {
            throw new CustomException(ErrorCode.IDEMPOTENCY_KEY_REQUIRED);
        }
        return idempotencyKey;
    }

    /**
     * 같은 키 재요청: 첫 구매의 아이템·금액·결제 직후 잔액 + 현재 착용
     */
    private HamaPurchaseResponse replay(Long memberId, Purchase purchase, AvatarCatalog catalog) {
        return new HamaPurchaseResponse(
                purchase.itemIdList(),
                purchase.getTotalPrice(),
                purchase.getBalanceAfter(),
                EquippedItemResponse.mapOf(avatarItemReader.equipped(memberId, catalog))
        );
    }

    /**
     * 내역 문구: "잠옷 세트 구매" / "잠옷 세트 외 1개 구매"
     */
    static String purchaseTitle(List<AvatarItem> items) {
        String first = items.get(0).getName();
        if (items.size() == 1) {
            return first + " 구매";
        }
        return first + " 외 " + (items.size() - 1) + "개 구매";
    }
}

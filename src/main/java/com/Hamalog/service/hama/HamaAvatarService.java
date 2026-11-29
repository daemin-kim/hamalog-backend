package com.Hamalog.service.hama;

import com.Hamalog.domain.hama.AvatarCatalog;
import com.Hamalog.domain.hama.AvatarItem;
import com.Hamalog.domain.hama.AvatarSlot;
import com.Hamalog.domain.hama.MemberAvatar;
import com.Hamalog.dto.hama.request.HamaAvatarUpdateRequest;
import com.Hamalog.dto.hama.response.EquippedItemResponse;
import com.Hamalog.dto.hama.response.HamaAvatarResponse;
import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.repository.hama.MemberAvatarRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 하마씨 착용 저장 서비스
 *
 * 보유한 아이템만 착용할 수 있고(미보유 → 409 ITEM_NOT_OWNED), 슬롯마다 정확히 1개를 착용한다.
 * 같은 회원의 착용·구매가 겹치지 않도록 지갑 잠금을 회원 단위 잠금으로 함께 쓴다.
 */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
@Slf4j
public class HamaAvatarService {

    private final MemberAvatarRepository memberAvatarRepository;
    private final AvatarItemReader avatarItemReader;
    private final HamaWalletService hamaWalletService;
    private final Clock clock;

    /**
     * 착용 저장 (보낸 슬롯만 바꾸고 나머지는 그대로)
     *
     * @throws CustomException AVATAR_ITEM_NOT_FOUND(404), ITEM_SLOT_MISMATCH(400), ITEM_NOT_OWNED(409)
     */
    @Transactional(rollbackFor = {Exception.class}, isolation = Isolation.READ_COMMITTED)
    public HamaAvatarResponse updateAvatar(Long memberId, HamaAvatarUpdateRequest request) {
        hamaWalletService.lockWallet(memberId);
        AvatarCatalog catalog = avatarItemReader.loadCatalog();
        Set<Long> owned = avatarItemReader.ownedItemIds(memberId, catalog);

        Map<AvatarSlot, AvatarItem> equipped = equip(memberId, request.equip(), catalog, owned,
                LocalDateTime.now(clock));
        return new HamaAvatarResponse(EquippedItemResponse.mapOf(equipped));
    }

    /**
     * 착용 적용 (회원 잠금을 잡은 트랜잭션 안에서만)
     *
     * @param changes 슬롯 → 착용할 아이템 ID
     * @param owned   보유 아이템 ID (구매 직후라면 이번 구매 포함)
     * @return 적용 후 착용 상태
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Map<AvatarSlot, AvatarItem> equip(
            Long memberId,
            Map<AvatarSlot, Long> changes,
            AvatarCatalog catalog,
            Set<Long> owned,
            LocalDateTime now
    ) {
        Map<AvatarSlot, AvatarItem> requested = validate(changes, catalog, owned);

        Optional<MemberAvatar> saved = memberAvatarRepository.findById(memberId);
        Map<AvatarSlot, AvatarItem> equipped = catalog.resolveEquipped(saved.map(MemberAvatar::itemIds).orElse(null));
        equipped.putAll(requested);

        if (saved.isPresent()) {
            MemberAvatar avatar = saved.get();
            equipped.forEach((slot, item) -> {
                if (!item.getAvatarItemId().equals(avatar.itemIdOf(slot))) {
                    avatar.equip(slot, item.getAvatarItemId(), now);
                }
            });
        } else {
            Map<AvatarSlot, Long> itemIds = new EnumMap<>(AvatarSlot.class);
            equipped.forEach((slot, item) -> itemIds.put(slot, item.getAvatarItemId()));
            memberAvatarRepository.save(new MemberAvatar(memberId, itemIds, now));
        }

        log.info("하마씨 착용 저장 - memberId: {}, changed: {}", memberId, requested.keySet());
        return equipped;
    }

    /**
     * 아이템 존재 → 슬롯 일치 → 보유 순으로 검증
     */
    private Map<AvatarSlot, AvatarItem> validate(Map<AvatarSlot, Long> changes, AvatarCatalog catalog, Set<Long> owned) {
        Map<AvatarSlot, AvatarItem> requested = new EnumMap<>(AvatarSlot.class);
        changes.forEach((slot, itemId) -> {
            AvatarItem item = catalog.find(itemId)
                    .orElseThrow(() -> new CustomException(ErrorCode.AVATAR_ITEM_NOT_FOUND));
            if (item.getSlot() != slot) {
                throw new CustomException(ErrorCode.ITEM_SLOT_MISMATCH);
            }
            if (!owned.contains(itemId)) {
                throw new CustomException(ErrorCode.ITEM_NOT_OWNED);
            }
            requested.put(slot, item);
        });
        return requested;
    }
}

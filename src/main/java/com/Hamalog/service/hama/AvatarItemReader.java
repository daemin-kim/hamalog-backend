package com.Hamalog.service.hama;

import com.Hamalog.domain.hama.AvatarCatalog;
import com.Hamalog.domain.hama.AvatarItem;
import com.Hamalog.domain.hama.AvatarSlot;
import com.Hamalog.domain.hama.MemberAvatar;
import com.Hamalog.domain.hama.MemberItem;
import com.Hamalog.repository.hama.AvatarItemRepository;
import com.Hamalog.repository.hama.MemberAvatarRepository;
import com.Hamalog.repository.hama.MemberItemRepository;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 아이템 카탈로그 · 보유 · 착용 조회기
 *
 * 하마씨 화면, 상점, 착용 저장, 구매가 같은 규칙(기본 아이템은 모두 보유, 착용 없으면 기본)을 쓰도록 한 곳에 둔다.
 */
@Component
@RequiredArgsConstructor
public class AvatarItemReader {

    private final AvatarItemRepository avatarItemRepository;
    private final MemberItemRepository memberItemRepository;
    private final MemberAvatarRepository memberAvatarRepository;

    /**
     * 판매·착용 가능한 카탈로그
     */
    public AvatarCatalog loadCatalog() {
        return AvatarCatalog.of(avatarItemRepository.findByActiveTrue());
    }

    /**
     * 보유 아이템 ID = 기본 아이템 + 구매한 아이템
     */
    public Set<Long> ownedItemIds(Long memberId, AvatarCatalog catalog) {
        Set<Long> owned = new HashSet<>(catalog.defaultItemIds());
        memberItemRepository.findByMemberId(memberId).stream()
                .map(MemberItem::getAvatarItemId)
                .forEach(owned::add);
        return owned;
    }

    /**
     * 착용 아이템 (저장된 착용이 없으면 전부 기본)
     */
    public Map<AvatarSlot, AvatarItem> equipped(Long memberId, AvatarCatalog catalog) {
        Map<AvatarSlot, Long> saved = memberAvatarRepository.findById(memberId)
                .map(MemberAvatar::itemIds)
                .orElse(null);
        return catalog.resolveEquipped(saved);
    }
}

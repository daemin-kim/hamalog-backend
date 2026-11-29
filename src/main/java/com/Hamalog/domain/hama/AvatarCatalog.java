package com.Hamalog.domain.hama;

import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 판매·착용 가능한 아이템 카탈로그 (요청 단위 계산값)
 *
 * 아이템 수가 적어(v1 24개) 요청마다 전부 읽어 메모리에서 찾는다.
 * 정렬: 슬롯(상점 탭 순서) → 슬롯 안 sortOrder.
 */
public final class AvatarCatalog {

    private static final Comparator<AvatarItem> DISPLAY_ORDER = Comparator
            .comparing(AvatarItem::getSlot)
            .thenComparingInt(AvatarItem::getSortOrder)
            .thenComparing(AvatarItem::getAvatarItemId, Comparator.nullsLast(Comparator.naturalOrder()));

    private final List<AvatarItem> items;
    private final Map<Long, AvatarItem> itemById;
    private final Map<AvatarSlot, AvatarItem> defaultBySlot;

    private AvatarCatalog(List<AvatarItem> activeItems) {
        this.items = activeItems.stream().sorted(DISPLAY_ORDER).toList();
        this.itemById = items.stream().collect(Collectors.toMap(AvatarItem::getAvatarItemId, Function.identity()));
        this.defaultBySlot = new EnumMap<>(AvatarSlot.class);
        // 슬롯마다 기본 아이템 1개 (여러 개면 정렬상 첫 번째)
        for (AvatarItem item : items) {
            if (item.isDefaultItem()) {
                defaultBySlot.putIfAbsent(item.getSlot(), item);
            }
        }
    }

    public static AvatarCatalog of(List<AvatarItem> activeItems) {
        return new AvatarCatalog(activeItems);
    }

    public List<AvatarItem> items() {
        return items;
    }

    public Optional<AvatarItem> find(Long itemId) {
        return Optional.ofNullable(itemById.get(itemId));
    }

    /**
     * 슬롯의 기본 아이템
     *
     * @throws IllegalStateException 카탈로그에 그 슬롯의 기본 아이템이 없음 (시드 누락)
     */
    public AvatarItem defaultOf(AvatarSlot slot) {
        AvatarItem item = defaultBySlot.get(slot);
        if (item == null) {
            throw new IllegalStateException("기본 아이템이 없는 슬롯: " + slot);
        }
        return item;
    }

    public List<Long> defaultItemIds() {
        return defaultBySlot.values().stream().map(AvatarItem::getAvatarItemId).toList();
    }

    /**
     * 착용 상태 해석: 저장된 착용(없으면 전부 기본) → 판매 중단·슬롯 불일치 아이템은 기본으로
     *
     * @param saved 저장된 착용 아이템 ID (없으면 null)
     */
    public Map<AvatarSlot, AvatarItem> resolveEquipped(Map<AvatarSlot, Long> saved) {
        Map<AvatarSlot, AvatarItem> equipped = new EnumMap<>(AvatarSlot.class);
        for (AvatarSlot slot : AvatarSlot.values()) {
            Long itemId = saved != null ? saved.get(slot) : null;
            AvatarItem item = itemId != null ? itemById.get(itemId) : null;
            equipped.put(slot, item != null && item.getSlot() == slot ? item : defaultOf(slot));
        }
        return equipped;
    }
}

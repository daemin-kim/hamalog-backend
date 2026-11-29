package com.Hamalog.domain.hama;

import java.util.ArrayList;
import java.util.List;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * 하마씨 도메인 테스트 픽스처 (ID 가 채워진 카탈로그)
 */
public final class HamaDomainFixtures {

    private HamaDomainFixtures() {
    }

    public static AvatarItem item(Long id, String code, AvatarSlot slot, int price, boolean defaultItem, int sortOrder) {
        AvatarItem item = AvatarItem.from(new AvatarItemDefinition(
                code, code + " 이름", slot, price, defaultItem, sortOrder, slot.getKey() + "/" + code + ".svg"));
        ReflectionTestUtils.setField(item, "avatarItemId", id);
        return item;
    }

    /**
     * 슬롯마다 기본 1개(ID 1·11·21·31) + 유료 2개 = 12개
     * <pre>
     * CLOTHES    1 기본 / 2·3 (20)
     * ACCESSORY 11 기본 / 12·13 (15)
     * FACE      21 기본 / 22·23 (10)
     * BACKGROUND 31 기본 / 32·33 (30)
     * </pre>
     */
    public static List<AvatarItem> smallCatalog() {
        List<AvatarItem> items = new ArrayList<>();
        addSlot(items, AvatarSlot.CLOTHES, 1L, 20);
        addSlot(items, AvatarSlot.ACCESSORY, 11L, 15);
        addSlot(items, AvatarSlot.FACE, 21L, 10);
        addSlot(items, AvatarSlot.BACKGROUND, 31L, 30);
        return items;
    }

    private static void addSlot(List<AvatarItem> items, AvatarSlot slot, long baseId, int price) {
        String prefix = slot.getKey();
        items.add(item(baseId, prefix + "_basic", slot, 0, true, 0));
        items.add(item(baseId + 1, prefix + "_a", slot, price, false, 1));
        items.add(item(baseId + 2, prefix + "_b", slot, price, false, 2));
    }
}

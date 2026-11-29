package com.Hamalog.domain.hama;

import java.util.Arrays;
import lombok.Getter;

/**
 * 하마씨 꾸미기 슬롯
 *
 * 슬롯마다 아이템을 정확히 1개 착용한다 (기본 아이템이 "없음" 역할).
 * 선언 순서 = 상점 카테고리 탭 순서 (옷 | 액세서리 | 얼굴 | 배경, ux/screens/gamification.md §3-3).
 * {@code key} 는 디자인 산출물(design/assets/hama-items/items.json)의 slot 값이다.
 */
@Getter
public enum AvatarSlot {

    CLOTHES("clothes", "옷"),
    ACCESSORY("accessory", "액세서리"),
    FACE("face", "얼굴"),
    BACKGROUND("background", "배경");

    private final String key;
    private final String displayName;

    AvatarSlot(String key, String displayName) {
        this.key = key;
        this.displayName = displayName;
    }

    /**
     * items.json 의 slot 값(face·accessory·clothes·background)으로 찾기
     *
     * @throws IllegalArgumentException 알 수 없는 슬롯
     */
    public static AvatarSlot fromKey(String key) {
        return Arrays.stream(values())
                .filter(slot -> slot.key.equals(key))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("알 수 없는 하마씨 슬롯: " + key));
    }
}

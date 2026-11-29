package com.Hamalog.domain.hama;

/**
 * 아이템 카탈로그 원본 한 줄 (design/assets/hama-items/items.json)
 *
 * @param code        영구 키 (회원 보유 기록의 기준, 바꾸지 않는다)
 * @param name        표시 이름
 * @param slot        슬롯
 * @param price       가격 (코인, 기본 아이템 0)
 * @param defaultItem 기본 아이템 여부 (모든 회원이 처음부터 보유·착용)
 * @param sortOrder   슬롯 안 표시 순서
 * @param assetKey    그림 파일 경로 (예: face/face-smile.svg)
 */
public record AvatarItemDefinition(
        String code,
        String name,
        AvatarSlot slot,
        int price,
        boolean defaultItem,
        int sortOrder,
        String assetKey
) {
}

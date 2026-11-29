package com.Hamalog.dto.hama.response;

import com.Hamalog.domain.hama.AvatarItem;
import com.Hamalog.domain.hama.AvatarSlot;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.EnumMap;
import java.util.Map;

@Schema(description = "착용 중인 아이템")
public record EquippedItemResponse(
        @Schema(description = "아이템 ID", example = "14")
        Long itemId,

        @Schema(description = "아이템 코드 (영구 키, 앱 그림 매핑용)", example = "clothes_pajama")
        String code,

        @Schema(description = "아이템 이름 (접근성 라벨용)", example = "잠옷 세트")
        String name,

        @Schema(description = "그림 파일 경로 (items.json 의 file)", example = "clothes/clothes-pajama.svg")
        String assetKey
) {
    public static EquippedItemResponse from(AvatarItem item) {
        return new EquippedItemResponse(item.getAvatarItemId(), item.getCode(), item.getName(), item.getAssetKey());
    }

    /**
     * 슬롯 → 착용 아이템 (CLOTHES, ACCESSORY, FACE, BACKGROUND 순)
     */
    public static Map<AvatarSlot, EquippedItemResponse> mapOf(Map<AvatarSlot, AvatarItem> equipped) {
        Map<AvatarSlot, EquippedItemResponse> avatar = new EnumMap<>(AvatarSlot.class);
        equipped.forEach((slot, item) -> avatar.put(slot, from(item)));
        return avatar;
    }
}

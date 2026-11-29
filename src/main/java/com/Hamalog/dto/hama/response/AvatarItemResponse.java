package com.Hamalog.dto.hama.response;

import com.Hamalog.domain.hama.AvatarItem;
import com.Hamalog.domain.hama.AvatarSlot;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "상점 아이템")
public record AvatarItemResponse(
        @Schema(description = "아이템 ID (구매·착용 요청에 사용)", example = "14")
        Long itemId,

        @Schema(description = "아이템 코드 (영구 키, 앱 그림 매핑용)", example = "clothes_pajama")
        String code,

        @Schema(description = "이름", example = "잠옷 세트")
        String name,

        @Schema(description = "슬롯", example = "CLOTHES")
        AvatarSlot slot,

        @Schema(description = "슬롯 표시 이름", example = "옷")
        String slotName,

        @Schema(description = "가격 (코인, 기본 아이템 0)", example = "20")
        int price,

        @Schema(description = "그림 파일 경로 (items.json 의 file)", example = "clothes/clothes-pajama.svg")
        String assetKey,

        @Schema(description = "기본 아이템 (모든 회원이 처음부터 보유)", example = "false")
        boolean isDefault,

        @Schema(description = "슬롯 안 표시 순서", example = "1")
        int sortOrder,

        @Schema(description = "보유 여부", example = "false")
        boolean owned,

        @Schema(description = "착용 중 여부", example = "false")
        boolean equipped
) {
    public static AvatarItemResponse of(AvatarItem item, boolean owned, boolean equipped) {
        return new AvatarItemResponse(
                item.getAvatarItemId(),
                item.getCode(),
                item.getName(),
                item.getSlot(),
                item.getSlot().getDisplayName(),
                item.getPrice(),
                item.getAssetKey(),
                item.isDefaultItem(),
                item.getSortOrder(),
                owned,
                equipped
        );
    }
}

package com.Hamalog.dto.hama.response;

import com.Hamalog.domain.hama.AvatarSlot;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.Map;

@Schema(description = "구매 결과 (같은 Idempotency-Key 재요청이면 첫 결과의 구매 아이템·금액·잔액)")
public record HamaPurchaseResponse(
        @Schema(description = "이번에 결제한 아이템 ID (이미 보유한 아이템은 빠짐)", example = "[14, 8]")
        List<Long> purchasedItemIds,

        @Schema(description = "결제 코인", example = "35")
        int totalPrice,

        @Schema(description = "결제 후 잔액", example = "10")
        int balance,

        @Schema(description = "슬롯(CLOTHES, ACCESSORY, FACE, BACKGROUND) → 착용 아이템 (현재 상태)")
        Map<AvatarSlot, EquippedItemResponse> avatar
) {
}

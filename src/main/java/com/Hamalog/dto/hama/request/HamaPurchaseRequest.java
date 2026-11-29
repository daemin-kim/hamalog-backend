package com.Hamalog.dto.hama.request;

import com.Hamalog.domain.hama.AvatarSlot;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;

@Schema(description = "아이템 구매 요청 (차감·지급·착용을 한 번에)")
public record HamaPurchaseRequest(
        @NotEmpty(message = "구매할 아이템이 필요합니다")
        @Size(max = 50, message = "한 번에 최대 50개까지 구매할 수 있습니다")
        @Schema(description = "구매할 아이템 ID. 이미 보유한 아이템은 결제하지 않고 무시",
                example = "[14, 8]", requiredMode = Schema.RequiredMode.REQUIRED)
        List<@NotNull(message = "아이템 ID는 필수입니다") Long> itemIds,

        @Schema(description = "구매 후 바로 착용할 아이템 (선택). 슬롯 → 아이템 ID, 보내지 않은 슬롯은 그대로",
                example = "{\"CLOTHES\": 14, \"ACCESSORY\": 8}", nullable = true)
        Map<AvatarSlot, @NotNull(message = "아이템 ID는 필수입니다") Long> equip
) {
    public boolean hasEquip() {
        return equip != null && !equip.isEmpty();
    }
}

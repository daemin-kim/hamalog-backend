package com.Hamalog.dto.hama.request;

import com.Hamalog.domain.hama.AvatarSlot;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.util.Map;

@Schema(description = "착용 저장 요청 (보유 아이템만)")
public record HamaAvatarUpdateRequest(
        @NotEmpty(message = "착용할 아이템이 필요합니다")
        @Schema(description = "슬롯(CLOTHES, ACCESSORY, FACE, BACKGROUND) → 아이템 ID. 보내지 않은 슬롯은 그대로",
                example = "{\"CLOTHES\": 14, \"FACE\": 2}", requiredMode = Schema.RequiredMode.REQUIRED)
        Map<AvatarSlot, @NotNull(message = "아이템 ID는 필수입니다") Long> equip
) {
}

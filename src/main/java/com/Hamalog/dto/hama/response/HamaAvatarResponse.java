package com.Hamalog.dto.hama.response;

import com.Hamalog.domain.hama.AvatarSlot;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.Map;

@Schema(description = "착용 저장 결과")
public record HamaAvatarResponse(
        @Schema(description = "슬롯(CLOTHES, ACCESSORY, FACE, BACKGROUND) → 착용 아이템. 4개 슬롯 항상 포함")
        Map<AvatarSlot, EquippedItemResponse> avatar
) {
}

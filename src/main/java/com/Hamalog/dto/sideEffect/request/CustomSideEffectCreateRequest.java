package com.Hamalog.dto.sideEffect.request;

import com.Hamalog.validation.MaxGraphemes;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;

@Schema(description = "직접 입력 증상 추가 요청")
public record CustomSideEffectCreateRequest(
        @NotBlank(message = "{sideEffect.customName.notBlank}")
        @MaxGraphemes(value = 20, message = "{sideEffect.customName.size}")
        @Schema(description = "증상 이름 (앞뒤 공백 제외 1-20자)", example = "충동 조절 안됨",
                requiredMode = Schema.RequiredMode.REQUIRED)
        String name
) {}

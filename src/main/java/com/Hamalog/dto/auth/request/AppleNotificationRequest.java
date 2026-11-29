package com.Hamalog.dto.auth.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;

@Schema(description = "Apple 서버 간 알림 (Apple 이 보내는 본문 그대로)")
public record AppleNotificationRequest(
        @Schema(description = "Apple 이 서명한 JWT. events 클레임에 type·sub 가 들어 있다",
                requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "{apple.notification.payload.notBlank}")
        String payload
) {
    @Override
    public String toString() {
        return "AppleNotificationRequest[payload=***]";
    }
}

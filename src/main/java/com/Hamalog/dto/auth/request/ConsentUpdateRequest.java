package com.Hamalog.dto.auth.request;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 선택 동의 변경 요청 (PUT /member/consents). 바꾸지 않을 항목은 null(생략)로 보낸다.
 */
@Schema(description = "선택 동의 변경 요청")
public record ConsentUpdateRequest(
        @Schema(description = "(선택) 야간(21시 이후) 알림 수신 동의", example = "true")
        Boolean nightNotification,

        @Schema(description = "(선택) 홍보 및 마케팅 이용 동의", example = "false")
        Boolean marketing,

        @Schema(description = "(선택) 마케팅 목적 개인정보 제3자 제공 동의", example = "false")
        Boolean marketingThirdParty
) {
    /**
     * 바꿀 항목이 하나도 없는지 확인
     */
    public boolean hasNoUpdates() {
        return nightNotification == null && marketing == null && marketingThirdParty == null;
    }
}

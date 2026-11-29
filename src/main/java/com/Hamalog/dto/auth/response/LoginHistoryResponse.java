package com.Hamalog.dto.auth.response;

import com.Hamalog.domain.security.LoginHistory;
import com.Hamalog.security.DeviceNameParser;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDateTime;

public record LoginHistoryResponse(
    Long loginHistoryId,
    @Schema(description = "로그인(시도) 시각", example = "2026-11-29T13:30:00")
    LocalDateTime loginTime,
    @Schema(description = "IP (화면에는 표시하지 않음)", example = "123.45.67.89")
    String ipAddress,
    String userAgent,
    @Schema(description = "아이콘용 기기 종류: MOBILE · TABLET · DESKTOP · UNKNOWN", example = "MOBILE")
    String deviceType,
    @Schema(description = "사람이 읽는 기기 이름. 못 읽으면 \"알 수 없는 기기\"", example = "iPhone · 하마로그 앱")
    String deviceName,
    @Schema(description = "SUCCESS · FAILED", example = "SUCCESS")
    String loginStatus,
    @Schema(description = "아직 로그인된 세션인지 (실패 기록은 false)", example = "true")
    Boolean isActive,
    @Schema(description = "로그아웃(세션 종료) 시각")
    LocalDateTime logoutTime
) {
    public static LoginHistoryResponse from(LoginHistory loginHistory) {
        String deviceName = loginHistory.getDeviceName() != null
                ? loginHistory.getDeviceName()
                : DeviceNameParser.parse(loginHistory.getUserAgent(), null).name();
        return new LoginHistoryResponse(
            loginHistory.getLoginHistoryId(),
            loginHistory.getLoginTime(),
            loginHistory.getIpAddress(),
            loginHistory.getUserAgent(),
            loginHistory.getDeviceType() != null ? loginHistory.getDeviceType().name() : null,
            deviceName,
            loginHistory.getLoginStatus().name(),
            loginHistory.getIsActive(),
            loginHistory.getLogoutTime()
        );
    }
}

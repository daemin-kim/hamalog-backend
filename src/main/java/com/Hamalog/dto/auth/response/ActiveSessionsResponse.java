package com.Hamalog.dto.auth.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDateTime;
import java.util.List;

@Schema(description = "로그인한 기기(살아 있는 세션) 목록. 현재 세션이 맨 위, 나머지는 최근 로그인 순")
public record ActiveSessionsResponse(
    @Schema(description = "살아 있는 세션 수 (현재 세션 포함)", example = "2")
    int totalActiveSessions,
    List<SessionInfo> sessions
) {
    public record SessionInfo(
        Long loginHistoryId,
        @Schema(description = "세션 ID (DELETE /auth/sessions/{session-id} 에 쓴다)", example = "3f9c2a1e-...")
        String sessionId,
        @Schema(description = "로그인 시각", example = "2026-11-29T13:30:00")
        LocalDateTime loginTime,
        @Schema(description = "이 세션이 마지막으로 토큰을 갱신한 시각 (없으면 로그인 시각)", example = "2026-11-29T15:02:11")
        LocalDateTime lastActiveAt,
        @Schema(description = "IP (화면에는 표시하지 않음)", example = "123.45.67.89")
        String ipAddress,
        @Schema(description = "아이콘용 기기 종류: MOBILE · TABLET · DESKTOP · UNKNOWN", example = "MOBILE")
        String deviceType,
        @Schema(description = "사람이 읽는 기기 이름. 못 읽으면 \"알 수 없는 기기\"", example = "iPhone · 하마로그 앱")
        String deviceName,
        String userAgent,
        @Schema(description = "이 요청을 보낸 세션인지 (\"이 기기\")", example = "true")
        boolean isCurrentSession
    ) {}

    public static ActiveSessionsResponse of(int total, List<SessionInfo> sessions) {
        return new ActiveSessionsResponse(total, sessions);
    }
}

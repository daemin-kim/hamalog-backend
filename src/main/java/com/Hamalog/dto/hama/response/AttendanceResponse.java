package com.Hamalog.dto.hama.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

@Schema(description = "출석 결과 (멱등: 이미 출석했으면 awarded=false)")
public record AttendanceResponse(
        @Schema(description = "이번 호출로 출석 보상을 받았는지", example = "true")
        boolean awarded,

        @Schema(description = "이번 호출로 받은 출석 코인 (이미 출석했으면 0)", example = "5")
        int reward,

        @Schema(description = "현재 잔액", example = "50")
        int balance,

        @Schema(description = "이번 호출로 지급된 보상 (없으면 빈 배열)")
        List<MissionRewardResponse> rewards
) {
    public static AttendanceResponse of(List<MissionRewardResponse> rewards, int balance) {
        int reward = rewards.stream().mapToInt(MissionRewardResponse::amount).sum();
        return new AttendanceResponse(!rewards.isEmpty(), reward, balance, rewards);
    }
}

package com.Hamalog.dto.hama.response;

import com.Hamalog.domain.hama.CoinLedger;
import com.Hamalog.domain.hama.MissionCode;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "이번 요청으로 지급된 미션 보상 (앱 축하 토스트 근거)")
public record MissionRewardResponse(
        @Schema(description = "미션 코드", example = "DOSE_ALL_RECORDED")
        MissionCode missionCode,

        @Schema(description = "미션 이름", example = "오늘 약 기록")
        String title,

        @Schema(description = "지급 코인 (하루 상한에 걸리면 정의 보상보다 작을 수 있음)", example = "10")
        int amount,

        @Schema(description = "지급 후 잔액", example = "25")
        int balanceAfter
) {
    public static MissionRewardResponse of(MissionCode missionCode, CoinLedger ledger) {
        return new MissionRewardResponse(missionCode, ledger.getTitle(), ledger.getAmount(), ledger.getBalanceAfter());
    }
}

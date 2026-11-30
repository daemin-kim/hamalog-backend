package com.Hamalog.dto.hama.response;

import com.Hamalog.domain.hama.AvatarSlot;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@Schema(description = "하마씨 화면 (잔액 · 착용 · 오늘의 미션)")
public record HamaResponse(
        @Schema(description = "미션 기준 날짜 (04:00 기준 논리적 날짜)", example = "2026-11-29")
        LocalDate today,

        @Schema(description = "코인 잔액", example = "45")
        int balance,

        @Schema(description = "오늘 받은 코인", example = "15")
        int earnedToday,

        @Schema(description = "하루 최대 코인", example = "20")
        int dailyCap,

        @Schema(description = "하마씨 화면을 마지막으로 본 뒤(POST /hama/seen) 지급된 보상이 있는지 (홈 아이콘 점 배지)",
                example = "true")
        boolean hasUnseenReward,

        @ArraySchema(arraySchema = @Schema(description = "하마씨 화면을 마지막으로 본 뒤 지급된 미션 보상 (오래된 순, 최대 20개) - "
                + "보상 '+n' 연출용. 연출한 뒤 POST /hama/seen 에 마지막 id 를 upToLedgerId 로 보낸다"))
        List<CoinLedgerResponse> unseenRewards,

        @Schema(description = "슬롯(CLOTHES, ACCESSORY, FACE, BACKGROUND) → 착용 아이템. 4개 슬롯 항상 포함")
        Map<AvatarSlot, EquippedItemResponse> avatar,

        @Schema(description = "오늘의 미션 (정렬 순). 오늘 예정 복약이 없으면 DOSE_ALL_RECORDED 는 빠짐(이미 달성했으면 포함)")
        List<MissionStatusResponse> missions
) {
}

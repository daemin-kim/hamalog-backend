package com.Hamalog.dto.hama.request;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "하마씨 화면 봄 표시 (본문 생략 가능)")
public record HamaSeenRequest(
        @Schema(description = "연출로 보여 준 마지막 보상 내역 id (GET /hama 의 unseenRewards 마지막 id). "
                + "생략하면 지금까지 전부", example = "31", nullable = true)
        Long upToLedgerId
) {
}

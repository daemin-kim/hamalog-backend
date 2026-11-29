package com.Hamalog.dto.hama.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

@Schema(description = "코인 내역 (최신순, 커서 페이지)")
public record CoinHistoryResponse(
        @Schema(description = "현재 잔액", example = "25")
        int balance,

        @Schema(description = "내역 (최신순)")
        List<CoinLedgerResponse> items,

        @Schema(description = "다음 페이지 커서 (마지막이면 null) → GET /hama/coins?cursor={nextCursor}",
                example = "12", nullable = true)
        Long nextCursor,

        @Schema(description = "다음 페이지가 있는지", example = "true")
        boolean hasNext
) {
}

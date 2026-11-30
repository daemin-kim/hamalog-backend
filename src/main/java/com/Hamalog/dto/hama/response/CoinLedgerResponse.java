package com.Hamalog.dto.hama.response;

import com.Hamalog.domain.activity.LogicalDateRange;
import com.Hamalog.domain.hama.CoinLedger;
import com.Hamalog.domain.hama.CoinLedgerType;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Schema(description = "코인 내역 한 줄")
public record CoinLedgerResponse(
        @Schema(description = "내역 ID (다음 페이지 커서)", example = "31")
        Long id,

        @Schema(description = "코인 (+ 적립 / − 사용)", example = "-20")
        int amount,

        @Schema(description = "MISSION 적립 / PURCHASE 사용 / ADJUST 운영 조정", example = "PURCHASE")
        CoinLedgerType type,

        @Schema(description = "표시 문구", example = "잠옷 세트 구매")
        String title,

        @Schema(description = "반영 후 잔액", example = "25")
        int balanceAfter,

        @Schema(description = "일시", example = "2026-11-29T12:00:00")
        LocalDateTime createdAt,

        @Schema(description = "날짜 (04:00 기준 하루 - 내역 날짜 묶음용)", example = "2026-11-29")
        LocalDate date
) {
    public static CoinLedgerResponse from(CoinLedger ledger) {
        return new CoinLedgerResponse(
                ledger.getCoinLedgerId(),
                ledger.getAmount(),
                ledger.getType(),
                ledger.getTitle(),
                ledger.getBalanceAfter(),
                ledger.getCreatedAt(),
                ledger.getCreatedAt() == null ? null : LogicalDateRange.logicalDateOf(ledger.getCreatedAt())
        );
    }
}

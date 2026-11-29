package com.Hamalog.dto.auth.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import org.springframework.data.domain.Page;

public record LoginHistoryListResponse(
    List<LoginHistoryResponse> histories,
    int totalPages,
    long totalElements,
    int currentPage,
    int pageSize,
    boolean hasNext,
    boolean hasPrevious,
    @Schema(description = "최근 7일 로그인 실패 횟수 (3 이상이면 앱이 비밀번호 변경 배너를 띄운다)", example = "0")
    long recentFailedCount,
    @Schema(description = "로그인 기록 보관 기간(일). 이보다 오래된 기록은 지워지고 목록에도 나오지 않는다", example = "90")
    int retentionDays
) {
    public static LoginHistoryListResponse from(Page<LoginHistoryResponse> page, long recentFailedCount, int retentionDays) {
        return new LoginHistoryListResponse(
            page.getContent(),
            page.getTotalPages(),
            page.getTotalElements(),
            page.getNumber(),
            page.getSize(),
            page.hasNext(),
            page.hasPrevious(),
            recentFailedCount,
            retentionDays
        );
    }
}

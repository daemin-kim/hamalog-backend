package com.Hamalog.controller.report;

import com.Hamalog.config.ApiVersion;
import com.Hamalog.dto.report.response.ReportResponse;
import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.security.CustomUserDetails;
import com.Hamalog.service.report.ReportService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 리포트 Controller (리포트 탭)
 *
 * 회원은 JWT 인증 정보에서 가져오므로 경로에 회원 ID 가 없다.
 */
@Tag(name = "Report API", description = "리포트 집계(복약·수면·증상·마음) + 규칙 기반 하마씨 리포트 문장 API")
@SecurityRequirement(name = "bearerAuth")
@RestController
@RequestMapping(ApiVersion.CURRENT + "/report")
@RequiredArgsConstructor
public class ReportController {

    private final ReportService reportService;

    @Operation(summary = "리포트 조회",
            description = "오늘(04:00 기준)로 끝나는 days 일(7·30·60) 동안의 복약 이행률(약별 포함), 수면 통계, "
                    + "증상 일별 점수·상위 증상, 기분 분포와 영역별 하마씨 리포트 문장을 한 번에 돌려줍니다. "
                    + "영역마다 recordDays·hasEnoughData(기록일 3일 이상)가 있어 데이터 부족 화면을 판단할 수 있습니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "조회 성공",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = ReportResponse.class))),
            @ApiResponse(responseCode = "400", description = "days 가 7·30·60 이 아님 (INVALID_REPORT_PERIOD)",
                    content = @Content),
            @ApiResponse(responseCode = "401", description = "인증 실패", content = @Content)
    })
    @GetMapping
    public ResponseEntity<ReportResponse> getReport(
            @Parameter(description = "기간 일수: 7, 30, 60 (기본 7)", example = "7")
            @RequestParam(defaultValue = "7") int days,
            @AuthenticationPrincipal CustomUserDetails userDetails
    ) {
        Long memberId = getAuthenticatedMemberId(userDetails);
        return ResponseEntity.ok(reportService.getReport(memberId, days));
    }

    private Long getAuthenticatedMemberId(CustomUserDetails userDetails) {
        if (userDetails == null || userDetails.getMember() == null
                || userDetails.getMember().getMemberId() == null) {
            throw new CustomException(ErrorCode.UNAUTHORIZED);
        }
        return userDetails.getMember().getMemberId();
    }
}

package com.Hamalog.controller.medication;

import com.Hamalog.config.ApiVersion;
import com.Hamalog.dto.medication.response.MedicationAdherenceResponse;
import com.Hamalog.dto.medication.response.MedicationSummaryResponse;
import com.Hamalog.security.annotation.CurrentMemberId;
import com.Hamalog.service.medication.MedicationStatsService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.LocalDate;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@Tag(name = "Medication Stats API", description = "복약 통계 관련 API")
@SecurityRequirement(name = "bearerAuth")
@RestController
@RequestMapping(ApiVersion.MEDICATION_STATS)
@RequiredArgsConstructor
public class MedicationStatsController {

    private final MedicationStatsService medicationStatsService;

    @Operation(summary = "내 복약 이행률 조회",
            description = "로그인한 회원의 기간별 복약 이행률을 조회합니다 (회원은 토큰으로 정함). 일별 통계와 미복용 날짜 목록을 포함합니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "복약 이행률 조회 성공",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = MedicationAdherenceResponse.class))),
            @ApiResponse(responseCode = "400", description = "기간 오류", content = @Content),
            @ApiResponse(responseCode = "401", description = "인증 실패", content = @Content)
    })
    @GetMapping("/adherence")
    public ResponseEntity<MedicationAdherenceResponse> getMyAdherence(
            @CurrentMemberId Long memberId,
            @Parameter(description = "시작 날짜 (yyyy-MM-dd)", required = true, example = "2026-11-01")
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @Parameter(description = "종료 날짜 (yyyy-MM-dd)", required = true, example = "2026-11-30")
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate
    ) {
        return ResponseEntity.ok(medicationStatsService.getAdherence(memberId, startDate, endDate));
    }

    @Operation(summary = "내 복약 현황 요약 조회",
            description = "로그인한 회원의 오늘/이번 주/이번 달 복약 이행률과 스케줄별 통계를 조회합니다 (회원은 토큰으로 정함).")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "복약 현황 요약 조회 성공",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = MedicationSummaryResponse.class))),
            @ApiResponse(responseCode = "401", description = "인증 실패", content = @Content)
    })
    @GetMapping("/summary")
    public ResponseEntity<MedicationSummaryResponse> getMySummary(@CurrentMemberId Long memberId) {
        return ResponseEntity.ok(medicationStatsService.getSummary(memberId));
    }
}

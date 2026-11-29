package com.Hamalog.controller.home;

import com.Hamalog.config.ApiVersion;
import com.Hamalog.dto.home.response.DailyLogResponse;
import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.security.CustomUserDetails;
import com.Hamalog.service.home.DailyLogService;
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
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 하루 로그 Controller (홈 [하루 로그] 탭)
 *
 * 회원은 JWT 인증 정보에서 가져오므로 경로에 회원 ID 가 없다.
 */
@Tag(name = "Daily Log API", description = "하루 로그(그날의 증상·수면·마음 일기 기록 모음) API")
@SecurityRequirement(name = "bearerAuth")
@RestController
@RequestMapping(ApiVersion.CURRENT + "/daily-log")
@RequiredArgsConstructor
public class DailyLogController {

    private final DailyLogService dailyLogService;

    @Operation(summary = "하루 로그 조회",
            description = "그날의 증상 기록(04:00 ~ 다음날 04:00 기록 시각 기준), 수면 기록(기상 날짜 기준), 마음 일기를 "
                    + "한 번에 돌려줍니다. date 생략 시 오늘(04:00 이전이면 전날). 없는 기록은 빈 배열 또는 null 입니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "조회 성공",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = DailyLogResponse.class))),
            @ApiResponse(responseCode = "400", description = "날짜 형식 오류", content = @Content),
            @ApiResponse(responseCode = "401", description = "인증 실패", content = @Content)
    })
    @GetMapping
    public ResponseEntity<DailyLogResponse> getDailyLog(
            @Parameter(description = "조회 날짜 (yyyy-MM-dd, 생략 시 오늘)", example = "2026-11-29")
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @AuthenticationPrincipal CustomUserDetails userDetails
    ) {
        Long memberId = getAuthenticatedMemberId(userDetails);
        return ResponseEntity.ok(dailyLogService.getDailyLog(memberId, date));
    }

    private Long getAuthenticatedMemberId(CustomUserDetails userDetails) {
        if (userDetails == null || userDetails.getMember() == null
                || userDetails.getMember().getMemberId() == null) {
            throw new CustomException(ErrorCode.UNAUTHORIZED);
        }
        return userDetails.getMember().getMemberId();
    }
}

package com.Hamalog.controller.home;

import com.Hamalog.config.ApiVersion;
import com.Hamalog.dto.home.response.HomeCalendarResponse;
import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.security.CustomUserDetails;
import com.Hamalog.service.home.HomeCalendarService;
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
 * 홈 화면 Controller
 *
 * 회원은 JWT 인증 정보에서 가져오므로 경로에 회원 ID 가 없다.
 */
@Tag(name = "Home API", description = "홈 화면 주간 캘린더·연속 기록일 API")
@SecurityRequirement(name = "bearerAuth")
@RestController
@RequestMapping(ApiVersion.CURRENT + "/home")
@RequiredArgsConstructor
public class HomeController {

    private final HomeCalendarService homeCalendarService;

    @Operation(summary = "홈 캘린더 조회",
            description = "from ~ to (양 끝 포함, 최대 62일) 날짜마다 복약 이행률·증상·수면·마음 일기 기록 여부를 돌려주고, "
                    + "홈 인사 문구용 연속 기록일(streakDays)과 기록 존재 여부(hasAnyRecord)를 함께 돌려줍니다. "
                    + "doseRate 는 GET /medication-doses 의 summary.rate 와 같은 계산이며 예정 회차가 없는 날은 null 입니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "조회 성공",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = HomeCalendarResponse.class))),
            @ApiResponse(responseCode = "400", description = "날짜 형식 오류, from > to 또는 62일 초과 (INVALID_QUERY_RANGE)",
                    content = @Content),
            @ApiResponse(responseCode = "401", description = "인증 실패", content = @Content)
    })
    @GetMapping("/calendar")
    public ResponseEntity<HomeCalendarResponse> getCalendar(
            @Parameter(description = "시작 날짜 (yyyy-MM-dd)", required = true, example = "2026-11-23")
            @RequestParam("from") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @Parameter(description = "끝 날짜 (yyyy-MM-dd)", required = true, example = "2026-11-29")
            @RequestParam("to") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @AuthenticationPrincipal CustomUserDetails userDetails
    ) {
        Long memberId = getAuthenticatedMemberId(userDetails);
        return ResponseEntity.ok(homeCalendarService.getCalendar(memberId, from, to));
    }

    private Long getAuthenticatedMemberId(CustomUserDetails userDetails) {
        if (userDetails == null || userDetails.getMember() == null
                || userDetails.getMember().getMemberId() == null) {
            throw new CustomException(ErrorCode.UNAUTHORIZED);
        }
        return userDetails.getMember().getMemberId();
    }
}

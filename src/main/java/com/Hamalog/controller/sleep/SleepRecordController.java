package com.Hamalog.controller.sleep;

import com.Hamalog.config.ApiVersion;
import com.Hamalog.dto.sleep.request.SleepRecordCreateRequest;
import com.Hamalog.dto.sleep.request.SleepRecordUpdateRequest;
import com.Hamalog.dto.sleep.response.SleepRecordResponse;
import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.security.CustomUserDetails;
import com.Hamalog.service.sleep.SleepRecordService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

/**
 * 수면 기록 Controller
 *
 * 모든 요청은 토큰의 회원 기준으로 처리하며, 본인 기록만 조회·수정·삭제할 수 있습니다.
 */
@Tag(name = "Sleep Record API", description = "수면 기록 API (기록 날짜 = 기상 날짜, 회원·날짜당 1건)")
@SecurityRequirement(name = "bearerAuth")
@RestController
@RequestMapping(ApiVersion.SLEEP_RECORD)
@RequiredArgsConstructor
public class SleepRecordController {

    private final SleepRecordService sleepRecordService;

    @Operation(summary = "수면 기록 생성",
            description = "기록 날짜는 기상 시각의 날짜입니다. 같은 날짜에 기록이 있으면 409 - 앱은 확인 후 PUT 으로 덮어씁니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "생성 성공",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = SleepRecordResponse.class))),
            @ApiResponse(responseCode = "400", description = "기상 ≤ 취침 또는 24시간 초과", content = @Content),
            @ApiResponse(responseCode = "401", description = "인증 실패", content = @Content),
            @ApiResponse(responseCode = "409", description = "같은 날짜 기록 있음 (SLEEP_RECORD_ALREADY_EXISTS)", content = @Content)
    })
    @PostMapping
    public ResponseEntity<SleepRecordResponse> createSleepRecord(
            @Valid @RequestBody SleepRecordCreateRequest request,
            @AuthenticationPrincipal CustomUserDetails userDetails) {

        Long memberId = getAuthenticatedMemberId(userDetails);
        SleepRecordResponse response = sleepRecordService.createSleepRecord(memberId, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @Operation(summary = "날짜별 수면 기록 조회", description = "그 날(기상 날짜) 기록이 없으면 404")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "조회 성공",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = SleepRecordResponse.class))),
            @ApiResponse(responseCode = "401", description = "인증 실패", content = @Content),
            @ApiResponse(responseCode = "404", description = "기록 없음 (SLEEP_RECORD_NOT_FOUND)", content = @Content)
    })
    @GetMapping("/date/{record-date}")
    public ResponseEntity<SleepRecordResponse> getSleepRecordByDate(
            @Parameter(description = "기록 날짜 (yyyy-MM-dd)", required = true, example = "2026-11-29", in = ParameterIn.PATH)
            @PathVariable("record-date") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate recordDate,
            @AuthenticationPrincipal CustomUserDetails userDetails) {

        Long memberId = getAuthenticatedMemberId(userDetails);
        return ResponseEntity.ok(sleepRecordService.getSleepRecordByDate(memberId, recordDate));
    }

    @Operation(summary = "기간별 수면 기록 조회",
            description = "from ~ to (양 끝 포함, 최대 366일) 기록을 날짜 오름차순으로 돌려줍니다. 기록 없는 날은 빠집니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "조회 성공"),
            @ApiResponse(responseCode = "400", description = "from > to 또는 366일 초과 (INVALID_SLEEP_QUERY_RANGE)", content = @Content),
            @ApiResponse(responseCode = "401", description = "인증 실패", content = @Content)
    })
    @GetMapping
    public ResponseEntity<List<SleepRecordResponse>> getSleepRecords(
            @Parameter(description = "시작 날짜 (yyyy-MM-dd)", required = true, example = "2026-11-23")
            @RequestParam("from") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @Parameter(description = "끝 날짜 (yyyy-MM-dd)", required = true, example = "2026-11-29")
            @RequestParam("to") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @AuthenticationPrincipal CustomUserDetails userDetails) {

        Long memberId = getAuthenticatedMemberId(userDetails);
        return ResponseEntity.ok(sleepRecordService.getSleepRecords(memberId, from, to));
    }

    @Operation(summary = "수면 기록 수정", description = "전체 교체. 기상 날짜가 바뀌어 다른 기록과 겹치면 409")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "수정 성공",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = SleepRecordResponse.class))),
            @ApiResponse(responseCode = "400", description = "기상 ≤ 취침 또는 24시간 초과", content = @Content),
            @ApiResponse(responseCode = "401", description = "인증 실패", content = @Content),
            @ApiResponse(responseCode = "403", description = "다른 회원의 기록", content = @Content),
            @ApiResponse(responseCode = "404", description = "기록 없음", content = @Content),
            @ApiResponse(responseCode = "409", description = "바뀐 날짜에 다른 기록 있음", content = @Content)
    })
    @PutMapping("/{sleep-record-id}")
    public ResponseEntity<SleepRecordResponse> updateSleepRecord(
            @Parameter(description = "수면 기록 ID", required = true, example = "1", in = ParameterIn.PATH)
            @PathVariable("sleep-record-id") Long sleepRecordId,
            @Valid @RequestBody SleepRecordUpdateRequest request,
            @AuthenticationPrincipal CustomUserDetails userDetails) {

        Long memberId = getAuthenticatedMemberId(userDetails);
        return ResponseEntity.ok(sleepRecordService.updateSleepRecord(memberId, sleepRecordId, request));
    }

    @Operation(summary = "수면 기록 삭제")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "삭제 성공"),
            @ApiResponse(responseCode = "401", description = "인증 실패", content = @Content),
            @ApiResponse(responseCode = "403", description = "다른 회원의 기록", content = @Content),
            @ApiResponse(responseCode = "404", description = "기록 없음", content = @Content)
    })
    @DeleteMapping("/{sleep-record-id}")
    public ResponseEntity<Void> deleteSleepRecord(
            @Parameter(description = "수면 기록 ID", required = true, example = "1", in = ParameterIn.PATH)
            @PathVariable("sleep-record-id") Long sleepRecordId,
            @AuthenticationPrincipal CustomUserDetails userDetails) {

        Long memberId = getAuthenticatedMemberId(userDetails);
        sleepRecordService.deleteSleepRecord(memberId, sleepRecordId);
        return ResponseEntity.noContent().build();
    }

    private Long getAuthenticatedMemberId(CustomUserDetails userDetails) {
        if (userDetails == null || userDetails.getMember() == null) {
            throw new CustomException(ErrorCode.UNAUTHORIZED);
        }
        return userDetails.getMember().getMemberId();
    }
}

package com.Hamalog.controller.medication;

import com.Hamalog.config.ApiVersion;
import com.Hamalog.dto.medication.request.DoseBatchRequest;
import com.Hamalog.dto.medication.request.DoseRecordRequest;
import com.Hamalog.dto.medication.response.DailyDoseResponse;
import com.Hamalog.dto.medication.response.DoseResponse;
import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.security.CustomUserDetails;
import com.Hamalog.service.medication.MedicationDoseCommandService;
import com.Hamalog.service.medication.MedicationDoseQueryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.time.LocalDate;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

/**
 * 복용 회차 Controller
 *
 * 회차 = (스케줄, 복용 시각, 논리적 날짜). 논리적 하루는 04:00 ~ 다음날 04:00 이다.
 * 회원은 JWT 인증 정보에서 가져오며, 다른 회원의 스케줄 회차는 403 이다.
 */
@Tag(name = "Medication Dose API", description = "하루 복용 회차 조회·기록 API (회차 기준 upsert)")
@RestController
@RequestMapping(ApiVersion.MEDICATION_DOSE)
@RequiredArgsConstructor
public class MedicationDoseController {

    private final MedicationDoseQueryService medicationDoseQueryService;
    private final MedicationDoseCommandService medicationDoseCommandService;

    @Operation(summary = "하루 복용 회차 조회",
            description = "그날 먹어야 할 회차를 시간대(MORNING/LUNCH/EVENING)별로 묶어 상태와 함께 반환합니다. "
                    + "date 생략 시 오늘(04:00 이전이면 전날). 활성 스케줄이고 복약 기간 안인 회차만 포함합니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "조회 성공",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = DailyDoseResponse.class))),
            @ApiResponse(responseCode = "400", description = "날짜 형식 오류", content = @Content),
            @ApiResponse(responseCode = "401", description = "인증 실패", content = @Content)
    })
    @GetMapping
    public ResponseEntity<DailyDoseResponse> getDailyDoses(
            @Parameter(description = "조회 날짜 (yyyy-MM-dd, 생략 시 오늘)", example = "2026-11-29")
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @AuthenticationPrincipal CustomUserDetails userDetails
    ) {
        Long memberId = getAuthenticatedMemberId(userDetails);
        return ResponseEntity.ok(medicationDoseQueryService.getDailyDoses(memberId, date));
    }

    @Operation(summary = "복용 회차 기록 (upsert)",
            description = "회차를 TAKEN 또는 SKIPPED 로 기록합니다. 같은 회차에 다시 보내면 덮어쓰며 기록은 1건만 남습니다. "
                    + "TAKEN 에 takenAt 을 생략하면 현재 시각으로 기록합니다. "
                    + "기록 가능한 날짜는 복약 기간 안에서 오늘을 포함한 최근 7일(오늘−6일 ~ 오늘, 04:00 기준 논리적 날짜)이며, 예정 시각 전인 오늘 회차도 미리 기록할 수 있습니다. "
                    + "오늘 예정 회차가 모두 기록(TAKEN·SKIPPED)되면 '오늘 약 기록' 미션 코인을 지급하고 rewards 에 담습니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "기록 성공",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = DoseResponse.class))),
            @ApiResponse(responseCode = "400", description = "기록할 수 없는 날짜(INVALID_DOSE_DATE), 미래 takenAt, 잘못된 status",
                    content = @Content),
            @ApiResponse(responseCode = "401", description = "인증 실패", content = @Content),
            @ApiResponse(responseCode = "403", description = "다른 회원의 스케줄", content = @Content),
            @ApiResponse(responseCode = "404", description = "스케줄 없음, 스케줄 소속이 아닌 복용 시각, 그 회차 전에 삭제된 복용 시각",
                    content = @Content),
            @ApiResponse(responseCode = "409", description = "기록이 없던 같은 회차를 정확히 동시에 처음 기록 (RESOURCE_CONFLICT)",
                    content = @Content)
    })
    @PutMapping("/{schedule-id}/{time-id}/{date}")
    public ResponseEntity<DoseResponse> recordDose(
            @Parameter(in = ParameterIn.PATH, description = "복약 스케줄 ID", required = true, example = "101")
            @PathVariable("schedule-id") Long scheduleId,
            @Parameter(in = ParameterIn.PATH, description = "복용 시각 ID", required = true, example = "2")
            @PathVariable("time-id") Long timeId,
            @Parameter(in = ParameterIn.PATH, description = "회차 날짜 (yyyy-MM-dd, 04:00 기준 논리적 날짜)",
                    required = true, example = "2026-11-29")
            @PathVariable("date") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @Valid @RequestBody DoseRecordRequest request,
            @AuthenticationPrincipal CustomUserDetails userDetails
    ) {
        Long memberId = getAuthenticatedMemberId(userDetails);
        return ResponseEntity.ok(medicationDoseCommandService.recordDose(memberId, scheduleId, timeId, date, request));
    }

    @Operation(summary = "복용 회차 기록 취소",
            description = "회차의 기록을 지웁니다 (기록이 없어도 204). 날짜 제약은 기록과 같습니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "취소 성공", content = @Content),
            @ApiResponse(responseCode = "400", description = "기록할 수 없는 날짜 (INVALID_DOSE_DATE)", content = @Content),
            @ApiResponse(responseCode = "401", description = "인증 실패", content = @Content),
            @ApiResponse(responseCode = "403", description = "다른 회원의 스케줄", content = @Content),
            @ApiResponse(responseCode = "404", description = "스케줄 또는 복용 시각 없음", content = @Content)
    })
    @DeleteMapping("/{schedule-id}/{time-id}/{date}")
    public ResponseEntity<Void> cancelDose(
            @Parameter(in = ParameterIn.PATH, description = "복약 스케줄 ID", required = true, example = "101")
            @PathVariable("schedule-id") Long scheduleId,
            @Parameter(in = ParameterIn.PATH, description = "복용 시각 ID", required = true, example = "2")
            @PathVariable("time-id") Long timeId,
            @Parameter(in = ParameterIn.PATH, description = "회차 날짜 (yyyy-MM-dd)", required = true, example = "2026-11-29")
            @PathVariable("date") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @AuthenticationPrincipal CustomUserDetails userDetails
    ) {
        Long memberId = getAuthenticatedMemberId(userDetails);
        medicationDoseCommandService.cancelDose(memberId, scheduleId, timeId, date);
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "복용 회차 일괄 기록 (전체 복약 완료)",
            description = "같은 날짜의 여러 회차를 TAKEN 으로 기록하고 그날의 회차 목록을 반환합니다. "
                    + "takenAt 이 PLANNED 면 각 회차의 예정 시각(아직 오지 않은 회차는 현재 시각), 생략하면 현재 시각으로 기록합니다. "
                    + "하나라도 실패하면 전체가 취소됩니다. 지급된 미션 보상은 rewards 에 담습니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "기록 성공",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = DailyDoseResponse.class))),
            @ApiResponse(responseCode = "400", description = "유효성 검증 실패, 기록할 수 없는 날짜", content = @Content),
            @ApiResponse(responseCode = "401", description = "인증 실패", content = @Content),
            @ApiResponse(responseCode = "403", description = "다른 회원의 스케줄 포함", content = @Content),
            @ApiResponse(responseCode = "404", description = "스케줄 또는 복용 시각 없음", content = @Content)
    })
    @PostMapping("/batch")
    public ResponseEntity<DailyDoseResponse> recordDosesBatch(
            @Valid @RequestBody DoseBatchRequest request,
            @AuthenticationPrincipal CustomUserDetails userDetails
    ) {
        Long memberId = getAuthenticatedMemberId(userDetails);
        return ResponseEntity.ok(medicationDoseCommandService.recordDosesBatch(memberId, request));
    }

    private Long getAuthenticatedMemberId(CustomUserDetails userDetails) {
        if (userDetails == null || userDetails.getMember() == null
                || userDetails.getMember().getMemberId() == null) {
            throw new CustomException(ErrorCode.UNAUTHORIZED);
        }
        return userDetails.getMember().getMemberId();
    }
}

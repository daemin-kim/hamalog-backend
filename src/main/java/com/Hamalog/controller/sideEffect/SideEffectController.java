package com.Hamalog.controller.sideEffect;

import com.Hamalog.config.ApiVersion;
import com.Hamalog.dto.sideEffect.request.CustomSideEffectCreateRequest;
import com.Hamalog.dto.sideEffect.request.SideEffectRecordRequest;
import com.Hamalog.dto.sideEffect.response.CustomSideEffectResponse;
import com.Hamalog.dto.sideEffect.response.RecentSideEffectResponse;
import com.Hamalog.dto.sideEffect.response.SideEffectCatalogResponse;
import com.Hamalog.dto.sideEffect.response.SideEffectRecordListResponse;
import com.Hamalog.dto.sideEffect.response.SideEffectRecordResponse;
import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.security.RequestedMemberIds;
import com.Hamalog.security.annotation.CurrentMemberId;
import com.Hamalog.security.annotation.RequireResourceOwnership;
import com.Hamalog.service.sideEffect.RecentSideEffectService;
import com.Hamalog.service.sideEffect.SideEffectCatalogService;
import com.Hamalog.service.sideEffect.SideEffectService;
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
import org.springframework.web.bind.annotation.*;

@Tag(name = "Side Effect API", description = "증상(부작용) 목록·직접 입력·최근 증상·기록 API")
@SecurityRequirement(name = "bearerAuth")
@RestController
@RequestMapping(ApiVersion.SIDE_EFFECT)
@RequiredArgsConstructor
public class SideEffectController {

    private final SideEffectService sideEffectService;
    private final SideEffectCatalogService sideEffectCatalogService;
    private final RecentSideEffectService recentSideEffectService;

    @Operation(summary = "증상 목록(카탈로그) 조회",
            description = "증상 선택 화면용 시스템 증상 19개를 그룹(탭) 순서대로, 그리고 내가 직접 추가한 증상을 함께 돌려줍니다. "
                    + "회원은 토큰으로 식별합니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "조회 성공",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = SideEffectCatalogResponse.class))),
            @ApiResponse(responseCode = "401", description = "인증 실패", content = @Content)
    })
    @GetMapping("/catalog")
    public ResponseEntity<SideEffectCatalogResponse> getCatalog(@CurrentMemberId Long memberId) {

        return ResponseEntity.ok(sideEffectCatalogService.getCatalog(memberId));
    }

    @Operation(summary = "직접 입력 증상 추가",
            description = "회원 소유의 사용자 정의(my) 증상을 만듭니다. 이름(공백·대소문자 무시)이 같은 시스템 증상이나 "
                    + "내 증상이 있으면 새로 만들지 않고 그 증상을 200 으로 돌려줍니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "새로 생성",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = CustomSideEffectResponse.class))),
            @ApiResponse(responseCode = "200", description = "같은 이름의 기존 증상 반환",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = CustomSideEffectResponse.class))),
            @ApiResponse(responseCode = "400", description = "이름이 비었거나 20자 초과", content = @Content),
            @ApiResponse(responseCode = "401", description = "인증 실패", content = @Content)
    })
    @PostMapping("/custom")
    public ResponseEntity<CustomSideEffectResponse> createCustomSideEffect(
            @Valid @RequestBody CustomSideEffectCreateRequest request,
            @CurrentMemberId Long memberId) {

        CustomSideEffectResponse response = sideEffectCatalogService.createCustomSideEffect(memberId, request);
        HttpStatus status = response.created() ? HttpStatus.CREATED : HttpStatus.OK;
        return ResponseEntity.status(status).body(response);
    }

    @Operation(summary = "최근 & MY 증상 조회",
            description = "오늘 포함 최근 14일 안에 기록했거나 직접 추가한 증상을 마지막 사용 시각 최신순으로 돌려줍니다. "
                    + "최근 목록에서 숨긴 증상은 숨긴 뒤 다시 기록하기 전까지 빠집니다. 회원은 토큰으로 식별합니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "조회 성공"),
            @ApiResponse(responseCode = "401", description = "인증 실패", content = @Content),
            @ApiResponse(responseCode = "403", description = "옛 userId 를 보냈는데 토큰 회원과 다름", content = @Content)
    })
    @GetMapping("/recent")
    public ResponseEntity<List<RecentSideEffectResponse>> getRecentSideEffects(
            @Parameter(in = ParameterIn.QUERY, deprecated = true,
                    description = "(옛 앱 호환, 보내지 마세요) 보내면 토큰 회원 ID 와 같아야 함 (다르면 403). 앱이 뺀 뒤 없앱니다.",
                    example = "1")
            @RequestParam(required = false) Long userId,
            @CurrentMemberId Long memberId) {

        RequestedMemberIds.requireSelfOrAbsent(userId, memberId);
        return ResponseEntity.ok(recentSideEffectService.getRecentSideEffects(memberId));
    }

    @Operation(summary = "최근 & MY 목록에서 증상 숨기기",
            description = "최근 목록에서만 빠지고 이미 저장된 기록은 그대로입니다. 숨긴 뒤 다시 기록하면 다시 나타납니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "숨김 성공"),
            @ApiResponse(responseCode = "401", description = "인증 실패", content = @Content),
            @ApiResponse(responseCode = "404", description = "증상이 없거나 다른 회원의 증상", content = @Content)
    })
    @DeleteMapping("/recent/{side-effect-id}")
    public ResponseEntity<Void> hideRecentSideEffect(
            @Parameter(description = "숨길 증상 ID", required = true, example = "9", in = ParameterIn.PATH)
            @PathVariable("side-effect-id") Long sideEffectId,
            @CurrentMemberId Long memberId) {

        recentSideEffectService.hideFromRecent(memberId, sideEffectId);
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "증상 기록 생성",
            description = "선택한 증상과 심각도(1 약함 · 2 불편함 · 3 심각함)를 기록합니다. "
                    + "회원은 토큰으로, 기록 시각은 서버 저장 시각으로 정합니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "기록 생성 성공",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = SideEffectRecordResponse.class))),
            @ApiResponse(responseCode = "400", description = "잘못된 요청 (빈 목록, 중복 증상, 심각도 범위 등)", content = @Content),
            @ApiResponse(responseCode = "401", description = "인증 실패", content = @Content),
            @ApiResponse(responseCode = "404", description = "증상이 없거나 다른 회원의 증상", content = @Content)
    })
    @PostMapping("/record")
    public ResponseEntity<SideEffectRecordResponse> createSideEffectRecord(
            @Valid @RequestBody SideEffectRecordRequest request,
            @CurrentMemberId Long memberId) {

        SideEffectRecordResponse response = sideEffectService.createSideEffectRecord(memberId, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @Operation(summary = "내 증상 기록 목록 조회",
            description = "로그인한 회원의 증상(부작용) 기록 목록을 최신순으로 페이징하여 조회합니다 (회원은 토큰으로 정함, "
                    + "POST /side-effect/record 와 같은 컬렉션). "
                    + "date(하루) 또는 from·to(기간, 최대 366일)를 주면 그 기간(04:00 ~ 다음날 04:00 기준) 기록만 돌려줍니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "증상 기록 목록 조회 성공",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = SideEffectRecordListResponse.class))),
            @ApiResponse(responseCode = "400",
                    description = "date 와 from·to 를 함께 보냄, from·to 중 하나만 보냄, from > to, 366일 초과 (INVALID_QUERY_RANGE)"),
            @ApiResponse(responseCode = "401", description = "인증 실패")
    })
    @GetMapping("/record")
    public ResponseEntity<SideEffectRecordListResponse> getMySideEffectRecords(
            @CurrentMemberId Long memberId,
            @Parameter(description = "페이지 번호 (0부터 시작)", example = "0")
            @RequestParam(defaultValue = "0") int page,
            @Parameter(description = "페이지 크기 (최대 100)", example = "20")
            @RequestParam(defaultValue = "20") int size,
            @Parameter(description = "(선택) 이 날짜(04:00 기준) 기록만 (yyyy-MM-dd)", example = "2026-11-29")
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @Parameter(description = "(선택) 기간 시작 날짜, to 와 함께 (yyyy-MM-dd)", example = "2026-11-23")
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @Parameter(description = "(선택) 기간 끝 날짜, from 과 함께 (yyyy-MM-dd)", example = "2026-11-29")
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {

        return ResponseEntity.ok(sideEffectService.getSideEffectRecords(
                memberId, page, size, SideEffectService.listRangeOf(date, from, to)));
    }

    @Operation(summary = "[옛 경로] 부작용 기록 목록 조회", deprecated = true,
            description = "GET /side-effect/record 로 옮겨 주세요 (회원 ID 없이 토큰으로, 쿼리는 같음). "
                    + "응답·소유권 검사는 그대로이며 앱이 옮긴 뒤 없앱니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "부작용 기록 목록 조회 성공",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = SideEffectRecordListResponse.class))),
            @ApiResponse(responseCode = "400",
                    description = "date 와 from·to 를 함께 보냄, from·to 중 하나만 보냄, from > to, 366일 초과 (INVALID_QUERY_RANGE)"),
            @ApiResponse(responseCode = "401", description = "인증 실패"),
            @ApiResponse(responseCode = "403", description = "다른 회원의 ID"),
            @ApiResponse(responseCode = "404", description = "사용자를 찾을 수 없음")
    })
    @Deprecated(since = "2026-11", forRemoval = true)
    @GetMapping("/list/{member-id}")
    @RequireResourceOwnership(
        resourceType = RequireResourceOwnership.ResourceType.MEMBER,
        paramName = "member-id",
        strategy = RequireResourceOwnership.OwnershipStrategy.DIRECT
    )
    public ResponseEntity<SideEffectRecordListResponse> getSideEffectRecordsByMemberPath(
            @Parameter(description = "회원 ID (로그인한 회원과 같아야 함)", required = true, example = "1", in = ParameterIn.PATH)
            @PathVariable("member-id") Long memberId,
            @Parameter(description = "페이지 번호 (0부터 시작)", example = "0")
            @RequestParam(defaultValue = "0") int page,
            @Parameter(description = "페이지 크기 (최대 100)", example = "20")
            @RequestParam(defaultValue = "20") int size,
            @Parameter(description = "(선택) 이 날짜(04:00 기준) 기록만 (yyyy-MM-dd)", example = "2026-11-29")
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @Parameter(description = "(선택) 기간 시작 날짜, to 와 함께 (yyyy-MM-dd)", example = "2026-11-23")
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @Parameter(description = "(선택) 기간 끝 날짜, from 과 함께 (yyyy-MM-dd)", example = "2026-11-29")
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {

        return ResponseEntity.ok(sideEffectService.getSideEffectRecords(
                memberId, page, size, SideEffectService.listRangeOf(date, from, to)));
    }

    @Operation(summary = "부작용 기록 상세 조회",
            description = "특정 부작용 기록의 상세 정보를 조회합니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "부작용 기록 조회 성공",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = SideEffectRecordResponse.class))),
            @ApiResponse(responseCode = "401", description = "인증 실패"),
            @ApiResponse(responseCode = "403", description = "권한 없음"),
            @ApiResponse(responseCode = "404", description = "부작용 기록을 찾을 수 없음")
    })
    @GetMapping("/{record-id}")
    public ResponseEntity<SideEffectRecordResponse> getSideEffectRecord(
            @Parameter(description = "부작용 기록 ID", required = true, example = "1", in = ParameterIn.PATH)
            @PathVariable("record-id") Long recordId,
            @CurrentMemberId Long memberId) {

        SideEffectRecordResponse response = sideEffectService.getSideEffectRecord(recordId);
        // 소유권 검증 - 남의 기록이면 403
        if (!memberId.equals(response.memberId())) {
            throw new CustomException(ErrorCode.FORBIDDEN);
        }
        return ResponseEntity.ok(response);
    }

    @Operation(summary = "부작용 기록 삭제",
            description = "특정 부작용 기록을 삭제합니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "부작용 기록 삭제 성공"),
            @ApiResponse(responseCode = "401", description = "인증 실패"),
            @ApiResponse(responseCode = "403", description = "권한 없음"),
            @ApiResponse(responseCode = "404", description = "부작용 기록을 찾을 수 없음")
    })
    @DeleteMapping("/{record-id}")
    public ResponseEntity<Void> deleteSideEffectRecord(
            @Parameter(description = "부작용 기록 ID", required = true, example = "1", in = ParameterIn.PATH)
            @PathVariable("record-id") Long recordId,
            @CurrentMemberId Long memberId) {

        sideEffectService.deleteSideEffectRecord(recordId, memberId);
        return ResponseEntity.noContent().build();
    }

}

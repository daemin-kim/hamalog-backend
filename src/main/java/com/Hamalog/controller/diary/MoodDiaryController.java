package com.Hamalog.controller.diary;

import com.Hamalog.config.ApiVersion;
import com.Hamalog.dto.diary.request.MoodDiaryCreateRequest;
import com.Hamalog.dto.diary.request.MoodDiaryUpdateRequest;
import com.Hamalog.dto.diary.response.MoodDiaryCalendarResponse;
import com.Hamalog.dto.diary.response.MoodDiaryListResponse;
import com.Hamalog.dto.diary.response.MoodDiaryResponse;
import com.Hamalog.dto.diary.response.MoodDiaryStatsResponse;
import com.Hamalog.security.RequestedMemberIds;
import com.Hamalog.security.annotation.CurrentMemberId;
import com.Hamalog.security.annotation.RequireResourceOwnership;
import com.Hamalog.service.diary.MoodDiaryService;
import com.Hamalog.service.diary.MoodDiaryStatsService;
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
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * 마음 일기 API. 회원은 토큰으로 정한다 ({@link CurrentMemberId}).
 *
 * <p>회원 ID 를 경로에 넣던 옛 경로({@code /list|date|stats|calendar/{member-id}})는 앱이 옮길 때까지 별칭으로 남긴다
 * (같은 동작·같은 소유권 검사, OpenAPI 에 deprecated). 날짜 하나 조회는 수면 기록({@code /sleep-record/date/{date}})과 같은
 * 모양 {@code /mood-diary/date/{diary-date}} 이고, 옛 {@code /date/{member-id}} 와는 경로 변수 모양(날짜 / 숫자)으로 갈린다.
 */
@Tag(name = "Mood Diary API", description = "마음 일기 관련 CRUD API")
@SecurityRequirement(name = "bearerAuth")
@RestController
@RequestMapping(ApiVersion.MOOD_DIARY)
@RequiredArgsConstructor
public class MoodDiaryController {

    private final MoodDiaryService moodDiaryService;
    private final MoodDiaryStatsService moodDiaryStatsService;

    @Operation(summary = "마음 일기 생성",
            description = "하루에 1번 작성 가능한 마음 일기를 로그인한 회원에게 생성합니다 (회원은 토큰으로 정함). "
                    + "템플릿 형식 또는 자유 형식 중 선택 가능합니다. "
                    + "오늘 날짜 일기면 '기분 기록' 미션 코인을 지급하고 rewards 에 담습니다. "
                    + "memberId 는 옛 앱 호환용으로 생략 가능 — 보내면 로그인한 회원과 같아야 하며(다르면 403) 무시됩니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "마음 일기 생성 성공",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = MoodDiaryResponse.class))),
            @ApiResponse(responseCode = "400", description = "잘못된 요청 (유효성 검증 실패)", content = @Content),
            @ApiResponse(responseCode = "401", description = "인증 실패", content = @Content),
            @ApiResponse(responseCode = "403", description = "memberId 가 로그인한 회원과 다름", content = @Content),
            @ApiResponse(responseCode = "404", description = "회원을 찾을 수 없음", content = @Content),
            @ApiResponse(responseCode = "409", description = "해당 날짜에 이미 일기가 존재함", content = @Content)
    })
    @PostMapping
    public ResponseEntity<MoodDiaryResponse> createMoodDiary(
            @Parameter(description = "마음 일기 생성 요청 데이터", required = true)
            @Valid @RequestBody MoodDiaryCreateRequest request,
            @CurrentMemberId Long memberId
    ) {
        RequestedMemberIds.requireSelfOrAbsent(request.memberId(), memberId);
        MoodDiaryResponse response = moodDiaryService.createMoodDiary(memberId, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @Operation(summary = "특정 마음 일기 조회",
            description = "마음 일기 ID로 특정 일기를 조회합니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "마음 일기 조회 성공",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = MoodDiaryResponse.class))),
            @ApiResponse(responseCode = "401", description = "인증 실패", content = @Content),
            @ApiResponse(responseCode = "403", description = "권한 없음 (다른 사용자의 일기)", content = @Content),
            @ApiResponse(responseCode = "404", description = "마음 일기를 찾을 수 없음", content = @Content)
    })
    @GetMapping("/{mood-diary-id}")
    @RequireResourceOwnership(
            resourceType = RequireResourceOwnership.ResourceType.MOOD_DIARY,
            paramName = "mood-diary-id"
    )
    public ResponseEntity<MoodDiaryResponse> getMoodDiary(
            @Parameter(description = "마음 일기 ID", required = true, example = "1", in = ParameterIn.PATH)
            @PathVariable("mood-diary-id") Long moodDiaryId,
            @CurrentMemberId Long memberId
    ) {
        MoodDiaryResponse response = moodDiaryService.getMoodDiary(moodDiaryId, memberId);
        return ResponseEntity.ok(response);
    }

    @Operation(summary = "내 마음 일기 목록 조회",
            description = "로그인한 회원의 마음 일기를 최신 순으로 페이징하여 조회합니다 (회원은 토큰으로 정함).")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "마음 일기 목록 조회 성공",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = MoodDiaryListResponse.class))),
            @ApiResponse(responseCode = "401", description = "인증 실패", content = @Content)
    })
    @GetMapping
    public ResponseEntity<MoodDiaryListResponse> getMyMoodDiaries(
            @CurrentMemberId Long memberId,
            @Parameter(description = "페이지 번호 (0부터 시작)", example = "0")
            @RequestParam(defaultValue = "0") int page,
            @Parameter(description = "페이지 크기 (최대 100)", example = "20")
            @RequestParam(defaultValue = "20") int size
    ) {
        return ResponseEntity.ok(moodDiaryService.getMoodDiariesByMember(memberId, page, size));
    }

    @Operation(summary = "[옛 경로] 회원의 모든 마음 일기 조회", deprecated = true,
            description = "GET /mood-diary 로 옮겨 주세요 (회원 ID 없이 토큰으로). 응답·소유권 검사는 그대로이며 앱이 옮긴 뒤 없앱니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "마음 일기 목록 조회 성공",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = MoodDiaryListResponse.class))),
            @ApiResponse(responseCode = "401", description = "인증 실패", content = @Content),
            @ApiResponse(responseCode = "403", description = "다른 회원의 ID", content = @Content)
    })
    @Deprecated(since = "2026-11", forRemoval = true)
    @GetMapping("/list/{member-id}")
    @RequireResourceOwnership(
            resourceType = RequireResourceOwnership.ResourceType.MOOD_DIARY_BY_MEMBER,
            paramName = "member-id",
            strategy = RequireResourceOwnership.OwnershipStrategy.DIRECT
    )
    public ResponseEntity<MoodDiaryListResponse> getMoodDiariesByMemberPath(
            @Parameter(description = "회원 ID (로그인한 회원과 같아야 함)", required = true, example = "1", in = ParameterIn.PATH)
            @PathVariable("member-id") Long memberId,
            @Parameter(description = "페이지 번호 (0부터 시작)", example = "0")
            @RequestParam(defaultValue = "0") int page,
            @Parameter(description = "페이지 크기 (최대 100)", example = "20")
            @RequestParam(defaultValue = "20") int size
    ) {
        return ResponseEntity.ok(moodDiaryService.getMoodDiariesByMember(memberId, page, size));
    }

    @Operation(summary = "날짜별 내 마음 일기 조회",
            description = "로그인한 회원이 그 날짜에 쓴 마음 일기를 조회합니다. 없으면 404 MOOD_DIARY_NOT_FOUND "
                    + "(수면 기록 GET /sleep-record/date/{date} 와 같은 모양).")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "마음 일기 조회 성공",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = MoodDiaryResponse.class))),
            @ApiResponse(responseCode = "400", description = "날짜 형식 오류 (yyyy-MM-dd)", content = @Content),
            @ApiResponse(responseCode = "401", description = "인증 실패", content = @Content),
            @ApiResponse(responseCode = "404", description = "그 날짜의 마음 일기가 없음", content = @Content)
    })
    @GetMapping("/date/{diary-date:\\d+-\\d+-\\d+}")
    public ResponseEntity<MoodDiaryResponse> getMyMoodDiaryByDate(
            @CurrentMemberId Long memberId,
            @Parameter(description = "일기 날짜 (yyyy-MM-dd)", required = true, example = "2026-11-29", in = ParameterIn.PATH)
            @PathVariable("diary-date") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate diaryDate
    ) {
        return ResponseEntity.ok(moodDiaryService.getMoodDiaryByDate(memberId, diaryDate));
    }

    @Operation(summary = "[옛 경로] 특정 날짜의 마음 일기 조회", deprecated = true,
            description = "GET /mood-diary/date/{diary-date} 로 옮겨 주세요 (회원 ID 없이 토큰으로, 날짜는 경로에). "
                    + "응답·소유권 검사는 그대로이며 앱이 옮긴 뒤 없앱니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "마음 일기 조회 성공",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = MoodDiaryResponse.class))),
            @ApiResponse(responseCode = "401", description = "인증 실패", content = @Content),
            @ApiResponse(responseCode = "403", description = "다른 회원의 ID", content = @Content),
            @ApiResponse(responseCode = "404", description = "해당 날짜의 마음 일기를 찾을 수 없음", content = @Content)
    })
    @Deprecated(since = "2026-11", forRemoval = true)
    @GetMapping("/date/{member-id:\\d+}")
    @RequireResourceOwnership(
            resourceType = RequireResourceOwnership.ResourceType.MOOD_DIARY_BY_MEMBER,
            paramName = "member-id",
            strategy = RequireResourceOwnership.OwnershipStrategy.DIRECT
    )
    public ResponseEntity<MoodDiaryResponse> getMoodDiaryByDateByMemberPath(
            @Parameter(description = "회원 ID (로그인한 회원과 같아야 함)", required = true, example = "1", in = ParameterIn.PATH)
            @PathVariable("member-id") Long memberId,
            @Parameter(description = "일기 날짜 (yyyy-MM-dd)", required = true, example = "2025-12-01")
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate diaryDate
    ) {
        return ResponseEntity.ok(moodDiaryService.getMoodDiaryByDate(memberId, diaryDate));
    }

    @Operation(summary = "마음 일기 수정",
            description = "특정 마음 일기의 내용을 수정합니다. 기분, 일기 형식 및 내용을 변경할 수 있습니다. 날짜는 변경할 수 없습니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "마음 일기 수정 성공",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = MoodDiaryResponse.class))),
            @ApiResponse(responseCode = "400", description = "잘못된 요청 (유효성 검증 실패)", content = @Content),
            @ApiResponse(responseCode = "401", description = "인증 실패", content = @Content),
            @ApiResponse(responseCode = "403", description = "권한 없음 (다른 사용자의 일기)", content = @Content),
            @ApiResponse(responseCode = "404", description = "마음 일기를 찾을 수 없음", content = @Content)
    })
    @PutMapping("/{mood-diary-id}")
    @RequireResourceOwnership(
            resourceType = RequireResourceOwnership.ResourceType.MOOD_DIARY,
            paramName = "mood-diary-id"
    )
    public ResponseEntity<MoodDiaryResponse> updateMoodDiary(
            @Parameter(description = "마음 일기 ID", required = true, example = "1", in = ParameterIn.PATH)
            @PathVariable("mood-diary-id") Long moodDiaryId,
            @Parameter(description = "마음 일기 수정 요청 데이터", required = true)
            @Valid @RequestBody MoodDiaryUpdateRequest request,
            @CurrentMemberId Long memberId
    ) {
        MoodDiaryResponse response = moodDiaryService.updateMoodDiary(moodDiaryId, memberId, request);
        return ResponseEntity.ok(response);
    }

    @Operation(summary = "마음 일기 삭제",
            description = "특정 마음 일기를 삭제합니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "마음 일기 삭제 성공", content = @Content),
            @ApiResponse(responseCode = "401", description = "인증 실패", content = @Content),
            @ApiResponse(responseCode = "403", description = "권한 없음 (다른 사용자의 일기)", content = @Content),
            @ApiResponse(responseCode = "404", description = "마음 일기를 찾을 수 없음", content = @Content)
    })
    @DeleteMapping("/{mood-diary-id}")
    @RequireResourceOwnership(
            resourceType = RequireResourceOwnership.ResourceType.MOOD_DIARY,
            paramName = "mood-diary-id"
    )
    public ResponseEntity<Void> deleteMoodDiary(
            @Parameter(description = "마음 일기 ID", required = true, example = "1", in = ParameterIn.PATH)
            @PathVariable("mood-diary-id") Long moodDiaryId,
            @CurrentMemberId Long memberId
    ) {
        moodDiaryService.deleteMoodDiary(moodDiaryId, memberId);
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "내 마음 일기 통계 조회",
            description = "로그인한 회원의 기간별 마음 일기 통계(기분 분포, 연속 작성일, 작성률 등)를 조회합니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "통계 조회 성공",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = MoodDiaryStatsResponse.class))),
            @ApiResponse(responseCode = "400", description = "기간 오류", content = @Content),
            @ApiResponse(responseCode = "401", description = "인증 실패", content = @Content)
    })
    @GetMapping("/stats")
    public ResponseEntity<MoodDiaryStatsResponse> getMyStats(
            @CurrentMemberId Long memberId,
            @Parameter(description = "시작 날짜 (yyyy-MM-dd)", required = true, example = "2026-11-01")
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @Parameter(description = "종료 날짜 (yyyy-MM-dd)", required = true, example = "2026-11-30")
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate
    ) {
        return ResponseEntity.ok(moodDiaryStatsService.getStats(memberId, startDate, endDate));
    }

    @Operation(summary = "[옛 경로] 마음 일기 통계 조회", deprecated = true,
            description = "GET /mood-diary/stats?startDate=&endDate= 로 옮겨 주세요 (회원 ID 없이 토큰으로). "
                    + "응답·소유권 검사는 그대로이며 앱이 옮긴 뒤 없앱니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "통계 조회 성공",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = MoodDiaryStatsResponse.class))),
            @ApiResponse(responseCode = "401", description = "인증 실패", content = @Content),
            @ApiResponse(responseCode = "403", description = "다른 회원의 ID", content = @Content)
    })
    @Deprecated(since = "2026-11", forRemoval = true)
    @GetMapping("/stats/{member-id}")
    @RequireResourceOwnership(
            resourceType = RequireResourceOwnership.ResourceType.MOOD_DIARY_BY_MEMBER,
            paramName = "member-id",
            strategy = RequireResourceOwnership.OwnershipStrategy.DIRECT
    )
    public ResponseEntity<MoodDiaryStatsResponse> getStatsByMemberPath(
            @Parameter(description = "회원 ID (로그인한 회원과 같아야 함)", required = true, example = "1", in = ParameterIn.PATH)
            @PathVariable("member-id") Long memberId,
            @Parameter(description = "시작 날짜 (yyyy-MM-dd)", required = true, example = "2025-12-01")
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @Parameter(description = "종료 날짜 (yyyy-MM-dd)", required = true, example = "2025-12-31")
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate
    ) {
        return ResponseEntity.ok(moodDiaryStatsService.getStats(memberId, startDate, endDate));
    }

    @Operation(summary = "내 마음 일기 캘린더 조회",
            description = "로그인한 회원의 월별 마음 일기 캘린더(날짜별 작성 여부와 기분 유형)를 조회합니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "캘린더 조회 성공",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = MoodDiaryCalendarResponse.class))),
            @ApiResponse(responseCode = "400", description = "년·월 오류", content = @Content),
            @ApiResponse(responseCode = "401", description = "인증 실패", content = @Content)
    })
    @GetMapping("/calendar")
    public ResponseEntity<MoodDiaryCalendarResponse> getMyCalendar(
            @CurrentMemberId Long memberId,
            @Parameter(description = "조회 년도", required = true, example = "2026")
            @RequestParam int year,
            @Parameter(description = "조회 월 (1-12)", required = true, example = "11")
            @RequestParam int month
    ) {
        return ResponseEntity.ok(moodDiaryStatsService.getCalendar(memberId, year, month));
    }

    @Operation(summary = "[옛 경로] 마음 일기 캘린더 조회", deprecated = true,
            description = "GET /mood-diary/calendar?year=&month= 로 옮겨 주세요 (회원 ID 없이 토큰으로). "
                    + "응답·소유권 검사는 그대로이며 앱이 옮긴 뒤 없앱니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "캘린더 조회 성공",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = MoodDiaryCalendarResponse.class))),
            @ApiResponse(responseCode = "401", description = "인증 실패", content = @Content),
            @ApiResponse(responseCode = "403", description = "다른 회원의 ID", content = @Content)
    })
    @Deprecated(since = "2026-11", forRemoval = true)
    @GetMapping("/calendar/{member-id}")
    @RequireResourceOwnership(
            resourceType = RequireResourceOwnership.ResourceType.MOOD_DIARY_BY_MEMBER,
            paramName = "member-id",
            strategy = RequireResourceOwnership.OwnershipStrategy.DIRECT
    )
    public ResponseEntity<MoodDiaryCalendarResponse> getCalendarByMemberPath(
            @Parameter(description = "회원 ID (로그인한 회원과 같아야 함)", required = true, example = "1", in = ParameterIn.PATH)
            @PathVariable("member-id") Long memberId,
            @Parameter(description = "조회 년도", required = true, example = "2025")
            @RequestParam int year,
            @Parameter(description = "조회 월 (1-12)", required = true, example = "12")
            @RequestParam int month
    ) {
        return ResponseEntity.ok(moodDiaryStatsService.getCalendar(memberId, year, month));
    }
}

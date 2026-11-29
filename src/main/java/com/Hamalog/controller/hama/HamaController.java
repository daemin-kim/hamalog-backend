package com.Hamalog.controller.hama;

import com.Hamalog.config.ApiVersion;
import com.Hamalog.domain.hama.AvatarSlot;
import com.Hamalog.dto.hama.request.HamaAvatarUpdateRequest;
import com.Hamalog.dto.hama.request.HamaPurchaseRequest;
import com.Hamalog.dto.hama.response.AttendanceResponse;
import com.Hamalog.dto.hama.response.AvatarItemResponse;
import com.Hamalog.dto.hama.response.CoinHistoryResponse;
import com.Hamalog.dto.hama.response.HamaAvatarResponse;
import com.Hamalog.dto.hama.response.HamaPurchaseResponse;
import com.Hamalog.dto.hama.response.HamaResponse;
import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.security.CustomUserDetails;
import com.Hamalog.service.hama.HamaAvatarService;
import com.Hamalog.service.hama.HamaPurchaseService;
import com.Hamalog.service.hama.HamaQueryService;
import com.Hamalog.service.hama.HamaWalletService;
import com.Hamalog.service.hama.MissionRewardService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

/**
 * 하마씨 꾸미기 · 코인 · 미션 Controller
 *
 * 회원은 JWT 인증 정보에서 가져온다 (경로에 회원 ID 없음). 코인·미션·구매 판단은 모두 서버가 한다.
 * 미션 기준 날짜는 04:00 에 바뀌는 논리적 날짜, 하루 최대 20코인, 코인은 현금 가치가 없다.
 */
@Tag(name = "Hama API", description = "하마씨 꾸미기 · 코인 · 미션 API")
@RestController
@RequestMapping(ApiVersion.HAMA)
@RequiredArgsConstructor
public class HamaController {

    static final String IDEMPOTENCY_KEY_HEADER = "Idempotency-Key";

    private final HamaQueryService hamaQueryService;
    private final MissionRewardService missionRewardService;
    private final HamaWalletService hamaWalletService;
    private final HamaAvatarService hamaAvatarService;
    private final HamaPurchaseService hamaPurchaseService;

    @Operation(summary = "하마씨 화면 조회",
            description = "잔액, 착용 아이템(슬롯 4개), 오늘의 미션 상태를 한 번에 반환합니다. "
                    + "오늘 예정 복약이 없으면 '오늘 약 기록' 미션은 빠집니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "조회 성공",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = HamaResponse.class))),
            @ApiResponse(responseCode = "401", description = "인증 실패", content = @Content)
    })
    @GetMapping
    public ResponseEntity<HamaResponse> getHama(@AuthenticationPrincipal CustomUserDetails userDetails) {
        return ResponseEntity.ok(hamaQueryService.getHama(getAuthenticatedMemberId(userDetails)));
    }

    @Operation(summary = "출석 (멱등)",
            description = "앱이 포그라운드에 들어올 때 호출합니다. 그날 첫 호출이면 출석 코인을 지급하고, "
                    + "이미 출석했으면 awarded=false 로 200 을 반환합니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "출석 처리 (지급 여부는 awarded)",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = AttendanceResponse.class))),
            @ApiResponse(responseCode = "401", description = "인증 실패", content = @Content)
    })
    @PostMapping("/attendance")
    public ResponseEntity<AttendanceResponse> attend(@AuthenticationPrincipal CustomUserDetails userDetails) {
        return ResponseEntity.ok(missionRewardService.attend(getAuthenticatedMemberId(userDetails)));
    }

    @Operation(summary = "하마씨 화면 봄 표시",
            description = "하마씨 화면을 열었을 때 호출합니다. 이후 GET /hama 의 hasUnseenReward 는 "
                    + "새 보상이 지급될 때까지 false 입니다 (홈 아이콘 점 배지).")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "기록 성공", content = @Content),
            @ApiResponse(responseCode = "401", description = "인증 실패", content = @Content)
    })
    @PostMapping("/seen")
    public ResponseEntity<Void> markSeen(@AuthenticationPrincipal CustomUserDetails userDetails) {
        hamaWalletService.markSeen(getAuthenticatedMemberId(userDetails));
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "코인 내역 조회",
            description = "적립·사용 내역을 최신순으로 반환합니다. 다음 페이지는 응답의 nextCursor 를 cursor 로 보냅니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "조회 성공",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = CoinHistoryResponse.class))),
            @ApiResponse(responseCode = "400", description = "잘못된 파라미터", content = @Content),
            @ApiResponse(responseCode = "401", description = "인증 실패", content = @Content)
    })
    @GetMapping("/coins")
    public ResponseEntity<CoinHistoryResponse> getCoinHistory(
            @Parameter(description = "이전 페이지의 nextCursor (첫 페이지는 생략)", example = "12")
            @RequestParam(required = false) Long cursor,
            @Parameter(description = "페이지 크기 (기본 30, 최대 100)", example = "30")
            @RequestParam(required = false) Integer size,
            @AuthenticationPrincipal CustomUserDetails userDetails
    ) {
        Long memberId = getAuthenticatedMemberId(userDetails);
        return ResponseEntity.ok(hamaQueryService.getCoinHistory(memberId, cursor, size));
    }

    @Operation(summary = "상점 아이템 목록",
            description = "판매 중인 아이템을 슬롯(옷 → 액세서리 → 얼굴 → 배경) → 슬롯 안 순서로 반환합니다. "
                    + "기본 아이템은 모든 회원이 보유합니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "조회 성공",
                    content = @Content(mediaType = "application/json",
                            array = @ArraySchema(schema = @Schema(implementation = AvatarItemResponse.class)))),
            @ApiResponse(responseCode = "400", description = "알 수 없는 슬롯", content = @Content),
            @ApiResponse(responseCode = "401", description = "인증 실패", content = @Content)
    })
    @GetMapping("/items")
    public ResponseEntity<List<AvatarItemResponse>> getItems(
            @Parameter(description = "슬롯 필터 (CLOTHES, ACCESSORY, FACE, BACKGROUND, 생략 시 전체)", example = "CLOTHES")
            @RequestParam(required = false) AvatarSlot slot,
            @AuthenticationPrincipal CustomUserDetails userDetails
    ) {
        Long memberId = getAuthenticatedMemberId(userDetails);
        return ResponseEntity.ok(hamaQueryService.getItems(memberId, slot));
    }

    @Operation(summary = "착용 저장",
            description = "보유한 아이템만 착용할 수 있습니다. 보낸 슬롯만 바뀌고 나머지 슬롯은 그대로입니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "저장 성공",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = HamaAvatarResponse.class))),
            @ApiResponse(responseCode = "400", description = "유효성 실패, 다른 슬롯의 아이템(ITEM_SLOT_MISMATCH)",
                    content = @Content),
            @ApiResponse(responseCode = "401", description = "인증 실패", content = @Content),
            @ApiResponse(responseCode = "404", description = "아이템 없음 (AVATAR_ITEM_NOT_FOUND)", content = @Content),
            @ApiResponse(responseCode = "409", description = "보유하지 않은 아이템 (ITEM_NOT_OWNED)", content = @Content)
    })
    @PutMapping("/avatar")
    public ResponseEntity<HamaAvatarResponse> updateAvatar(
            @Valid @RequestBody HamaAvatarUpdateRequest request,
            @AuthenticationPrincipal CustomUserDetails userDetails
    ) {
        Long memberId = getAuthenticatedMemberId(userDetails);
        return ResponseEntity.ok(hamaAvatarService.updateAvatar(memberId, request));
    }

    @Operation(summary = "아이템 구매 (+ 착용)",
            description = "코인 차감 · 아이템 지급 · 착용을 한 번에 처리합니다. Idempotency-Key 헤더가 필수이며, "
                    + "같은 키로 다시 보내면 결제하지 않고 첫 결과를 반환합니다. 이미 보유한 아이템은 결제하지 않습니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "구매 성공 (또는 같은 키 재요청)",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = HamaPurchaseResponse.class))),
            @ApiResponse(responseCode = "400", description = "Idempotency-Key 누락·형식 오류(IDEMPOTENCY_KEY_REQUIRED), "
                    + "유효성 실패, 다른 슬롯의 아이템(ITEM_SLOT_MISMATCH)", content = @Content),
            @ApiResponse(responseCode = "401", description = "인증 실패", content = @Content),
            @ApiResponse(responseCode = "404", description = "아이템 없음 (AVATAR_ITEM_NOT_FOUND)", content = @Content),
            @ApiResponse(responseCode = "409", description = "코인 부족(INSUFFICIENT_COINS, details.shortfall), "
                    + "착용할 아이템 미보유(ITEM_NOT_OWNED)", content = @Content)
    })
    @PostMapping("/purchase")
    public ResponseEntity<HamaPurchaseResponse> purchase(
            @Parameter(in = ParameterIn.HEADER, name = IDEMPOTENCY_KEY_HEADER, required = true,
                    description = "요청마다 새로 만든 고유 키 (UUID 권장, 1~100자 영문·숫자·-·_·.·:). 재시도에는 같은 키",
                    example = "8f14e45f-ceea-467f-a0e6-1c2d3e4f5a6b")
            @RequestHeader(value = IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody HamaPurchaseRequest request,
            @AuthenticationPrincipal CustomUserDetails userDetails
    ) {
        Long memberId = getAuthenticatedMemberId(userDetails);
        return ResponseEntity.ok(hamaPurchaseService.purchase(memberId, idempotencyKey, request));
    }

    private Long getAuthenticatedMemberId(CustomUserDetails userDetails) {
        if (userDetails == null || userDetails.getMember() == null
                || userDetails.getMember().getMemberId() == null) {
            throw new CustomException(ErrorCode.UNAUTHORIZED);
        }
        return userDetails.getMember().getMemberId();
    }
}

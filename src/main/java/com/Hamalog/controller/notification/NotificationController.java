package com.Hamalog.controller.notification;

import com.Hamalog.config.ApiVersion;
import com.Hamalog.dto.notification.request.NotificationSettingsUpdateRequest;
import com.Hamalog.dto.notification.response.NotificationSettingsResponse;
import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.security.CustomUserDetails;
import com.Hamalog.service.notification.NotificationSettingsService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

/**
 * 알림 설정 Controller
 * 알림은 앱이 기기 로컬 알림으로 보내고, 서버는 기기 간 동기화를 위해 설정 값만 저장한다.
 */
@Tag(name = "Notification API", description = "알림 설정 API (발송은 기기 로컬 알림, 서버는 설정 동기화만)")
@SecurityRequirement(name = "bearerAuth")
@RestController
@RequestMapping(ApiVersion.NOTIFICATION)
@RequiredArgsConstructor
public class NotificationController {

    private final NotificationSettingsService notificationSettingsService;

    // ============= 알림 설정 API =============

    @Operation(summary = "알림 설정 조회",
            description = "현재 사용자의 알림 설정을 조회합니다. 설정이 없으면 기본값(복용 시간 알림·리마인드 켬, 약 이름 숨김, "
                    + "일기 21:00·증상 20:00·수면 09:00 알림 끔)으로 생성됩니다. 앱은 이 값으로 기기 로컬 알림을 예약합니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "조회 성공",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = NotificationSettingsResponse.class))),
            @ApiResponse(responseCode = "401", description = "인증 실패", content = @Content)
    })
    @GetMapping("/settings")
    public ResponseEntity<NotificationSettingsResponse> getNotificationSettings(
            @AuthenticationPrincipal CustomUserDetails userDetails
    ) {
        Long memberId = getAuthenticatedMemberId(userDetails);
        NotificationSettingsResponse response = notificationSettingsService.getSettings(memberId);
        return ResponseEntity.ok(response);
    }

    @Operation(summary = "알림 설정 수정",
            description = "알림 설정을 수정합니다. 수정하지 않을 필드는 생략(null)합니다. 시각은 HH:mm. "
                    + "알림을 꺼도 시각은 유지됩니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "수정 성공",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = NotificationSettingsResponse.class))),
            @ApiResponse(responseCode = "400", description = "잘못된 요청 (시각 형식 오류 등)", content = @Content),
            @ApiResponse(responseCode = "401", description = "인증 실패", content = @Content),
            @ApiResponse(responseCode = "409", description = "다른 기기에서 동시에 수정됨 (OPTIMISTIC_LOCK_FAILED) — 다시 조회 후 재시도",
                    content = @Content)
    })
    @PutMapping("/settings")
    public ResponseEntity<NotificationSettingsResponse> updateNotificationSettings(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @Valid @RequestBody NotificationSettingsUpdateRequest request
    ) {
        Long memberId = getAuthenticatedMemberId(userDetails);
        NotificationSettingsResponse response = notificationSettingsService.updateSettings(memberId, request);
        return ResponseEntity.ok(response);
    }

    // ============= 헬퍼 메서드 =============

    private Long getAuthenticatedMemberId(CustomUserDetails userDetails) {
        if (userDetails == null) {
            throw new CustomException(ErrorCode.UNAUTHORIZED);
        }
        return userDetails.getMember().getMemberId();
    }
}

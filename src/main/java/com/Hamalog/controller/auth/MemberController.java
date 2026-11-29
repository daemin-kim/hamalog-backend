package com.Hamalog.controller.auth;

import com.Hamalog.config.ApiVersion;
import com.Hamalog.dto.auth.request.ConsentUpdateRequest;
import com.Hamalog.dto.auth.request.PasswordChangeRequest;
import com.Hamalog.dto.auth.request.ProfileUpdateRequest;
import com.Hamalog.dto.auth.request.TermsAgreementRequest;
import com.Hamalog.dto.auth.response.MemberConsentResponse;
import com.Hamalog.dto.auth.response.MemberProfileResponse;
import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.security.CustomUserDetails;
import com.Hamalog.service.auth.MemberConsentService;
import com.Hamalog.service.auth.MemberProfileService;
import com.Hamalog.service.i18n.MessageService;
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

@Tag(name = "Member Profile API", description = "회원 프로필·약관 동의 관련 API")
@SecurityRequirement(name = "bearerAuth")
@RestController
@RequestMapping(ApiVersion.MEMBER)
@RequiredArgsConstructor
public class MemberController {

    private final MemberProfileService memberProfileService;
    private final MemberConsentService memberConsentService;
    private final MessageService messageService;

    @Operation(summary = "내 프로필 조회",
            description = "현재 로그인한 사용자의 프로필 정보를 조회합니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "프로필 조회 성공",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = MemberProfileResponse.class))),
            @ApiResponse(responseCode = "401", description = "인증 실패", content = @Content),
            @ApiResponse(responseCode = "404", description = "회원을 찾을 수 없음", content = @Content)
    })
    @GetMapping("/profile")
    public ResponseEntity<MemberProfileResponse> getMyProfile(
            @AuthenticationPrincipal CustomUserDetails userDetails
    ) {
        Long memberId = getAuthenticatedMemberId(userDetails);
        MemberProfileResponse response = memberProfileService.getProfile(memberId);
        return ResponseEntity.ok(response);
    }

    @Operation(summary = "프로필 수정",
            description = "현재 로그인한 사용자의 프로필 정보를 수정합니다. 수정하지 않을 필드는 null로 전송합니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "프로필 수정 성공",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = MemberProfileResponse.class))),
            @ApiResponse(responseCode = "400", description = "잘못된 요청 (유효성 검증 실패)", content = @Content),
            @ApiResponse(responseCode = "401", description = "인증 실패", content = @Content),
            @ApiResponse(responseCode = "404", description = "회원을 찾을 수 없음", content = @Content)
    })
    @PutMapping("/profile")
    public ResponseEntity<MemberProfileResponse> updateProfile(
            @Valid @RequestBody ProfileUpdateRequest request,
            @AuthenticationPrincipal CustomUserDetails userDetails
    ) {
        Long memberId = getAuthenticatedMemberId(userDetails);
        MemberProfileResponse response = memberProfileService.updateProfile(memberId, request);
        return ResponseEntity.ok(response);
    }

    @Operation(summary = "비밀번호 변경",
            description = "현재 로그인한 사용자의 비밀번호를 변경합니다. 현재 비밀번호 확인이 필요합니다. "
                    + "바꾸면 이 기기만 남기고 다른 기기의 세션은 모두 끝납니다 (그 기기들은 다음 요청부터 401).")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "비밀번호 변경 성공"),
            @ApiResponse(responseCode = "400", description = "잘못된 요청 (현재 비밀번호 불일치, 비밀번호 확인 불일치 등)", content = @Content),
            @ApiResponse(responseCode = "401", description = "인증 실패", content = @Content),
            @ApiResponse(responseCode = "404", description = "회원을 찾을 수 없음", content = @Content)
    })
    @PutMapping("/password")
    public ResponseEntity<String> changePassword(
            @Valid @RequestBody PasswordChangeRequest request,
            @AuthenticationPrincipal CustomUserDetails userDetails
    ) {
        Long memberId = getAuthenticatedMemberId(userDetails);
        memberProfileService.changePassword(memberId, userDetails.getSessionId(), request);
        return ResponseEntity.ok(messageService.getMessage("auth.password.change.success"));
    }

    @Operation(summary = "약관 동의",
            description = "필수 약관 3개(모두 true)와 선택 동의를 기록합니다. 카카오 가입 직후, 약관 개정 후 재동의에 사용합니다. "
                    + "optional 을 생략하면 기존 선택 동의를 유지합니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "동의 기록 성공",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = MemberConsentResponse.class))),
            @ApiResponse(responseCode = "400",
                    description = "필수 약관 미동의(violations) · TERMS_VERSION_MISMATCH(서버 약관 버전과 다름)", content = @Content),
            @ApiResponse(responseCode = "401", description = "인증 실패", content = @Content)
    })
    @PostMapping("/terms")
    public ResponseEntity<MemberConsentResponse> agreeTerms(
            @Valid @RequestBody TermsAgreementRequest request,
            @AuthenticationPrincipal CustomUserDetails userDetails
    ) {
        Long memberId = getAuthenticatedMemberId(userDetails);
        return ResponseEntity.ok(memberConsentService.agreeTerms(memberId, request));
    }

    @Operation(summary = "선택 동의 변경",
            description = "야간 알림·홍보/마케팅·마케팅 제3자 제공 동의를 켜거나 끕니다. 바꾸지 않을 항목은 생략(null)합니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "변경 성공",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = MemberConsentResponse.class))),
            @ApiResponse(responseCode = "400", description = "NO_CONSENT_UPDATE_DATA: 바꿀 항목 없음", content = @Content),
            @ApiResponse(responseCode = "401", description = "인증 실패", content = @Content),
            @ApiResponse(responseCode = "409", description = "TERMS_NOT_AGREED: 필수 약관에 아직 동의하지 않음", content = @Content)
    })
    @PutMapping("/consents")
    public ResponseEntity<MemberConsentResponse> updateConsents(
            @Valid @RequestBody ConsentUpdateRequest request,
            @AuthenticationPrincipal CustomUserDetails userDetails
    ) {
        Long memberId = getAuthenticatedMemberId(userDetails);
        return ResponseEntity.ok(memberConsentService.updateOptionalConsents(memberId, request));
    }

    private Long getAuthenticatedMemberId(CustomUserDetails userDetails) {
        if (userDetails == null || userDetails.getMember() == null
                || userDetails.getMember().getMemberId() == null) {
            throw new CustomException(ErrorCode.UNAUTHORIZED);
        }
        return userDetails.getMember().getMemberId();
    }
}

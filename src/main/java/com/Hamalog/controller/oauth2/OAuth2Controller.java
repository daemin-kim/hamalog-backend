package com.Hamalog.controller.oauth2;

import com.Hamalog.config.ApiVersion;
import com.Hamalog.dto.auth.request.AppleNotificationRequest;
import com.Hamalog.dto.auth.request.AppleTokenLoginRequest;
import com.Hamalog.dto.auth.request.GoogleTokenLoginRequest;
import com.Hamalog.dto.auth.request.KakaoTokenLoginRequest;
import com.Hamalog.dto.auth.response.LoginResponse;
import com.Hamalog.security.RefreshTokenCookies;
import com.Hamalog.service.auth.AppleNotificationService;
import com.Hamalog.service.auth.AppleOAuth2AuthService;
import com.Hamalog.service.auth.GoogleOAuth2AuthService;
import com.Hamalog.service.auth.KakaoOAuth2AuthService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 소셜 로그인 API (카카오·Apple)
 *
 * <p>모바일 앱은 네이티브 카카오 SDK 로 로그인한 뒤 받은 카카오 토큰을 {@code POST /oauth2/kakao/token} 으로,
 * iOS 의 Sign in with Apple 결과(identity token)를 {@code POST /oauth2/apple/token} 으로 보낸다.
 * 웹은 Spring Security oauth2Login 흐름({@code /oauth2/authorization/kakao} → {@code /login/oauth2/code/kakao})을 쓴다.
 *
 * <p>예전 RN 리다이렉트 흐름({@code GET /oauth2/auth/kakao}, {@code /oauth2/auth/kakao/callback} →
 * {@code hamalog-rn://auth?token=...})은 제거했다. JWT 를 URL 에 실어 로그·브라우저 기록에 남기고
 * RefreshToken 도 주지 않았으며, 이를 쓰는 클라이언트가 없었다.
 *
 * <p>웹 앱({@code X-Client: hamalog-app/… (Web)})이 토큰 로그인을 부르면 refresh token 은 본문(null) 대신 HttpOnly 쿠키
 * {@code hamalog_refresh} 로 준다 ({@link RefreshTokenCookies}, /auth/login 과 같다).
 */
@Tag(name = "OAuth2 Authentication API", description = "소셜 로그인 API (카카오·Apple)")
@RestController
@RequestMapping(ApiVersion.OAUTH2)
@RequiredArgsConstructor
public class OAuth2Controller {

    private final KakaoOAuth2AuthService kakaoOAuth2AuthService;
    private final AppleOAuth2AuthService appleOAuth2AuthService;
    private final AppleNotificationService appleNotificationService;
    private final GoogleOAuth2AuthService googleOAuth2AuthService;
    private final RefreshTokenCookies refreshTokenCookies;

    @Operation(
            summary = "카카오 앱 로그인 (토큰 교환)",
            description = "네이티브 카카오 SDK 로 받은 카카오 액세스 토큰을 하마로그 토큰으로 교환합니다. "
                    + "처음 로그인하는 카카오 사용자는 회원으로 자동 가입됩니다. 응답 형식은 /auth/login 과 같습니다 "
                    + "(웹 앱이면 refresh token 을 Set-Cookie: hamalog_refresh 로, 본문은 null)."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "로그인 성공",
                    headers = @Header(name = "Set-Cookie", description = "웹 앱만: hamalog_refresh (refresh token)"),
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = LoginResponse.class))),
            @ApiResponse(responseCode = "400", description = "kakaoAccessToken 누락",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(ref = "#/components/schemas/ErrorResponse"))),
            @ApiResponse(responseCode = "401", description = "KAKAO_TOKEN_INVALID: 만료·무효 토큰 또는 다른 카카오 앱의 토큰",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(ref = "#/components/schemas/ErrorResponse"))),
            @ApiResponse(responseCode = "502", description = "KAKAO_API_ERROR: 카카오 서버 오류",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(ref = "#/components/schemas/ErrorResponse"))),
            @ApiResponse(responseCode = "503", description = "KAKAO_LOGIN_NOT_CONFIGURED: 서버에 카카오 앱 ID 미설정",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(ref = "#/components/schemas/ErrorResponse")))
    })
    @PostMapping("/kakao/token")
    public ResponseEntity<LoginResponse> loginWithKakaoToken(@Valid @RequestBody KakaoTokenLoginRequest request,
                                                             HttpServletRequest httpRequest) {
        return refreshTokenCookies.loginResponse(httpRequest,
                kakaoOAuth2AuthService.loginWithKakaoAccessToken(request.kakaoAccessToken()));
    }

    @Operation(
            summary = "Apple로 로그인 (iOS, 토큰 교환)",
            description = "iOS Sign in with Apple 의 identity token 을 검증(Apple 공개키 서명, iss, aud=번들 ID, exp, nonce)하고 "
                    + "하마로그 토큰으로 교환합니다. 처음이면 회원으로 자동 가입됩니다. 이름·이메일은 Apple 이 첫 인증 때만 주므로 "
                    + "그때 저장하고 이후 요청의 fullName 은 무시합니다. 응답 형식은 /auth/login 과 같습니다 "
                    + "(웹 앱이면 refresh token 을 Set-Cookie: hamalog_refresh 로, 본문은 null)."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "로그인 성공",
                    headers = @Header(name = "Set-Cookie", description = "웹 앱만: hamalog_refresh (refresh token)"),
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = LoginResponse.class))),
            @ApiResponse(responseCode = "400", description = "identityToken 누락",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(ref = "#/components/schemas/ErrorResponse"))),
            @ApiResponse(responseCode = "401", description = "APPLE_TOKEN_INVALID: 서명·iss·aud·exp·nonce 검증 실패",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(ref = "#/components/schemas/ErrorResponse"))),
            @ApiResponse(responseCode = "502", description = "APPLE_API_ERROR: Apple 공개키 조회 실패",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(ref = "#/components/schemas/ErrorResponse"))),
            @ApiResponse(responseCode = "503", description = "APPLE_LOGIN_NOT_CONFIGURED: 서버에 번들 ID 미설정",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(ref = "#/components/schemas/ErrorResponse")))
    })
    @PostMapping("/apple/token")
    public ResponseEntity<LoginResponse> loginWithAppleToken(@Valid @RequestBody AppleTokenLoginRequest request,
                                                             HttpServletRequest httpRequest) {
        return refreshTokenCookies.loginResponse(httpRequest, appleOAuth2AuthService.login(request));
    }

    @Operation(
            summary = "Apple 서버 간 알림 수신",
            description = "Apple 이 보내는 이메일 전달 변경(email-disabled/email-enabled)·연결 해제(consent-revoked)·"
                    + "계정 삭제(account-delete) 알림. payload JWT 를 Apple 공개키로 검증합니다. "
                    + "Apple Developer 의 Sign in with Apple 설정에 이 주소를 등록합니다. 클라이언트 앱은 호출하지 않습니다."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "처리 완료 (모르는 sub·이벤트도 200)"),
            @ApiResponse(responseCode = "400", description = "APPLE_NOTIFICATION_INVALID: 서명·형식 검증 실패",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(ref = "#/components/schemas/ErrorResponse")))
    })
    @PostMapping("/apple/notifications")
    public ResponseEntity<Void> receiveAppleNotification(@Valid @RequestBody AppleNotificationRequest request) {
        appleNotificationService.handle(request.payload());
        return ResponseEntity.ok().build();
    }

    @Operation(
            summary = "Google 로그인 (ID 토큰 교환)",
            description = "클라이언트가 Google 에서 받은 ID 토큰(웹: Google Identity Services 응답의 credential)을 검증하고 "
                    + "(Google 공개키 서명, iss, aud ∈ 서버에 설정한 클라이언트 ID, exp·iat, email_verified) 하마로그 토큰으로 교환합니다. "
                    + "회원은 Google sub 로 식별하며 처음이면 자동 가입됩니다 (terms_consent_required=true). "
                    + "Google 이메일이 기존 이메일 가입 계정과 같아도 그 계정과 연결하지 않고 별도의 Google 계정이 됩니다. "
                    + "응답 형식은 /auth/login 과 같습니다 (웹 앱이면 refresh token 을 Set-Cookie: hamalog_refresh 로, 본문은 null)."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "로그인 성공",
                    headers = @Header(name = "Set-Cookie", description = "웹 앱만: hamalog_refresh (refresh token)"),
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = LoginResponse.class))),
            @ApiResponse(responseCode = "400", description = "idToken 누락·4096자 초과",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(ref = "#/components/schemas/ErrorResponse"))),
            @ApiResponse(responseCode = "401", description = "GOOGLE_TOKEN_INVALID: 서명·iss·aud·exp·iat·email_verified 검증 실패",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(ref = "#/components/schemas/ErrorResponse"))),
            @ApiResponse(responseCode = "403", description = "ACCOUNT_DELETION_SCHEDULED: 탈퇴 유예 중 (details.restoreToken)",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(ref = "#/components/schemas/ErrorResponse"))),
            @ApiResponse(responseCode = "409", description = "SOCIAL_ACCOUNT_CONFLICT: 같은 내부 ID 의 이어받을 수 없는 계정",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(ref = "#/components/schemas/ErrorResponse"))),
            @ApiResponse(responseCode = "502", description = "GOOGLE_API_ERROR: Google 공개키 조회 실패",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(ref = "#/components/schemas/ErrorResponse"))),
            @ApiResponse(responseCode = "503", description = "GOOGLE_LOGIN_NOT_CONFIGURED: 서버에 Google 클라이언트 ID 미설정",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(ref = "#/components/schemas/ErrorResponse")))
    })
    @PostMapping("/google/token")
    public ResponseEntity<LoginResponse> loginWithGoogleToken(@Valid @RequestBody GoogleTokenLoginRequest request,
                                                              HttpServletRequest httpRequest) {
        return refreshTokenCookies.loginResponse(httpRequest, googleOAuth2AuthService.login(request.idToken()));
    }
}

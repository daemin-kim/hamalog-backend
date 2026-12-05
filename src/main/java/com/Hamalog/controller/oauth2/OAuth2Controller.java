package com.Hamalog.controller.oauth2;

import com.Hamalog.config.ApiVersion;
import com.Hamalog.dto.auth.request.GoogleTokenLoginRequest;
import com.Hamalog.dto.auth.response.LoginResponse;
import com.Hamalog.security.RefreshTokenCookies;
import com.Hamalog.service.auth.GoogleOAuth2AuthService;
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
 * 소셜 로그인 API (Google)
 *
 * <p>클라이언트가 Google 에서 받은 ID 토큰을 {@code POST /oauth2/google/token} 으로 보내면 서버가 직접 검증하고 하마로그 토큰으로
 * 바꾼다. 웹 앱은 Google Identity Services(GIS) 버튼·One Tap 응답의 {@code credential} 을 보낸다. 서버는 리다이렉트 흐름을 쓰지 않는다.
 *
 * <p>카카오 로그인({@code /oauth2/kakao/token}, 웹 {@code /oauth2/authorization/kakao})과 Apple로 로그인({@code /oauth2/apple/token},
 * {@code /oauth2/apple/notifications})은 2026-12 소유자 결정으로 제거했다 (404). 남아 있는 KAKAO·APPLE 회원은 새로 로그인할 수 없다.
 *
 * <p>웹 앱({@code X-Client: hamalog-app/… (Web)})이면 refresh token 은 본문(null) 대신 HttpOnly 쿠키
 * {@code hamalog_refresh} 로 준다 ({@link RefreshTokenCookies}, /auth/login 과 같다).
 */
@Tag(name = "OAuth2 Authentication API", description = "소셜 로그인 API (Google)")
@RestController
@RequestMapping(ApiVersion.OAUTH2)
@RequiredArgsConstructor
public class OAuth2Controller {

    private final GoogleOAuth2AuthService googleOAuth2AuthService;
    private final RefreshTokenCookies refreshTokenCookies;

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

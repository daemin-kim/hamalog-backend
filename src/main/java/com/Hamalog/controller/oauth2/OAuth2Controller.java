package com.Hamalog.controller.oauth2;

import com.Hamalog.config.ApiVersion;
import com.Hamalog.dto.auth.request.KakaoTokenLoginRequest;
import com.Hamalog.dto.auth.response.LoginResponse;
import com.Hamalog.service.auth.KakaoOAuth2AuthService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 카카오 소셜 로그인 API
 *
 * <p>모바일 앱은 네이티브 카카오 SDK 로 로그인한 뒤 받은 카카오 토큰을 {@code POST /oauth2/kakao/token} 으로 보낸다.
 * 웹은 Spring Security oauth2Login 흐름({@code /oauth2/authorization/kakao} → {@code /login/oauth2/code/kakao})을 쓴다.
 *
 * <p>예전 RN 리다이렉트 흐름({@code GET /oauth2/auth/kakao}, {@code /oauth2/auth/kakao/callback} →
 * {@code hamalog-rn://auth?token=...})은 제거했다. JWT 를 URL 에 실어 로그·브라우저 기록에 남기고
 * RefreshToken 도 주지 않았으며, 이를 쓰는 클라이언트가 없었다.
 */
@Tag(name = "OAuth2 Authentication API", description = "카카오 소셜 로그인 API")
@RestController
@RequestMapping(ApiVersion.OAUTH2)
@RequiredArgsConstructor
public class OAuth2Controller {

    private final KakaoOAuth2AuthService kakaoOAuth2AuthService;

    @Operation(
            summary = "카카오 앱 로그인 (토큰 교환)",
            description = "네이티브 카카오 SDK 로 받은 카카오 액세스 토큰을 하마로그 토큰으로 교환합니다. "
                    + "처음 로그인하는 카카오 사용자는 회원으로 자동 가입됩니다. 응답 형식은 /auth/login 과 같습니다."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "로그인 성공",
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
    public ResponseEntity<LoginResponse> loginWithKakaoToken(@Valid @RequestBody KakaoTokenLoginRequest request) {
        return ResponseEntity.ok(kakaoOAuth2AuthService.loginWithKakaoAccessToken(request.kakaoAccessToken()));
    }
}

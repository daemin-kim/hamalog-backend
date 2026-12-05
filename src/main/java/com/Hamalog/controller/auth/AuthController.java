package com.Hamalog.controller.auth;

import com.Hamalog.config.ApiVersion;
import com.Hamalog.dto.auth.request.AccountRestoreRequest;
import com.Hamalog.dto.auth.request.EmailCheckRequest;
import com.Hamalog.dto.auth.request.LoginRequest;
import com.Hamalog.dto.auth.request.SignupRequest;
import com.Hamalog.dto.auth.request.TokenRefreshRequest;
import com.Hamalog.dto.auth.response.ActiveSessionsResponse;
import com.Hamalog.dto.auth.response.EmailCheckResponse;
import com.Hamalog.dto.auth.response.LoginHistoryListResponse;
import com.Hamalog.dto.auth.response.LoginResponse;
import com.Hamalog.dto.auth.response.TokenRefreshResponse;
import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.security.RefreshTokenCookies;
import com.Hamalog.security.annotation.CurrentMemberId;
import com.Hamalog.security.annotation.CurrentSessionId;
import com.Hamalog.security.jwt.BearerTokens;
import com.Hamalog.security.jwt.JwtTokenProvider;
import com.Hamalog.service.auth.AccountRestoreService;
import com.Hamalog.service.auth.AuthenticationService;
import com.Hamalog.service.auth.LoginHistoryService;
import com.Hamalog.service.auth.LoginSessionService;
import com.Hamalog.service.auth.MemberDeletionService;
import com.Hamalog.service.auth.MemberRegistrationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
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
import org.springframework.web.bind.annotation.*;

/**
 * 인증 API.
 *
 * <p>웹 앱({@code X-Client: hamalog-app/… (Web)})은 refresh token 을 본문 대신 HttpOnly 쿠키 {@code hamalog_refresh} 로
 * 주고받는다 — 쿠키 발급·읽기·지우기와 쿠키 요청의 교차 사이트 차단은 {@link RefreshTokenCookies}. 네이티브 앱은 예전과 같다.
 */
@Tag(name = "Authentication API", description = "인증 관련 API (회원가입, 로그인, 로그아웃, 토큰 갱신, 로그인 이력)")
@RestController
@RequestMapping(ApiVersion.AUTH)
@RequiredArgsConstructor
public class AuthController {

    private final MemberRegistrationService memberRegistrationService;
    private final AuthenticationService authenticationService;
    private final MemberDeletionService memberDeletionService;
    private final AccountRestoreService accountRestoreService;
    private final LoginHistoryService loginHistoryService;
    private final LoginSessionService loginSessionService;
    private final JwtTokenProvider jwtTokenProvider;
    private final RefreshTokenCookies refreshTokenCookies;

    private static final String WEB_COOKIE_NOTE = " 웹 앱(X-Client: hamalog-app/… (Web))이면 refresh token 을 본문(null) 대신 "
            + "Set-Cookie: hamalog_refresh (HttpOnly, Secure, SameSite=Strict, Path=/auth) 로 준다 — credentials: 'include' 로 호출.";

    @Operation(summary = "회원가입", description = "이메일 형식의 loginId와 비밀번호로 신규 회원을 등록합니다. "
            + "성공하면 204 (본문 없음, 2026-11 전에는 200 + 안내 문구) — 이어서 POST /auth/login 으로 로그인합니다.")
    @ApiResponses({
        @ApiResponse(responseCode = "204", description = "회원가입 성공 (본문 없음)", content = @Content),
        @ApiResponse(responseCode = "400", description = "잘못된 요청 (유효성 검증 실패)",
                content = @Content(mediaType = "application/json",
                        schema = @Schema(ref = "#/components/schemas/ValidationErrorResponse"))),
        @ApiResponse(responseCode = "409", description = "이미 존재하는 회원",
                content = @Content(mediaType = "application/json",
                        schema = @Schema(ref = "#/components/schemas/ErrorResponse")))
    })
    @PostMapping("/signup")
    public ResponseEntity<Void> signup(@Valid @RequestBody SignupRequest request) {
        memberRegistrationService.registerMember(request);
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "이메일 가입 여부 확인",
            description = "2단계 로그인(이메일 먼저 → 비밀번호) 화면용. 가입된 이메일이면 exists=true. "
                    + "/auth/signup 이 중복 이메일에 409 를 주므로 새로 드러나는 정보는 없고, /auth/login 과 같은 인증 레이트 리밋을 받는다.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "확인 성공",
                content = @Content(mediaType = "application/json",
                        schema = @Schema(implementation = EmailCheckResponse.class))),
        @ApiResponse(responseCode = "400", description = "이메일 형식 오류",
                content = @Content(mediaType = "application/json",
                        schema = @Schema(ref = "#/components/schemas/ErrorResponse"))),
        @ApiResponse(responseCode = "429", description = "요청 과다 (인증 레이트 리밋)", content = @Content)
    })
    @PostMapping("/check-email")
    public ResponseEntity<EmailCheckResponse> checkEmail(@Valid @RequestBody EmailCheckRequest request) {
        return ResponseEntity.ok(memberRegistrationService.checkLoginIdExists(request.loginId()));
    }

    @Operation(summary = "로그인", description = "이메일과 비밀번호로 로그인하여 JWT 토큰을 발급받습니다." + WEB_COOKIE_NOTE)
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "로그인 성공",
                headers = @Header(name = "Set-Cookie", description = "웹 앱만: hamalog_refresh (refresh token)"),
                content = @Content(mediaType = "application/json",
                        schema = @Schema(implementation = LoginResponse.class))),
        @ApiResponse(responseCode = "400", description = "잘못된 요청",
                content = @Content(mediaType = "application/json",
                        schema = @Schema(ref = "#/components/schemas/ErrorResponse"))),
        @ApiResponse(responseCode = "401", description = "인증 실패 (이메일 또는 비밀번호 불일치)",
                content = @Content(mediaType = "application/json",
                        schema = @Schema(ref = "#/components/schemas/ErrorResponse"))),
        @ApiResponse(responseCode = "403", description = "ACCOUNT_DELETION_SCHEDULED: 탈퇴 유예 중 — details 에 "
                + "deletionDueAt, restoreToken(5분·1회용), restoreTokenExpiresIn. POST /auth/account/restore 로 복구",
                content = @Content(mediaType = "application/json",
                        schema = @Schema(ref = "#/components/schemas/ErrorResponse")))
    })
    @PostMapping("/login")
    public ResponseEntity<LoginResponse> login(@Valid @RequestBody LoginRequest request, HttpServletRequest httpRequest) {
        LoginResponse loginResponse = authenticationService.authenticateAndGenerateToken(request.loginId(), request.password());
        return refreshTokenCookies.loginResponse(httpRequest, loginResponse);
    }

    @PostMapping("/refresh")
    @Operation(summary = "토큰 갱신", description = "RefreshToken을 사용하여 새로운 AccessToken을 발급받습니다 (로테이션). "
            + "네이티브 앱은 본문 refreshToken. 웹 앱은 본문 없이 credentials: 'include' + X-Client (Web) 로 보내면 쿠키 "
            + "hamalog_refresh 에서 읽고 새 쿠키를 다시 심는다 (본문 refresh_token 은 null).")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "토큰 갱신 성공",
                headers = @Header(name = "Set-Cookie", description = "웹 앱만: 새 hamalog_refresh"),
                content = @Content(mediaType = "application/json",
                        schema = @Schema(implementation = TokenRefreshResponse.class))),
        @ApiResponse(responseCode = "401", description = "INVALID_REFRESH_TOKEN·REFRESH_TOKEN_EXPIRED·REFRESH_TOKEN_REVOKED, "
                + "웹 앱인데 쿠키·본문 모두 없음 REFRESH_TOKEN_MISSING",
                content = @Content(mediaType = "application/json",
                        schema = @Schema(ref = "#/components/schemas/ErrorResponse"))),
        @ApiResponse(responseCode = "403", description = "REFRESH_COOKIE_REJECTED: 쿠키로 왔는데 X-Client (Web) 없음 또는 허용되지 않은 Origin",
                content = @Content(mediaType = "application/json",
                        schema = @Schema(ref = "#/components/schemas/ErrorResponse"))),
        @ApiResponse(responseCode = "400", description = "잘못된 요청 (네이티브: refreshToken 누락)",
                content = @Content(mediaType = "application/json",
                        schema = @Schema(ref = "#/components/schemas/ValidationErrorResponse")))
    })
    public ResponseEntity<TokenRefreshResponse> refreshToken(
            @RequestBody(required = false) TokenRefreshRequest request, HttpServletRequest httpRequest) {
        String refreshToken = refreshTokenCookies.requireForRefresh(httpRequest, request);
        TokenRefreshResponse response = authenticationService.refreshAccessToken(refreshToken);
        return refreshTokenCookies.refreshResponse(httpRequest, response);
    }

    @PostMapping("/logout")
    @Operation(summary = "로그아웃", description = "현재 로그인 세션을 끝냅니다. 이 세션의 refresh token 이 폐기되고 "
            + "access token 은 바로 401 이 됩니다. 다른 기기의 세션은 그대로입니다. 성공하면 204 (본문 없음). "
            + "웹 앱이면 refresh 쿠키도 지운다 (Set-Cookie: hamalog_refresh=; Max-Age=0).")
    @ApiResponses({
        @ApiResponse(responseCode = "204", description = "로그아웃 성공 (본문 없음)", content = @Content),
        @ApiResponse(responseCode = "401", description = "유효하지 않은 토큰",
                content = @Content(mediaType = "application/json",
                        schema = @Schema(ref = "#/components/schemas/ErrorResponse")))
    })
    public ResponseEntity<Void> logout(HttpServletRequest request) {
        String token = BearerTokens.resolve(request)
                .filter(jwtTokenProvider::validateToken)
                .orElseThrow(() -> new CustomException(ErrorCode.INVALID_TOKEN));

        authenticationService.logoutUser(token);
        return refreshTokenCookies.sessionEnded(request);
    }

    @PostMapping("/logout/refresh-token")
    @Operation(summary = "refresh token 으로 로그아웃",
            description = "access token 없이(만료됐어도) 본문의 refresh token 이 속한 로그인 세션을 끝냅니다. 그 세션의 "
                    + "refresh token 이 폐기되고 access token 은 바로 401 이 됩니다. 다른 기기의 세션은 그대로입니다. "
                    + "없는·이미 폐기된 토큰이어도 204 (토큰이 유효한지 알려 주지 않음). 앱 로그아웃은 이 API 를 쓰면 "
                    + "access token 만료 여부와 관계없이 서버 세션이 끝납니다. 인증 레이트 리밋(IP 당) 대상. "
                    + "웹 앱은 본문 없이 credentials: 'include' + X-Client (Web) 로 보내면 쿠키의 세션을 끝내고 쿠키를 지운다 "
                    + "(쿠키가 없어도 204).")
    @ApiResponses({
        @ApiResponse(responseCode = "204", description = "처리됨 (본문 없음). 웹 앱이면 Set-Cookie: hamalog_refresh=; Max-Age=0",
                content = @Content),
        @ApiResponse(responseCode = "400", description = "refreshToken 누락 (네이티브)",
                content = @Content(mediaType = "application/json",
                        schema = @Schema(ref = "#/components/schemas/ValidationErrorResponse"))),
        @ApiResponse(responseCode = "403", description = "REFRESH_COOKIE_REJECTED: 쿠키로 왔는데 X-Client (Web) 없음 또는 허용되지 않은 Origin",
                content = @Content(mediaType = "application/json",
                        schema = @Schema(ref = "#/components/schemas/ErrorResponse"))),
        @ApiResponse(responseCode = "429", description = "요청 과다 (인증 레이트 리밋)", content = @Content)
    })
    public ResponseEntity<Void> logoutByRefreshToken(
            @RequestBody(required = false) TokenRefreshRequest request, HttpServletRequest httpRequest) {
        refreshTokenCookies.resolveForLogout(httpRequest, request).ifPresent(authenticationService::logoutByRefreshToken);
        return refreshTokenCookies.sessionEnded(httpRequest);
    }

    @DeleteMapping("/account")
    @Operation(summary = "회원 탈퇴",
            description = "현재 로그인된 회원의 탈퇴를 예약합니다 (30일 뒤 모든 관련 데이터와 함께 최종 삭제, 접수 즉시 모든 기기 로그아웃). "
                    + "성공하면 204 (본문 없음). 웹 앱이면 refresh 쿠키도 지운다.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "204", description = "탈퇴 예약 성공 (본문 없음)", content = @Content),
            @ApiResponse(responseCode = "401", description = "인증되지 않은 사용자",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(ref = "#/components/schemas/ErrorResponse"))),
            @ApiResponse(responseCode = "404", description = "사용자를 찾을 수 없음",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(ref = "#/components/schemas/ErrorResponse")))
    })
    public ResponseEntity<Void> deleteAccount(@CurrentMemberId Long memberId, HttpServletRequest request) {
        memberDeletionService.deleteMember(memberId, BearerTokens.resolve(request).orElse(null));
        return refreshTokenCookies.sessionEnded(request);
    }

    @PostMapping("/account/restore")
    @Operation(summary = "탈퇴 취소 (계정 복구)",
            description = "탈퇴 유예 중인 회원이 로그인(이메일·카카오·Apple)하면 403 ACCOUNT_DELETION_SCHEDULED 와 함께 "
                    + "details.restoreToken(5분, 1회용)을 받는다. 그 토큰을 보내면 탈퇴 예약을 취소하고 로그인 응답(새 세션)을 준다. "
                    + "인증 헤더 없이 부른다." + WEB_COOKIE_NOTE)
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "복구 + 로그인 성공 (/auth/login 과 같은 응답)",
                headers = @Header(name = "Set-Cookie", description = "웹 앱만: hamalog_refresh (refresh token)"),
                content = @Content(mediaType = "application/json",
                        schema = @Schema(implementation = LoginResponse.class))),
        @ApiResponse(responseCode = "400", description = "restoreToken 누락",
                content = @Content(mediaType = "application/json",
                        schema = @Schema(ref = "#/components/schemas/ErrorResponse"))),
        @ApiResponse(responseCode = "401", description = "RESTORE_TOKEN_INVALID: 만료·이미 사용·위조된 토큰 → 다시 로그인",
                content = @Content(mediaType = "application/json",
                        schema = @Schema(ref = "#/components/schemas/ErrorResponse")))
    })
    public ResponseEntity<LoginResponse> restoreAccount(@Valid @RequestBody AccountRestoreRequest request,
                                                        HttpServletRequest httpRequest) {
        return refreshTokenCookies.loginResponse(httpRequest, accountRestoreService.restore(request.restoreToken()));
    }

    @GetMapping("/login-history")
    @Operation(summary = "로그인 기록 조회",
            description = "최근 90일(보관 기간) 로그인 성공·실패 기록을 최신순으로 조회합니다. "
                    + "recentFailedCount = 최근 7일 로그인 실패 횟수.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "조회 성공",
                content = @Content(mediaType = "application/json",
                        schema = @Schema(implementation = LoginHistoryListResponse.class))),
        @ApiResponse(responseCode = "401", description = "인증 실패",
                content = @Content(mediaType = "application/json",
                        schema = @Schema(ref = "#/components/schemas/ErrorResponse")))
    })
    public ResponseEntity<LoginHistoryListResponse> getLoginHistory(
            @Parameter(description = "페이지 번호 (0부터 시작)", example = "0")
            @RequestParam(defaultValue = "0") int page,
            @Parameter(description = "페이지 크기 (최대 100)", example = "20")
            @RequestParam(defaultValue = "20") int size,
            @CurrentMemberId Long memberId
    ) {
        LoginHistoryListResponse response = loginHistoryService.getLoginHistory(memberId, page, size);
        return ResponseEntity.ok(response);
    }

    @GetMapping("/sessions")
    @Operation(summary = "로그인한 기기(활성 세션) 조회",
            description = "아직 로그인된 세션 목록. 이 요청을 보낸 세션은 isCurrentSession=true 로 맨 위에 옵니다.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "조회 성공",
                content = @Content(mediaType = "application/json",
                        schema = @Schema(implementation = ActiveSessionsResponse.class))),
        @ApiResponse(responseCode = "401", description = "인증 실패",
                content = @Content(mediaType = "application/json",
                        schema = @Schema(ref = "#/components/schemas/ErrorResponse")))
    })
    public ResponseEntity<ActiveSessionsResponse> getActiveSessions(
            @CurrentMemberId Long memberId,
            @CurrentSessionId String sessionId
    ) {
        ActiveSessionsResponse response = loginSessionService.getActiveSessions(memberId, sessionId);
        return ResponseEntity.ok(response);
    }

    @DeleteMapping("/sessions/{session-id}")
    @Operation(summary = "세션 종료 (그 기기에서 로그아웃)",
            description = "내 세션 하나를 끝냅니다. 그 세션의 refresh token 이 폐기되고, 그 기기의 access token 은 "
                    + "다음 요청부터 401 이 됩니다. 이미 끝난 내 세션이면 그대로 204 (본문 없음). "
                    + "이 기기(현재 세션)를 끝내면 웹 앱의 refresh 쿠키도 지운다.")
    @ApiResponses({
        @ApiResponse(responseCode = "204", description = "세션 종료 성공 (본문 없음)", content = @Content),
        @ApiResponse(responseCode = "401", description = "인증 실패",
                content = @Content(mediaType = "application/json",
                        schema = @Schema(ref = "#/components/schemas/ErrorResponse"))),
        @ApiResponse(responseCode = "404", description = "SESSION_NOT_FOUND: 없는 세션 또는 다른 회원의 세션",
                content = @Content(mediaType = "application/json",
                        schema = @Schema(ref = "#/components/schemas/ErrorResponse")))
    })
    public ResponseEntity<Void> terminateSession(
            @Parameter(description = "종료할 세션 ID", required = true)
            @PathVariable("session-id") String sessionId,
            @CurrentMemberId Long memberId,
            @CurrentSessionId String currentSessionId,
            HttpServletRequest request
    ) {
        loginSessionService.endSession(memberId, sessionId);
        return sessionId.equals(currentSessionId)
                ? refreshTokenCookies.sessionEnded(request)
                : ResponseEntity.noContent().build();
    }

    @DeleteMapping("/sessions")
    @Operation(summary = "여러 세션 종료",
            description = "exceptCurrent=true 면 이 기기만 남기고 다른 기기에서 모두 로그아웃합니다. "
                    + "생략하거나 false 면 이 기기를 포함해 모든 기기에서 로그아웃합니다 (웹 앱이면 refresh 쿠키도 지운다). "
                    + "성공하면 204 (본문 없음).")
    @ApiResponses({
        @ApiResponse(responseCode = "204", description = "세션 종료 성공 (본문 없음)", content = @Content),
        @ApiResponse(responseCode = "401", description = "인증 실패",
                content = @Content(mediaType = "application/json",
                        schema = @Schema(ref = "#/components/schemas/ErrorResponse")))
    })
    public ResponseEntity<Void> terminateSessions(
            @Parameter(description = "true = 현재 세션 제외 (다른 기기에서 모두 로그아웃)", example = "true")
            @RequestParam(defaultValue = "false") boolean exceptCurrent,
            @CurrentMemberId Long memberId,
            @CurrentSessionId String currentSessionId,
            HttpServletRequest request
    ) {
        if (exceptCurrent) {
            loginSessionService.endOtherSessions(memberId, currentSessionId);
            return ResponseEntity.noContent().build();
        }
        loginSessionService.endAllSessions(memberId);
        return refreshTokenCookies.sessionEnded(request);
    }
}

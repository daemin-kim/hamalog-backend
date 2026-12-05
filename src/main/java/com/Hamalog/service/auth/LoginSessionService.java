package com.Hamalog.service.auth;

import com.Hamalog.domain.member.Member;
import com.Hamalog.domain.security.LoginHistory;
import com.Hamalog.domain.security.LoginHistory.LoginStatus;
import com.Hamalog.domain.security.RefreshToken;
import com.Hamalog.dto.auth.response.ActiveSessionsResponse;
import com.Hamalog.dto.auth.response.ActiveSessionsResponse.SessionInfo;
import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.exception.member.AccountDeletionScheduledException;
import com.Hamalog.repository.security.LoginHistoryRepository;
import com.Hamalog.security.DeviceNameParser;
import com.Hamalog.security.DeviceNameParser.DeviceInfo;
import com.Hamalog.security.LoginClient;
import com.Hamalog.security.jwt.RevokedSessionRegistry;
import com.Hamalog.service.security.RefreshTokenService;
import com.Hamalog.service.security.RefreshTokenService.IssuedRefreshToken;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 로그인 세션 서비스 (gaps G-I1·G-I2)
 *
 * <p>세션 = 로그인 한 번. 로그인할 때마다 세션 ID(sid)를 만들어
 * <ul>
 *   <li>login_history 의 성공 행({@code session_id}) — 세션 목록·종료 여부의 원본</li>
 *   <li>refresh token({@code session_id}) — 로테이션해도 같은 sid 가 이어진다</li>
 *   <li>access token 의 {@code sid} 클레임 — 필터가 {@link RevokedSessionRegistry} 로 종료 여부를 본다</li>
 * </ul>
 * 에 같이 남긴다. 세션을 끝내면 그 세션의 refresh token 을 폐기하고 sid 를 종료 목록에 올려
 * 이미 발급된 access token 도 다음 요청부터 401 이 된다.
 *
 * <p>잠금 순서: refresh_tokens → login_history (로테이션·종료 모두 같은 순서, 교착 방지).
 */
@Service
@Transactional(readOnly = true)
@Slf4j
public class LoginSessionService {

    private final LoginHistoryRepository loginHistoryRepository;
    private final RefreshTokenService refreshTokenService;
    private final RevokedSessionRegistry revokedSessionRegistry;
    private final RefreshRotationReplayCache replayCache;
    private final long accessTokenValidityMs;
    private final long reuseGraceSeconds;

    public LoginSessionService(
            LoginHistoryRepository loginHistoryRepository,
            RefreshTokenService refreshTokenService,
            RevokedSessionRegistry revokedSessionRegistry,
            RefreshRotationReplayCache replayCache,
            @Value("${jwt.expiry:3600000}") long accessTokenValidityMs,
            @Value("${hamalog.security.refresh-token.reuse-grace-seconds:10}") long reuseGraceSeconds) {
        this.loginHistoryRepository = loginHistoryRepository;
        this.refreshTokenService = refreshTokenService;
        this.revokedSessionRegistry = revokedSessionRegistry;
        this.replayCache = replayCache;
        this.accessTokenValidityMs = accessTokenValidityMs;
        this.reuseGraceSeconds = reuseGraceSeconds;
    }

    /** 새로 만든 세션. refreshToken 은 웹 쿠키 로그인처럼 발급하지 않으면 null */
    public record IssuedSession(String sessionId, IssuedRefreshToken refreshToken) {}

    /** 로테이션 결과 (같은 sid 의 새 refresh token) */
    public record RotatedSession(Member member, String sessionId, IssuedRefreshToken refreshToken) {}

    /**
     * 로그인 성공 → 세션 생성 (login_history 성공 행 + refresh token).
     *
     * @param issueRefreshToken false 면 refresh token 없이 access token 수명만큼 사는 세션 (예전 웹 카카오 쿠키 로그인용, 지금은 모든 로그인이 true)
     */
    @Transactional(rollbackFor = {Exception.class})
    public IssuedSession startSession(Member member, LoginClient client, boolean issueRefreshToken) {
        LocalDateTime now = LocalDateTime.now();
        String sessionId = UUID.randomUUID().toString();
        LocalDateTime expiresAt = issueRefreshToken
                ? refreshTokenService.expiresAtFrom(now)
                : now.plus(Duration.ofMillis(accessTokenValidityMs));

        saveSessionRow(member, client, sessionId, now, expiresAt);
        IssuedRefreshToken refreshToken = issueRefreshToken
                ? refreshTokenService.createRefreshToken(member, sessionId, now)
                : null;
        log.info("[SESSION] 세션 시작 - memberId: {}, sid: {}", member.getMemberId(), shortSid(sessionId));
        return new IssuedSession(sessionId, refreshToken);
    }

    /**
     * RefreshToken 로테이션. 사용한 토큰만 폐기하고 같은 sid 로 새 토큰을 발급한다 (다른 기기 세션은 그대로).
     *
     * <ul>
     *   <li>로테이션으로 폐기된 지 {@code reuse-grace-seconds}(기본 10초) 안에 같은 옛 토큰이 다시 오면
     *       ({@link RefreshRotationReplayCache}): 로테이션한 쪽과 같은 클라이언트(IP /64 + User-Agent + X-Client)면
     *       <b>이미 발급한 새 refresh token 을 그대로</b> 돌려준다 (응답을 못 받고 다시 보낸 앱, 멱등).
     *       다른 클라이언트면 탈취 의심 → 그 세션 종료. 기록이 없으면(다른 인스턴스·재시작) 401 REFRESH_TOKEN_REVOKED 로
     *       세션은 살려 둔다. 예전에는 30초 안의 재사용을 모두 경합으로 보아 그 동안 탈취를 알아채지 못했다.</li>
     *   <li>같은 토큰으로 정말 동시에 두 번 갱신하면 DB 에서 한 쪽만 이기고 진 쪽은 401 REFRESH_TOKEN_REVOKED.</li>
     *   <li>그보다 늦게 폐기된 토큰이 다시 오면 탈취 의심 → 그 세션(sid 계열)만 종료. 회원의 다른 세션은 건드리지 않는다.</li>
     *   <li>세션 도입 전 토큰(sid 없음)은 이번 갱신에서 새 세션으로 옮긴다.</li>
     * </ul>
     * 거절도 커밋해야 하므로(재사용 기록·세션 종료) CustomException 으로는 롤백하지 않는다.
     *
     * @throws CustomException INVALID_REFRESH_TOKEN(없는 토큰), REFRESH_TOKEN_EXPIRED, REFRESH_TOKEN_REVOKED,
     *                         403 ACCOUNT_DELETION_SCHEDULED(탈퇴 유예 중 — 그 세션도 끝낸다, 복구 토큰 없음)
     */
    @Transactional(rollbackFor = {Exception.class}, noRollbackFor = {CustomException.class})
    public RotatedSession rotate(String refreshTokenValue, LoginClient client) {
        LocalDateTime now = LocalDateTime.now();
        RefreshToken token = refreshTokenService.findByTokenValue(refreshTokenValue)
                .orElseThrow(() -> {
                    log.warn("[SECURITY] Invalid refresh token attempt");
                    return new CustomException(ErrorCode.INVALID_REFRESH_TOKEN);
                });

        if (token.isRevoked() || token.isReuseDetected()) {
            if (!token.isRevokedWithin(now, reuseGraceSeconds)) {
                handleReuse(token, client, now);
                throw new CustomException(ErrorCode.REFRESH_TOKEN_REVOKED);
            }
            RotatedSession replay = replayOrDetectTheft(refreshTokenValue, token, client, now);
            if (replay != null) {
                return replay;
            }
            throw new CustomException(ErrorCode.REFRESH_TOKEN_REVOKED);
        }
        if (token.isExpired()) {
            throw new CustomException(ErrorCode.REFRESH_TOKEN_EXPIRED);
        }
        Member owner = token.getMember();
        if (owner.isDeletionScheduled()) {
            // 탈퇴 접수 때 모든 세션을 끝내므로 보통 오지 않는다. 남은 세션이면 끝내고 403 (복구는 다시 로그인해서)
            if (token.getSessionId() != null) {
                endSessions(List.of(token.getSessionId()));
            } else {
                refreshTokenService.revokeForRotation(token, now);
            }
            throw AccountDeletionScheduledException.of(owner.getDeletionDueAt());
        }

        String sessionId = token.getSessionId();
        LoginHistory session = null;
        if (sessionId != null) {
            session = loginHistoryRepository.findBySessionId(sessionId).orElse(null);
            if (session == null || !Boolean.TRUE.equals(session.getIsActive())) {
                // 세션 종료와 같은 트랜잭션에서 폐기되므로 보통 오지 않는다. 남은 토큰이 있으면 정리한다.
                refreshTokenService.revokeBySessionIds(List.of(sessionId), now);
                throw new CustomException(ErrorCode.REFRESH_TOKEN_REVOKED);
            }
        }

        if (!refreshTokenService.revokeForRotation(token, now)) {
            // 동시에 들어온 다른 갱신이 먼저 폐기했다
            log.info("[SECURITY] refresh token 동시 갱신 경합에서 짐 - memberId: {}", token.getMemberId());
            throw new CustomException(ErrorCode.REFRESH_TOKEN_REVOKED);
        }

        Member member = token.getMember();
        LocalDateTime expiresAt = refreshTokenService.expiresAtFrom(now);
        if (session == null) {
            sessionId = UUID.randomUUID().toString();
            saveSessionRow(member, client, sessionId, now, expiresAt);
            log.info("[SESSION] 세션 없는 refresh token 을 새 세션으로 옮김 - memberId: {}", member.getMemberId());
        } else {
            session.extendSession(now, expiresAt);
        }
        IssuedRefreshToken newToken = refreshTokenService.createRefreshToken(member, sessionId, now);
        replayCache.remember(refreshTokenValue, sessionId, newToken.value(), client);
        return new RotatedSession(member, sessionId, newToken);
    }

    /**
     * 유예 시간 안에 다시 온 옛 토큰. 같은 클라이언트의 재요청이면 그때 발급한 새 토큰(아직 유효할 때)을 그대로 돌려주고,
     * 다른 클라이언트면 탈취 의심으로 세션을 끝낸다. 기록이 없거나 새 토큰이 이미 쓸 수 없으면 null (→ 401, 세션은 그대로).
     */
    private RotatedSession replayOrDetectTheft(String refreshTokenValue, RefreshToken token, LoginClient client,
                                               LocalDateTime now) {
        RefreshRotationReplayCache.Rotation rotation = replayCache.find(refreshTokenValue).orElse(null);
        if (rotation == null) {
            log.info("[SECURITY] 방금 폐기된 refresh token 재요청(동시 갱신·기록 없음) - memberId: {}, sid: {}",
                    token.getMemberId(), shortSid(token.getSessionId()));
            return null;
        }
        if (!rotation.clientFingerprint().equals(RefreshRotationReplayCache.fingerprint(client))) {
            replayCache.forget(refreshTokenValue);
            handleReuse(token, client, now);
            return null;
        }
        Member owner = token.getMember();
        RefreshToken successor = refreshTokenService.findByTokenValue(rotation.newRefreshToken()).orElse(null);
        boolean usable = successor != null && successor.isValid() && !owner.isDeletionScheduled()
                && Objects.equals(successor.getSessionId(), rotation.sessionId());
        if (!usable) {
            log.info("[SECURITY] 방금 로테이션된 refresh token 재요청 - 새 토큰을 이미 쓸 수 없음 - memberId: {}, sid: {}",
                    token.getMemberId(), shortSid(token.getSessionId()));
            return null;
        }
        log.info("[SECURITY] 방금 로테이션된 refresh token 재요청(같은 클라이언트) - 같은 새 토큰을 다시 줌 - memberId: {}, sid: {}",
                token.getMemberId(), shortSid(rotation.sessionId()));
        return new RotatedSession(owner, rotation.sessionId(),
                new IssuedRefreshToken(rotation.newRefreshToken(), successor));
    }

    /**
     * 살아 있는 세션 목록. 현재 세션이 맨 위, 나머지는 최근 로그인 순.
     */
    public ActiveSessionsResponse getActiveSessions(Long memberId, String currentSessionId) {
        List<SessionInfo> sessions = loginHistoryRepository.findLiveSessionsByMemberId(memberId, LocalDateTime.now())
                .stream()
                .map(session -> toSessionInfo(session, currentSessionId))
                .sorted(Comparator.comparing(SessionInfo::isCurrentSession).reversed())
                .toList();
        return ActiveSessionsResponse.of(sessions.size(), sessions);
    }

    /**
     * 세션 하나 종료 ("이 기기에서 로그아웃"). 현재 세션을 지정하면 로그아웃과 같다.
     * 이미 끝난 내 세션이면 아무것도 하지 않는다 (그 사이 그 기기가 로그아웃한 경우).
     *
     * @throws CustomException SESSION_NOT_FOUND (없는 세션 또는 다른 회원의 세션)
     */
    @Transactional(rollbackFor = {Exception.class})
    public void endSession(Long memberId, String sessionId) {
        LoginHistory session = loginHistoryRepository.findBySessionIdAndMember_MemberId(sessionId, memberId)
                .orElseThrow(ErrorCode.SESSION_NOT_FOUND::toException);
        if (!Boolean.TRUE.equals(session.getIsActive())) {
            return;
        }
        endSessions(List.of(session.getSessionId()));
        log.info("[SESSION] 세션 종료 - memberId: {}, sid: {}", memberId, shortSid(sessionId));
    }

    /**
     * 로그아웃: 현재 세션 종료 (이미 끝났으면 아무것도 하지 않음)
     */
    @Transactional(rollbackFor = {Exception.class})
    public void endCurrentSession(Long memberId, String sessionId) {
        if (sessionId == null) {
            return;
        }
        loginHistoryRepository.findBySessionIdAndMember_MemberId(sessionId, memberId)
                .ifPresent(session -> endSessions(List.of(sessionId)));
    }

    /**
     * refresh token 으로 로그아웃: 그 토큰이 속한 세션을 끝낸다 (access token 이 만료된 뒤에도 로그아웃할 수 있게).
     * 예전에는 로그아웃에 유효한 access token 이 필요해, 만료 뒤 로그아웃이 401 로 끝나면 refresh token 이 7일 동안 살아 있었다.
     *
     * <ul>
     *   <li>로테이션으로 이미 폐기된 같은 세션의 옛 토큰이어도 그 세션을 끝낸다 (그 토큰을 가진 쪽은 그 세션을 쓰던 쪽이다 —
     *       폐기된 토큰 재사용을 탈취로 보고 세션을 끝내는 갱신과 같은 판단).</li>
     *   <li>세션 도입 전 토큰(sid 없음)은 그 토큰만 폐기한다.</li>
     *   <li>없는 토큰·이미 끝난 세션은 아무것도 하지 않는다 (응답으로 토큰이 유효한지 알 수 없게 호출한 쪽은 항상 성공).</li>
     * </ul>
     *
     * @return 끝낸 세션이 있으면 true
     */
    @Transactional(rollbackFor = {Exception.class})
    public boolean endSessionByRefreshToken(String refreshTokenValue) {
        RefreshToken token = refreshTokenService.findByTokenValue(refreshTokenValue).orElse(null);
        if (token == null) {
            return false;
        }
        String sessionId = token.getSessionId();
        if (sessionId == null) {
            return refreshTokenService.revokeForRotation(token, LocalDateTime.now());
        }
        boolean active = loginHistoryRepository.findBySessionId(sessionId)
                .map(session -> Boolean.TRUE.equals(session.getIsActive()))
                .orElse(false);
        endSessions(List.of(sessionId));
        if (active) {
            log.info("[SESSION] refresh token 으로 로그아웃 - memberId: {}, sid: {}", token.getMemberId(), shortSid(sessionId));
        }
        return active;
    }

    /**
     * "다른 기기에서 모두 로그아웃": 현재 세션만 남기고 종료
     *
     * @return 종료한 세션 수
     */
    @Transactional(rollbackFor = {Exception.class})
    public int endOtherSessions(Long memberId, String currentSessionId) {
        List<String> others = loginHistoryRepository.findOpenSessionIdsByMemberId(memberId).stream()
                .filter(sid -> !sid.equals(currentSessionId))
                .toList();
        endSessions(others);
        log.info("[SESSION] 다른 세션 모두 종료 - memberId: {}, count: {}", memberId, others.size());
        return others.size();
    }

    /**
     * 비밀번호 변경 뒤: 이 기기만 남기고 다른 세션을 모두 끝내고, 세션 도입 전(sid 없는) refresh token 도 폐기한다.
     * 비밀번호를 바꾼 이유가 계정 도용이면 공격자의 기기도 여기서 끊긴다.
     *
     * @return 종료한 세션 수
     */
    @Transactional(rollbackFor = {Exception.class})
    public int endOtherSessionsAfterCredentialChange(Long memberId, String currentSessionId) {
        int ended = endOtherSessions(memberId, currentSessionId);
        refreshTokenService.revokeLegacyTokens(memberId, LocalDateTime.now());
        return ended;
    }

    /**
     * 모든 세션 종료 (모든 기기 로그아웃, 회원 탈퇴). 세션 도입 전 토큰도 폐기한다.
     *
     * @return 종료한 세션 수
     */
    @Transactional(rollbackFor = {Exception.class})
    public int endAllSessions(Long memberId) {
        List<String> sessionIds = loginHistoryRepository.findOpenSessionIdsByMemberId(memberId);
        endSessions(sessionIds);
        refreshTokenService.revokeLegacyTokens(memberId, LocalDateTime.now());
        log.info("[SESSION] 모든 세션 종료 - memberId: {}, count: {}", memberId, sessionIds.size());
        return sessionIds.size();
    }

    // 잠금 순서: refresh_tokens → login_history
    private void endSessions(Collection<String> sessionIds) {
        if (sessionIds.isEmpty()) {
            return;
        }
        LocalDateTime now = LocalDateTime.now();
        refreshTokenService.revokeBySessionIds(sessionIds, now);
        loginHistoryRepository.deactivateSessions(sessionIds, now);
        revokedSessionRegistry.revokeAfterCommit(sessionIds);
    }

    private void handleReuse(RefreshToken token, LoginClient client, LocalDateTime now) {
        String fingerprint = client.ipAddress() + " | " + (client.userAgent() == null ? "-" : client.userAgent());
        refreshTokenService.recordReuse(token, fingerprint.length() > 255 ? fingerprint.substring(0, 255) : fingerprint);
        log.warn("[SECURITY] 폐기된 refresh token 재사용 감지(탈취 의심) - memberId: {}, sid: {} → 세션 종료",
                token.getMemberId(), shortSid(token.getSessionId()));
        if (token.getSessionId() != null) {
            endSessions(List.of(token.getSessionId()));
        }
    }

    private void saveSessionRow(Member member, LoginClient client, String sessionId,
                                LocalDateTime now, LocalDateTime expiresAt) {
        DeviceInfo device = DeviceNameParser.parse(client.userAgent(), client.clientHeader());
        loginHistoryRepository.save(LoginHistory.builder()
                .member(member)
                .ipAddress(client.ipAddress())
                .userAgent(client.userAgent())
                .deviceType(device.type())
                .deviceName(device.name())
                .loginStatus(LoginStatus.SUCCESS)
                .sessionId(sessionId)
                .loginTime(now)
                .expiresAt(expiresAt)
                .build());
    }

    private SessionInfo toSessionInfo(LoginHistory session, String currentSessionId) {
        String deviceName = session.getDeviceName() != null
                ? session.getDeviceName()
                : DeviceNameParser.parse(session.getUserAgent(), null).name();
        return new SessionInfo(
                session.getLoginHistoryId(),
                session.getSessionId(),
                session.getLoginTime(),
                session.getLastActiveAt() != null ? session.getLastActiveAt() : session.getLoginTime(),
                session.getIpAddress(),
                session.getDeviceType() != null ? session.getDeviceType().name() : "UNKNOWN",
                deviceName,
                session.getUserAgent(),
                session.getSessionId().equals(currentSessionId));
    }

    private static String shortSid(String sessionId) {
        return sessionId == null ? "-" : sessionId.substring(0, Math.min(8, sessionId.length()));
    }
}

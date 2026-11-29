package com.Hamalog.service.security;

import com.Hamalog.domain.member.Member;
import com.Hamalog.domain.security.RefreshToken;
import com.Hamalog.repository.security.RefreshTokenRepository;
import com.Hamalog.security.TokenDigests;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * RefreshToken 저장·폐기
 *
 * <p>토큰은 로그인 세션(sid)에 묶인다. 한 회원이 여러 기기에서 로그인하면 세션마다 토큰이 따로 있고,
 * 로그인·로테이션은 다른 세션의 토큰을 건드리지 않는다. 세션 흐름(로테이션 판정, 세션 종료)은
 * {@link com.Hamalog.service.auth.LoginSessionService} 가 맡는다.
 *
 * <p>DB 에는 토큰 원문이 아니라 SHA-256 해시만 둔다. 원문은 발급할 때 {@link IssuedRefreshToken#value()} 로 한 번만 돌려준다.
 */
@Slf4j
@Service
@Transactional(rollbackFor = {Exception.class})
@RequiredArgsConstructor
public class RefreshTokenService {

    private final RefreshTokenRepository refreshTokenRepository;

    /**
     * 새로 발급한 토큰. value 는 클라이언트에 줄 원문 (저장되지 않는다), token 은 저장된 엔티티(해시)
     */
    public record IssuedRefreshToken(String value, RefreshToken token) {

        public String sessionId() {
            return token.getSessionId();
        }

        @Override
        public String toString() {
            return "IssuedRefreshToken[value=***, sessionId=" + token.getSessionId() + "]";
        }
    }

    @Value("${jwt.refresh-token.expiry:604800000}")
    private long refreshTokenExpiryMs;

    /**
     * 세션에 새 RefreshToken 발급 (로그인·로테이션). 같은 회원의 다른 세션 토큰은 그대로 둔다.
     */
    public IssuedRefreshToken createRefreshToken(Member member, String sessionId, LocalDateTime now) {
        String value = TokenDigests.randomHex256();
        RefreshToken token = RefreshToken.builder()
            .member(member)
            .sessionId(sessionId)
            .tokenHash(TokenDigests.sha256Hex(value))
            .createdAt(now)
            .expiresAt(expiresAtFrom(now))
            .rotatedAt(now)
            .revoked(false)
            .build();

        log.debug("[SECURITY] RefreshToken created - memberId: {}", member.getMemberId());
        return new IssuedRefreshToken(value, refreshTokenRepository.save(token));
    }

    /** 지금 발급하면 언제 만료되는지 (세션 만료 시각 계산용) */
    public LocalDateTime expiresAtFrom(LocalDateTime now) {
        return now.plusSeconds(refreshTokenExpiryMs / 1000);
    }

    /** 클라이언트가 보낸 토큰 원문으로 찾는다 (해시로 비교) */
    @Transactional(readOnly = true)
    public Optional<RefreshToken> findByTokenValue(String tokenValue) {
        if (tokenValue == null || tokenValue.isBlank()) {
            return Optional.empty();
        }
        return refreshTokenRepository.findByTokenHash(TokenDigests.sha256Hex(tokenValue));
    }

    /**
     * 로테이션에 쓴 토큰을 폐기한다. 아직 살아 있을 때만 폐기하고 true (동시 요청 중 한 쪽만 true).
     */
    public boolean revokeForRotation(RefreshToken token, LocalDateTime now) {
        return refreshTokenRepository.revokeIfActive(token.getId(), now) == 1;
    }

    /** 탈취 의심(폐기된 토큰 재사용) 기록 */
    public void recordReuse(RefreshToken token, String fingerprint) {
        token.markReuse(fingerprint);
        token.incrementReuseCounter();
        refreshTokenRepository.save(token);
    }

    /** 세션(들)의 살아 있는 토큰 폐기 */
    public int revokeBySessionIds(Collection<String> sessionIds, LocalDateTime now) {
        if (sessionIds.isEmpty()) {
            return 0;
        }
        return refreshTokenRepository.revokeBySessionIds(sessionIds, now);
    }

    /** 세션이 없는(세션 도입 전 발급) 살아 있는 토큰 폐기 */
    public int revokeLegacyTokens(Long memberId, LocalDateTime now) {
        List<Long> ids = refreshTokenRepository.findActiveLegacyTokenIds(memberId);
        if (ids.isEmpty()) {
            return 0;
        }
        return refreshTokenRepository.revokeByIds(ids, now);
    }

    /**
     * 만료된 토큰 자동 정리 (매일 자정)
     */
    @Scheduled(cron = "0 0 0 * * *")
    public void cleanupExpiredTokens() {
        refreshTokenRepository.deleteExpiredTokens(LocalDateTime.now());
        log.info("[SECURITY] Expired refresh tokens cleaned up");
    }

}

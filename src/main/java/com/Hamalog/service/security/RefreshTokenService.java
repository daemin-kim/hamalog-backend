package com.Hamalog.service.security;

import com.Hamalog.domain.member.Member;
import com.Hamalog.domain.security.RefreshToken;
import com.Hamalog.repository.security.RefreshTokenRepository;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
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
 */
@Slf4j
@Service
@Transactional(rollbackFor = {Exception.class})
@RequiredArgsConstructor
public class RefreshTokenService {

    private final RefreshTokenRepository refreshTokenRepository;

    @Value("${jwt.refresh-token.expiry:604800000}")
    private long refreshTokenExpiryMs;

    /**
     * 세션에 새 RefreshToken 발급 (로그인·로테이션). 같은 회원의 다른 세션 토큰은 그대로 둔다.
     */
    public RefreshToken createRefreshToken(Member member, String sessionId, LocalDateTime now) {
        RefreshToken token = RefreshToken.builder()
            .member(member)
            .sessionId(sessionId)
            .tokenValue(generateSecureToken())
            .createdAt(now)
            .expiresAt(expiresAtFrom(now))
            .rotatedAt(now)
            .revoked(false)
            .build();

        log.debug("[SECURITY] RefreshToken created - memberId: {}", member.getMemberId());
        return refreshTokenRepository.save(token);
    }

    /** 지금 발급하면 언제 만료되는지 (세션 만료 시각 계산용) */
    public LocalDateTime expiresAtFrom(LocalDateTime now) {
        return now.plusSeconds(refreshTokenExpiryMs / 1000);
    }

    @Transactional(readOnly = true)
    public Optional<RefreshToken> findByTokenValue(String tokenValue) {
        return refreshTokenRepository.findByTokenValue(tokenValue);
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

    /**
     * 안전한 토큰 생성 (256비트 무작위)
     */
    private String generateSecureToken() {
        return UUID.randomUUID().toString().replace("-", "") +
               UUID.randomUUID().toString().replace("-", "");
    }
}

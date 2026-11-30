package com.Hamalog.service.auth;

import com.Hamalog.security.LoginClient;
import com.Hamalog.security.TokenDigests;
import com.Hamalog.security.filter.TrustedProxyService;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * 방금 로테이션한 refresh token 의 결과를 재사용 유예 시간({@code hamalog.security.refresh-token.reuse-grace-seconds}) 동안
 * 이 인스턴스 메모리에 둔다 ({@link LoginSessionService#rotate}).
 *
 * <p>같은 옛 토큰이 유예 안에 다시 오면:
 * <ul>
 *   <li><b>로테이션한 쪽과 같은 클라이언트</b>(IP(/64) + User-Agent + X-Client) → 이미 발급한 새 refresh token 을 그대로 다시
 *       준다 (응답을 못 받고 다시 보낸 앱이 로그아웃되지 않게, 멱등).</li>
 *   <li>다른 클라이언트 → 탈취 의심으로 그 세션을 끝낸다. 예전에는 30초 유예 안의 재사용을 모두 경합으로 보아
 *       탈취를 알아채지 못했다.</li>
 * </ul>
 * 기록은 커밋 뒤에만 남긴다 (롤백된 로테이션의 토큰을 다시 주지 않게). 키는 옛 토큰의 해시, 값의 새 토큰 원문은 메모리에만
 * 유예 시간 동안 있다 (DB 에는 해시만). 인스턴스가 여럿이면 다른 인스턴스로 간 재요청은 기록이 없어 예전처럼 401 이다.
 * 시간은 실제 시각(Caffeine 의 nanoTime) — 업무 시각이 아니다.
 */
@Component
public class RefreshRotationReplayCache {

    /** 로테이션 결과: 새 refresh token 원문과 그때의 클라이언트 지문 */
    record Rotation(String sessionId, String newRefreshToken, String clientFingerprint) {

        @Override
        public String toString() {
            return "Rotation[sessionId=" + sessionId + ", newRefreshToken=***]";
        }
    }

    private final Cache<String, Rotation> rotations;

    public RefreshRotationReplayCache(
            @Value("${hamalog.security.refresh-token.reuse-grace-seconds:10}") long reuseGraceSeconds) {
        this.rotations = Caffeine.newBuilder()
                .expireAfterWrite(Duration.ofSeconds(Math.max(1, reuseGraceSeconds)))
                .maximumSize(100_000)
                .build();
    }

    /** 로테이션을 기록한다 (트랜잭션 안이면 커밋 뒤에) */
    void remember(String oldTokenValue, String sessionId, String newRefreshToken, LoginClient client) {
        String key = TokenDigests.sha256Hex(oldTokenValue);
        Rotation rotation = new Rotation(sessionId, newRefreshToken, fingerprint(client));
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    rotations.put(key, rotation);
                }
            });
        } else {
            rotations.put(key, rotation);
        }
    }

    /** 유예 시간 안에 이 옛 토큰으로 로테이션한 기록 */
    Optional<Rotation> find(String oldTokenValue) {
        return Optional.ofNullable(rotations.getIfPresent(TokenDigests.sha256Hex(oldTokenValue)));
    }

    /** 세션이 끝나면 그 옛 토큰의 기록을 지운다 (다시 주지 않게) */
    void forget(String oldTokenValue) {
        rotations.invalidate(TokenDigests.sha256Hex(oldTokenValue));
    }

    /** 같은 클라이언트인지 볼 지문: IP(IPv6 는 /64) + User-Agent + X-Client */
    static String fingerprint(LoginClient client) {
        return TrustedProxyService.rateLimitBucket(client.ipAddress())
                + "|" + Objects.toString(client.userAgent(), "-")
                + "|" + Objects.toString(client.clientHeader(), "-");
    }
}

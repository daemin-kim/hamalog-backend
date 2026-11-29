package com.Hamalog.service.oauth2;

import java.util.Optional;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 팀 키(Team ID·Key ID·.p8)가 준비되기 전의 {@link AppleAuthClient}
 *
 * <p>토큰 교환·폐기를 하지 않고 경고 로그만 남긴다. 로그인과 탈퇴는 그대로 진행된다.
 * 키가 준비되면 실제 구현으로 이 빈을 바꾼다.
 */
@Slf4j
@Component
public class UnconfiguredAppleAuthClient implements AppleAuthClient {

    @Override
    public Optional<String> exchangeAuthorizationCode(String authorizationCode) {
        log.warn("[APPLE] 팀 키 미설정 — authorizationCode 교환을 건너뜁니다 (탈퇴 시 Apple 토큰 폐기 불가)");
        return Optional.empty();
    }

    @Override
    public boolean revokeRefreshToken(String appleRefreshToken) {
        log.warn("[APPLE] 팀 키 미설정 — Apple 토큰 폐기를 건너뜁니다");
        return false;
    }
}

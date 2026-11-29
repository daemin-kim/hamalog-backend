package com.Hamalog.service.sideEffect;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * 애플리케이션 시작 시 시스템 증상 마스터를 채운다 (idempotent)
 *
 * 끄려면 {@code hamalog.side-effect.seed-enabled=false}.
 * 실패해도 서버 기동은 막지 않고 에러 로그만 남깁니다.
 */
@Component
@RequiredArgsConstructor
@Slf4j
@ConditionalOnProperty(name = "hamalog.side-effect.seed-enabled", havingValue = "true", matchIfMissing = true)
public class SideEffectMasterDataInitializer implements ApplicationRunner {

    private final SideEffectMasterDataService sideEffectMasterDataService;

    @Override
    public void run(ApplicationArguments args) {
        try {
            sideEffectMasterDataService.syncSystemSideEffects();
        } catch (Exception e) {
            log.error("시스템 증상 마스터 동기화 실패 - 증상 목록이 비어 있을 수 있습니다", e);
        }
    }
}

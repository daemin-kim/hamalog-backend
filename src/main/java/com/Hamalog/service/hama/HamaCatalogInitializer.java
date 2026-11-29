package com.Hamalog.service.hama;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * 애플리케이션 시작 시 하마씨 아이템 · 미션 카탈로그를 채운다 (idempotent, code 기준)
 *
 * 끄려면 {@code hamalog.hama.seed-enabled=false}.
 * 실패해도 서버 기동은 막지 않고 에러 로그만 남깁니다.
 */
@Component
@RequiredArgsConstructor
@Slf4j
@ConditionalOnProperty(name = "hamalog.hama.seed-enabled", havingValue = "true", matchIfMissing = true)
public class HamaCatalogInitializer implements ApplicationRunner {

    private final HamaCatalogSeedService hamaCatalogSeedService;

    @Override
    public void run(ApplicationArguments args) {
        try {
            hamaCatalogSeedService.syncCatalog();
        } catch (Exception e) {
            log.error("하마씨 카탈로그 동기화 실패 - 상점·미션이 비어 있을 수 있습니다", e);
        }
    }
}

package com.Hamalog.service.sideEffect;

import com.Hamalog.domain.sideEffect.SideEffect;
import com.Hamalog.domain.sideEffect.SystemSideEffect;
import com.Hamalog.repository.sideEffect.SideEffectRepository;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 시스템 증상 마스터 동기화 서비스
 *
 * {@link SystemSideEffect} 정의를 code 기준으로 upsert 합니다.
 * - 없으면 추가, 있으면 이름·그룹·순서가 다를 때만 갱신 → 여러 번 실행해도 중복 생성되지 않음
 * - Flyway V8 이 이미 넣은 행도 code 가 같으므로 그대로 재사용
 *
 * Flyway 가 꺼진 환경(로컬 H2·테스트, 현재 운영 기본값)에서도 증상 목록이 비지 않도록
 * 애플리케이션 시작 시 {@link SideEffectMasterDataInitializer} 가 호출합니다.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class SideEffectMasterDataService {

    private final SideEffectRepository sideEffectRepository;

    /**
     * 시스템 증상 동기화
     *
     * @return 동기화 결과 (추가·갱신 건수)
     */
    @Transactional(rollbackFor = {Exception.class})
    public SyncResult syncSystemSideEffects() {
        List<String> codes = Arrays.stream(SystemSideEffect.values())
                .map(SystemSideEffect::getCode)
                .toList();
        Map<String, SideEffect> existingByCode = sideEffectRepository.findByCodeIn(codes).stream()
                .collect(Collectors.toMap(SideEffect::getCode, Function.identity()));

        int inserted = 0;
        int updated = 0;
        for (SystemSideEffect definition : SystemSideEffect.values()) {
            SideEffect existing = existingByCode.get(definition.getCode());
            if (existing == null) {
                sideEffectRepository.save(SideEffect.system(definition));
                inserted++;
            } else if (existing.syncWith(definition)) {
                updated++;
            }
        }

        if (inserted > 0 || updated > 0) {
            log.info("시스템 증상 마스터 동기화 - 추가: {}, 갱신: {}", inserted, updated);
        }
        return new SyncResult(inserted, updated);
    }

    /**
     * 동기화 결과
     */
    public record SyncResult(int inserted, int updated) {}
}

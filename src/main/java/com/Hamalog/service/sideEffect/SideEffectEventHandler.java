package com.Hamalog.service.sideEffect;

import com.Hamalog.domain.events.sideEffect.SideEffectRecordCreated;
import com.Hamalog.logging.StructuredLogger;
import com.Hamalog.logging.events.BusinessEvent;
import java.util.HashMap;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * 부작용 기록 이벤트 핸들러
 * 비즈니스 로깅·심각도 기록·약물별 통계 집계를 비동기로 처리
 * (최근 증상 Redis 캐시는 제거되어 캐시 무효화 리스너도 없앰 - RecentSideEffectService 참고)
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class SideEffectEventHandler {

    private final RedisTemplate<String, Object> redisTemplate;
    private final StructuredLogger structuredLogger;

    /**
     * 부작용 기록 생성 시 비즈니스 로깅 및 심각도 분석 (비동기)
     */
    @Async("eventExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void handleAsyncProcessing(SideEffectRecordCreated event) {
        log.debug("Async processing for SideEffectRecordCreated: {}", event.getSideEffectRecordId());

        try {
            // 비즈니스 이벤트 로깅
            Map<String, Object> metadata = new HashMap<>();
            metadata.put("maxDegree", event.getMaxDegree().toString());
            metadata.put("sideEffectCount", String.valueOf(event.getSideEffects().size()));
            metadata.put("sideEffects", event.getSideEffects().stream()
                    .map(s -> s.name() + "(" + s.degree() + ")")
                    .collect(Collectors.joining(", ")));

            if (event.isLinkedToMedication()) {
                metadata.put("linkedMedicationScheduleId", event.getLinkedMedicationScheduleId().toString());
            }

            BusinessEvent businessEvent = BusinessEvent.builder()
                    .eventType("SIDE_EFFECT_RECORD_CREATED")
                    .userId(event.getMemberLoginId())
                    .entity("SideEffectRecord")
                    .action("CREATED")
                    .result(event.hasSevereSideEffect() ? "SEVERE" : "NORMAL")
                    .metadata(metadata)
                    .build();

            structuredLogger.business(businessEvent);

            // 심각한 부작용(degree >= 3) 기록
            if (event.hasSevereSideEffect()) {
                log.warn("Severe side effect recorded for memberId: {}, maxDegree: {}",
                        event.getMemberId(), event.getMaxDegree());
            }

            // 복약 스케줄과 연계된 부작용인 경우 통계 집계
            if (event.isLinkedToMedication()) {
                log.info("Side effect linked to medication schedule: {} for memberId: {}",
                        event.getLinkedMedicationScheduleId(), event.getMemberId());

                // 약물별 부작용 통계 캐시 갱신 (Redis에 저장)
                String medicationStatsKey = "medication_side_effect_stats:" +
                        event.getLinkedMedicationScheduleId();
                redisTemplate.opsForValue().increment(medicationStatsKey, 1);
            }

            log.info("Completed async processing for SideEffectRecordCreated: recordId={}, memberId={}",
                    event.getSideEffectRecordId(), event.getMemberId());

        } catch (Exception e) {
            log.error("Failed async processing for SideEffectRecordCreated: {}",
                    event.getSideEffectRecordId(), e);
        }
    }
}

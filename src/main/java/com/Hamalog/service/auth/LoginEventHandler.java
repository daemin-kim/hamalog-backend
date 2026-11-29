package com.Hamalog.service.auth;

import com.Hamalog.domain.events.auth.LoginSucceeded;
import com.Hamalog.logging.StructuredLogger;
import com.Hamalog.logging.events.BusinessEvent;
import java.util.HashMap;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * 로그인 이벤트 핸들러
 * 로그인 성공을 비즈니스 로그로 남긴다.
 * (알림 설정 기본값은 앱이 처음 GET /notification/settings 할 때 만든다 — 로그인 직후 앱의 첫 조회와
 *  여기서의 생성이 겹치면 회원당 1행 유니크 제약에 걸려 조회가 409 로 실패할 수 있어 미리 만들지 않는다)
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class LoginEventHandler {

    private final StructuredLogger structuredLogger;

    /**
     * 로그인 성공 시 비동기 후속 작업 처리
     */
    @Async("eventExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void handleLoginSucceeded(LoginSucceeded event) {
        log.debug("Processing LoginSucceeded event for memberId: {}", event.getMemberId());

        try {
            // 비즈니스 이벤트 로깅
            Map<String, Object> metadata = new HashMap<>();
            metadata.put("ipAddress", event.getIpAddress());
            metadata.put("deviceType", event.getDeviceType());

            BusinessEvent businessEvent = BusinessEvent.builder()
                    .eventType("LOGIN_SUCCEEDED")
                    .userId(event.getLoginId())
                    .entity("Member")
                    .action("LOGIN")
                    .result("SUCCESS")
                    .metadata(metadata)
                    .build();

            structuredLogger.business(businessEvent);

            log.info("Completed async processing for LoginSucceeded: memberId={}, loginId={}",
                    event.getMemberId(), event.getLoginId());

        } catch (Exception e) {
            log.error("Failed to process LoginSucceeded event for memberId: {}",
                    event.getMemberId(), e);
        }
    }
}

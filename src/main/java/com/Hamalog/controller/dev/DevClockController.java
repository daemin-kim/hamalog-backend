package com.Hamalog.controller.dev;

import com.Hamalog.common.time.ShiftableClock;
import com.Hamalog.config.ClockConfig;
import com.Hamalog.dto.dev.request.DevClockUpdateRequest;
import com.Hamalog.dto.dev.response.DevClockResponse;
import com.Hamalog.security.annotation.CurrentMemberId;
import io.swagger.v3.oas.annotations.Hidden;
import jakarta.validation.Valid;
import java.time.Duration;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 로컬 개발 전용: 앱(업무) 시계 옮기기 — QA 가 04:00 경계·자정·7일 소급 같은 날짜 규칙을 확인할 때 쓴다
 *
 * <p>{@code local} 프로필에서만 빈이 생긴다 ({@link ClockConfig#DEV_CLOCK_PROFILE}, 운영·dev·테스트에서는 404).
 * 로그인한 회원이면 누구나 쓸 수 있고(같은 망의 비로그인 요청은 401), 바꿀 때마다 WARN 로그를 남긴다.
 * 옮겨지는 것은 업무 시각(Clock 빈·엔티티 시각)뿐이고 JWT·토큰 만료·잠금은 실제 시각이다.
 * 앱 API 계약이 아니므로 OpenAPI 에서 뺀다 (API 명세의 '로컬 개발 전용' 절).
 */
@Hidden
@Slf4j
@Profile(ClockConfig.DEV_CLOCK_PROFILE)
@RestController
@RequestMapping("/dev/clock")
@RequiredArgsConstructor
public class DevClockController {

    private final ShiftableClock shiftableClock;

    /** 지금 앱 시각·논리적 날짜·옮긴 정도 */
    @GetMapping
    public ResponseEntity<DevClockResponse> getClock() {
        return ResponseEntity.ok(DevClockResponse.of(shiftableClock));
    }

    /** offsetSeconds 만큼 옮기거나 at 시각으로 옮긴다 (그 뒤로도 흐름, fixed=true 면 멈춤) */
    @PutMapping
    public ResponseEntity<DevClockResponse> updateClock(
            @CurrentMemberId Long memberId,
            @Valid @RequestBody DevClockUpdateRequest request) {
        if (request.at() != null) {
            shiftableClock.jumpTo(request.at(), request.freeze());
        } else {
            shiftableClock.shiftBy(Duration.ofSeconds(request.offsetSeconds()), request.freeze());
        }
        DevClockResponse response = DevClockResponse.of(shiftableClock);
        log.warn("[DEV_CLOCK] 앱 시계 변경 - memberId: {}, now: {}, logicalDate: {}, offsetSeconds: {}, fixed: {}",
                memberId, response.now(), response.logicalDate(), response.offsetSeconds(), response.fixed());
        return ResponseEntity.ok(response);
    }

    /** 실제 시각으로 되돌린다 */
    @DeleteMapping
    public ResponseEntity<DevClockResponse> resetClock(@CurrentMemberId Long memberId) {
        shiftableClock.reset();
        DevClockResponse response = DevClockResponse.of(shiftableClock);
        log.warn("[DEV_CLOCK] 앱 시계를 실제 시각으로 되돌림 - memberId: {}, now: {}", memberId, response.now());
        return ResponseEntity.ok(response);
    }
}

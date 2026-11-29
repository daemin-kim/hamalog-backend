package com.Hamalog.service.auth;

import com.Hamalog.domain.member.Member;
import com.Hamalog.logging.SensitiveDataMasker;
import com.Hamalog.service.oauth2.AppleMemberService;
import com.Hamalog.service.oauth2.AppleNotificationEvent;
import com.Hamalog.service.oauth2.AppleTokenVerifier;
import com.Hamalog.service.security.RefreshTokenService;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * Apple 서버 간 알림 처리 (POST /oauth2/apple/notifications)
 *
 * <ul>
 *   <li>email-disabled / email-enabled: 이메일 전달 상태 기록 (우리 서버는 아직 이메일을 보내지 않지만, 다시 오지 않는 정보라 남긴다)</li>
 *   <li>consent-revoked: 사용자가 Apple 설정에서 하마로그 연결을 끊음 → 모든 RefreshToken 폐기(로그아웃)</li>
 *   <li>account-delete: Apple 계정 삭제 → RefreshToken 폐기 + 회원 탈퇴 예약 (30일 유예 흐름과 같음)</li>
 * </ul>
 * 모르는 sub·모르는 이벤트는 무시한다 (Apple 이 재전송하지 않도록 200).
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class AppleNotificationService {

    private final AppleTokenVerifier appleTokenVerifier;
    private final AppleMemberService appleMemberService;
    private final RefreshTokenService refreshTokenService;
    private final MemberDeletionService memberDeletionService;

    /**
     * 검증(공개키 조회 포함)은 트랜잭션 밖에서 하고, 상태 변경은 각 서비스 트랜잭션에서 한다.
     * 모든 처리가 여러 번 받아도 결과가 같다 (Apple 재전송 대비).
     *
     * @throws com.Hamalog.exception.CustomException APPLE_NOTIFICATION_INVALID(서명·형식 오류 → 400)
     */
    public void handle(String payload) {
        AppleNotificationEvent event = appleTokenVerifier.verifyNotification(payload);

        Optional<Member> found = appleMemberService.findBySub(event.sub());
        if (found.isEmpty()) {
            log.info("[APPLE_NOTIFICATION] 모르는 sub 의 {} 알림 무시", event.type());
            return;
        }
        Member member = found.get();
        log.info("[APPLE_NOTIFICATION] {} - memberId: {}", event.type(), member.getMemberId());

        switch (event.type()) {
            case AppleNotificationEvent.EMAIL_DISABLED -> appleMemberService.updateEmailDelivery(member.getMemberId(), false);
            case AppleNotificationEvent.EMAIL_ENABLED -> appleMemberService.updateEmailDelivery(member.getMemberId(), true);
            case AppleNotificationEvent.CONSENT_REVOKED -> signOutEverywhere(member);
            case AppleNotificationEvent.ACCOUNT_DELETE -> {
                signOutEverywhere(member);
                memberDeletionService.deleteMember(member.getLoginId(), null);
                log.info("[APPLE_NOTIFICATION] Apple 계정 삭제로 탈퇴 예약 - loginId: {}",
                        SensitiveDataMasker.maskEmail(member.getLoginId()));
            }
            default -> log.info("[APPLE_NOTIFICATION] 처리하지 않는 이벤트 type: {}", event.type());
        }
    }

    /** 모든 RefreshToken 폐기(로그아웃). Apple 과의 연결이 끊겼으므로 보관한 Apple 토큰도 지운다 */
    private void signOutEverywhere(Member member) {
        refreshTokenService.revokeAllByMemberId(member.getMemberId());
        appleMemberService.saveAppleRefreshToken(member.getMemberId(), null);
    }
}

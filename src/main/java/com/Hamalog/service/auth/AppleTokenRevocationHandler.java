package com.Hamalog.service.auth;

import com.Hamalog.domain.events.member.MemberDeletedEvent;
import com.Hamalog.domain.member.AccountType;
import com.Hamalog.domain.member.Member;
import com.Hamalog.repository.member.MemberRepository;
import com.Hamalog.service.oauth2.AppleAuthClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * 탈퇴 접수 즉시 Apple 토큰 폐기 (App Store 심사 지침 5.1.1(v), G-A2)
 *
 * <p>30일 유예 뒤 최종 삭제와 별개로, 탈퇴를 접수한 트랜잭션이 커밋되면 바로 Apple 에 폐기를 요청한다.
 * 폐기에 실패해도 탈퇴는 이미 접수됐으므로 되돌리지 않고 로그만 남긴다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AppleTokenRevocationHandler {

    private final MemberRepository memberRepository;
    private final AppleAuthClient appleAuthClient;

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = {Exception.class})
    public void revokeOnDeletionRequest(MemberDeletedEvent event) {
        try {
            Member member = memberRepository.findById(event.getMemberId()).orElse(null);
            if (member == null || member.getAccountType() != AccountType.APPLE) {
                return;
            }
            String appleRefreshToken = member.getAppleRefreshToken();
            if (appleRefreshToken == null) {
                log.warn("[APPLE] 보관한 Apple 토큰이 없어 폐기를 건너뜁니다 (팀 키 미설정 또는 교환 실패) - memberId: {}",
                        member.getMemberId());
                return;
            }
            if (appleAuthClient.revokeRefreshToken(appleRefreshToken)) {
                member.updateAppleRefreshToken(null);
                log.info("[APPLE] 탈퇴 접수로 Apple 토큰 폐기 완료 - memberId: {}", member.getMemberId());
            } else {
                log.warn("[APPLE] Apple 토큰 폐기 실패 - memberId: {}", member.getMemberId());
            }
        } catch (Exception e) {
            log.error("[APPLE] Apple 토큰 폐기 중 오류 - memberId: {}, error: {}", event.getMemberId(), e.getMessage(), e);
        }
    }
}

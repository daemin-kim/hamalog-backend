package com.Hamalog.service.auth;

import com.Hamalog.domain.events.member.MemberDeletedEvent;
import com.Hamalog.domain.member.Member;
import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.logging.SensitiveDataMasker;
import com.Hamalog.repository.member.MemberRepository;
import java.time.LocalDateTime;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 회원 탈퇴 관련 서비스
 * 회원 삭제 및 관련 데이터 정리의 책임을 담당합니다.
 */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
@Slf4j
public class MemberDeletionService {

    private final MemberRepository memberRepository;
    private final AuthenticationService authenticationService;
    private final LoginSessionService loginSessionService;
    private final MemberCacheService memberCacheService;
    private final ApplicationEventPublisher eventPublisher;

    /**
     * 회원을 삭제합니다.
     * 관련된 모든 데이터를 함께 삭제하고, 토큰을 무효화합니다.
     *
     * @param loginId 삭제할 회원의 로그인 ID
     * @param token 현재 사용 중인 토큰 (블랙리스트 등록용)
     * @throws CustomException 회원을 찾을 수 없는 경우
     */
    @Transactional(rollbackFor = {Exception.class})
    public void deleteMember(String loginId, String token) {
        // 1. 즉시 토큰 무효화 (신청 시점 차단)
        if (authenticationService.isValidTokenFormat(token)) {
            authenticationService.blacklistToken(token);
            log.info("[AUTH] Token blacklisted immediately during member deletion - loginId: {}",
                SensitiveDataMasker.maskEmail(loginId));
        }

        // 2. 회원 조회 및 검증
        Member member = memberRepository.findByLoginId(loginId)
                .orElseThrow(() -> new CustomException(ErrorCode.MEMBER_NOT_FOUND));

        if (member.isDeletionScheduled()) {
            log.info("[AUTH] Member deletion already scheduled - loginId: {}", SensitiveDataMasker.maskEmail(loginId));
            return;
        }

        // 3. 탈퇴 예약 (30일 후 삭제)
        LocalDateTime now = LocalDateTime.now();
        member.scheduleDeletion(now, 30);

        // 3-1. 모든 기기에서 로그아웃 (refresh token 폐기 + access token 즉시 차단)
        loginSessionService.endAllSessions(member.getMemberId());

        // 4. 캐시 무효화
        Long memberId = member.getMemberId();
        memberCacheService.evictByLoginId(loginId, memberId);
        memberCacheService.evictByMemberId(memberId);

        log.info("[AUTH] Member deletion scheduled - loginId: {}, memberId: {}, dueAt: {}",
            SensitiveDataMasker.maskEmail(loginId),
            SensitiveDataMasker.maskUserId(memberId),
            member.getDeletionDueAt());

        // 5. 이벤트 발행 (추가 후처리용)
        eventPublisher.publishEvent(new MemberDeletedEvent(loginId, token, memberId));
    }
}

package com.Hamalog.service.auth;

import com.Hamalog.domain.member.Member;
import com.Hamalog.logging.SensitiveDataMasker;
import com.Hamalog.repository.member.MemberRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * 탈퇴 예약된 회원의 실제 삭제를 수행하는 스케줄러 서비스.
 * 30일 경과 시 데이터 삭제 및 계정 제거.
 *
 * <p>이 메서드는 트랜잭션을 열지 않으므로 회원마다 {@link MemberDataPurgeService#purge} 가 따로 커밋한다.
 * 예전에는 한 트랜잭션으로 묶여 있어 한 명이 FK 오류로 실패하면(롤백 전용 표시) 그날 지울 회원 전체가 롤백됐다.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class MemberDeletionSchedulerService {

    private final MemberRepository memberRepository;
    private final MemberDataPurgeService memberDataPurgeService;
    private final Clock clock;

    @Scheduled(cron = "0 0 3 * * *") // 매일 03:00 실행
    public void purgeScheduledMembers() {
        // 실행 시각(cron)은 실제 시각이지만 '탈퇴 예정일이 지났는지'는 업무 시각으로 본다 (로컬 시계로 30일 뒤 확인 가능)
        LocalDateTime now = LocalDateTime.now(clock);
        List<Member> targets = memberRepository.findAllByDeletionScheduledTrueAndDeletionDueAtBefore(now);

        for (Member member : targets) {
            Long memberId = member.getMemberId();
            try {
                if (memberDataPurgeService.purgeIfStillDue(memberId, now)) {
                    log.info("[DELETION] Member purged - loginId: {}, memberId: {}",
                        SensitiveDataMasker.maskEmail(member.getLoginId()),
                        SensitiveDataMasker.maskUserId(memberId));
                }
            } catch (Exception e) {
                log.error("[DELETION_ERROR] Failed to purge memberId={} : {}", memberId, e.getMessage(), e);
            }
        }
    }
}

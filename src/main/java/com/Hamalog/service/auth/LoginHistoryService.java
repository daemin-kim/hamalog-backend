package com.Hamalog.service.auth;

import com.Hamalog.domain.member.Member;
import com.Hamalog.domain.security.LoginHistory;
import com.Hamalog.domain.security.LoginHistory.LoginStatus;
import com.Hamalog.dto.auth.response.LoginHistoryListResponse;
import com.Hamalog.dto.auth.response.LoginHistoryResponse;
import com.Hamalog.repository.member.MemberRepository;
import com.Hamalog.repository.security.LoginHistoryRepository;
import com.Hamalog.security.DeviceNameParser;
import com.Hamalog.security.DeviceNameParser.DeviceInfo;
import com.Hamalog.security.LoginClient;
import java.time.LocalDateTime;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 로그인 기록 (성공·실패) 조회·보관 (gaps G-I3·G-I4)
 *
 * <p>성공 행은 세션이기도 하다 — 세션 생성·종료는 {@link LoginSessionService}.
 * 보관 기간(기본 90일)이 지난 기록은 매일 지우되, 아직 살아 있는 세션 행은 남긴다.
 */
@Service
@Transactional(readOnly = true)
@Slf4j
public class LoginHistoryService {

    /** 로그인 기록 화면 상단 요약: 최근 7일 실패 횟수 */
    static final int RECENT_FAILURE_DAYS = 7;

    private final LoginHistoryRepository loginHistoryRepository;
    private final MemberRepository memberRepository;
    private final int retentionDays;

    public LoginHistoryService(
            LoginHistoryRepository loginHistoryRepository,
            MemberRepository memberRepository,
            @Value("${hamalog.security.login-history.retention-days:90}") int retentionDays) {
        this.loginHistoryRepository = loginHistoryRepository;
        this.memberRepository = memberRepository;
        this.retentionDays = retentionDays;
    }

    /**
     * 로그인 실패 기록 (비밀번호 틀림). 없는 이메일이면 남기지 않는다 (회원이 없어 볼 사람이 없다).
     *
     * <p>로그인 트랜잭션 밖에서 부른다 ({@link AuthenticationService#authenticateAndGenerateToken} 은 트랜잭션 없이 돈다) —
     * 그러면 이 메서드가 짧은 트랜잭션을 열고 바로 커밋하므로 로그인이 실패해도 기록이 남고, 커넥션도 하나만 쓴다.
     * (예전 REQUIRES_NEW 는 로그인 트랜잭션이 쥔 커넥션 위에 하나를 더 잡았다.) 바깥 트랜잭션 안에서 부르면 거기에 참여한다.
     */
    @Transactional(rollbackFor = {Exception.class})
    public void recordLoginFailure(String loginId, LoginClient client, String failureReason) {
        Member member = memberRepository.findByLoginId(loginId).orElse(null);
        if (member == null) {
            log.debug("Login failure for unknown loginId, IP: {}", client.ipAddress());
            return;
        }

        DeviceInfo device = DeviceNameParser.parse(client.userAgent(), client.clientHeader());
        loginHistoryRepository.save(LoginHistory.builder()
                .member(member)
                .ipAddress(client.ipAddress())
                .userAgent(client.userAgent())
                .deviceType(device.type())
                .deviceName(device.name())
                .loginStatus(LoginStatus.FAILED)
                .failureReason(failureReason)
                .build());
        log.warn("Login failure recorded for member: {}, reason: {}", member.getMemberId(), failureReason);
    }

    /**
     * 로그인 기록 조회 (보관 기간 안, 최신순, 페이지네이션) + 최근 7일 실패 횟수
     */
    public LoginHistoryListResponse getLoginHistory(Long memberId, int page, int size) {
        if (size > 100) size = 100;
        if (size < 1) size = 10;
        if (page < 0) page = 0;

        LocalDateTime now = LocalDateTime.now();
        Pageable pageable = PageRequest.of(page, size);
        Page<LoginHistory> historyPage = loginHistoryRepository
                .findByMember_MemberIdAndLoginTimeGreaterThanEqualOrderByLoginTimeDescLoginHistoryIdDesc(
                        memberId, now.minusDays(retentionDays), pageable);
        long recentFailedCount = loginHistoryRepository.countByStatusSince(
                memberId, LoginStatus.FAILED, now.minusDays(RECENT_FAILURE_DAYS));

        Page<LoginHistoryResponse> responsePage = historyPage.map(LoginHistoryResponse::from);
        return LoginHistoryListResponse.from(responsePage, recentFailedCount, retentionDays);
    }

    /**
     * 보관 기간이 지난 로그인 기록 정리 (매일 04:10). 살아 있는 세션 행은 남긴다.
     */
    @Scheduled(cron = "0 10 4 * * *")
    @Transactional(rollbackFor = {Exception.class})
    public int purgeExpiredHistory() {
        LocalDateTime now = LocalDateTime.now();
        int deleted = loginHistoryRepository.deleteExpiredHistory(now.minusDays(retentionDays), now);
        if (deleted > 0) {
            log.info("[SECURITY] 보관 기간({}일)이 지난 로그인 기록 {}건 삭제", retentionDays, deleted);
        }
        return deleted;
    }
}

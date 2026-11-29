package com.Hamalog.service.auth;

import com.Hamalog.domain.member.Member;
import com.Hamalog.dto.auth.response.LoginResponse;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.exception.StatusCustomException;
import com.Hamalog.logging.SensitiveDataMasker;
import com.Hamalog.repository.member.MemberRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 탈퇴 취소 (유예 기간 중 계정 복구)
 *
 * <p>정책 (hamalog-app ux/screens/auth.md §2-1, D11/G6): 탈퇴를 신청한 회원은 유예 기간(30일) 동안 로그인할 수 없다
 * (403 ACCOUNT_DELETION_SCHEDULED). 본인 확인을 마친 로그인(이메일 비밀번호·카카오·Apple 토큰)에는 1회용 복구 토큰
 * (5분, {@link AccountRestoreTokenStore})을 주고, 앱이 그 토큰으로 이 API 를 부르면 탈퇴 예약을 취소하고
 * 로그인 응답(새 세션)을 준다. 토큰만으로 복구하므로 비밀번호·소셜 토큰을 다시 받지 않는다.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class AccountRestoreService {

    private final AccountRestoreTokenStore accountRestoreTokenStore;
    private final MemberRepository memberRepository;
    private final AuthenticationService authenticationService;

    /**
     * 복구 토큰으로 탈퇴 예약을 취소하고 로그인한다.
     *
     * @param restoreToken 403 ACCOUNT_DELETION_SCHEDULED 의 details.restoreToken
     * @return 로그인 응답 (/auth/login 과 같음)
     * @throws StatusCustomException 401 RESTORE_TOKEN_INVALID (만료·재사용·위조, 이미 복구함, 그 사이 계정이 삭제됨)
     */
    @Transactional(rollbackFor = {Exception.class})
    public LoginResponse restore(String restoreToken) {
        Long memberId = accountRestoreTokenStore.consume(restoreToken).orElseThrow(AccountRestoreService::invalidToken);
        // 최종 삭제(MemberDataPurgeService.purgeIfStillDue)와 같은 행 잠금 — 둘이 동시에 같은 회원을 다루지 않는다
        Member member = memberRepository.findByIdForUpdate(memberId).orElseThrow(AccountRestoreService::invalidToken);
        if (!member.isDeletionScheduled()) {
            // 이미 복구했다 (같은 회원의 다른 복구 토큰) → 탈퇴 상태와 무관한 로그인 수단으로 쓰이지 않게 거절
            throw invalidToken();
        }

        member.cancelDeletion();
        log.info("[AUTH] 탈퇴 예약 취소 (계정 복구) - memberId: {}", SensitiveDataMasker.maskUserId(memberId));
        return authenticationService.issueLoginTokens(member);
    }

    private static StatusCustomException invalidToken() {
        return new StatusCustomException(ErrorCode.RESTORE_TOKEN_INVALID, HttpStatus.UNAUTHORIZED);
    }
}

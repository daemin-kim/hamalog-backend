package com.Hamalog.service.auth;

import com.Hamalog.domain.member.Member;
import com.Hamalog.dto.auth.request.PasswordChangeRequest;
import com.Hamalog.dto.auth.request.ProfileUpdateRequest;
import com.Hamalog.dto.auth.response.MemberProfileResponse;
import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.DetailedCustomException;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.exception.member.MemberNotFoundException;
import com.Hamalog.repository.member.MemberRepository;
import com.Hamalog.service.security.LoginAttemptService;
import com.Hamalog.service.security.LoginAttemptService.AttemptKey;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
@Slf4j
public class MemberProfileService {

    private final MemberRepository memberRepository;
    private final PasswordEncoder passwordEncoder;
    private final MemberConsentService memberConsentService;
    private final LoginSessionService loginSessionService;
    private final LoginAttemptService loginAttemptService;

    /**
     * 회원 프로필 조회
     */
    public MemberProfileResponse getProfile(Long memberId) {
        log.info("회원 프로필 조회 - memberId: {}", memberId);

        Member member = memberRepository.findById(memberId)
                .orElseThrow(MemberNotFoundException::new);

        return MemberProfileResponse.from(member, memberConsentService.getConsent(member.getMemberId()));
    }

    /**
     * 로그인 ID로 회원 프로필 조회
     */
    public MemberProfileResponse getProfileByLoginId(String loginId) {
        log.debug("회원 프로필 조회 - loginId: {}", com.Hamalog.logging.SensitiveDataMasker.maskEmail(loginId));

        Member member = memberRepository.findByLoginId(loginId)
                .orElseThrow(MemberNotFoundException::new);

        return MemberProfileResponse.from(member, memberConsentService.getConsent(member.getMemberId()));
    }

    /**
     * 회원 프로필 수정
     */
    @Transactional(rollbackFor = {Exception.class})
    public MemberProfileResponse updateProfile(Long memberId, ProfileUpdateRequest request) {
        log.info("회원 프로필 수정 시작 - memberId: {}", memberId);

        if (request.hasNoUpdates()) {
            throw new CustomException(ErrorCode.NO_PROFILE_UPDATE_DATA);
        }

        Member member = memberRepository.findById(memberId)
                .orElseThrow(MemberNotFoundException::new);

        member.updateProfile(
                request.name(),
                request.nickName(),
                request.phoneNumber(),
                request.birth()
        );

        log.info("회원 프로필 수정 완료 - memberId: {}", memberId);
        return MemberProfileResponse.from(member, memberConsentService.getConsent(member.getMemberId()));
    }

    /**
     * 비밀번호 변경. 바꾸면 이 기기(currentSessionId)만 남기고 다른 기기의 세션을 모두 끝낸다.
     *
     * <p>현재 비밀번호 확인은 회원별로 센다 ({@link LoginAttemptService} PASSWORD_CHANGE, 기본 15분 5회 → 15분 잠금,
     * 키 {@code pwchange:<memberId>}). 로그인 잠금과 같은 방식으로 비밀번호를 확인하기 전에 시도 1회를 예약하므로, 잠긴 동안은
     * BCrypt 확인 없이 429. 예전에는 횟수 제한이 없어 access token 하나로 현재 비밀번호를 끝없이 추측할 수 있었다
     * (2026-11 보안 점검: 40번 틀린 뒤 41번째에 맞혀 변경).
     *
     * <p><b>잠그는 실패(5번째)에서는 이 요청의 세션도 끝낸다</b> — 비밀번호를 모르는 채 access token 만 가진 쪽(탈취된 토큰)이
     * 계속 쓰지 못하게. 응답은 429 PASSWORD_CHANGE_TEMPORARILY_LOCKED(details.retryAfterMinutes, Retry-After)이고 이 기기의
     * access·refresh token 은 바로 401 이 된다 (앱은 로그인 화면으로). 세션 종료를 커밋하려고 잠금 예외로는 롤백하지 않는다
     * (그 시점에는 아무것도 바꾸지 않았다).
     *
     * @param currentSessionId 요청을 보낸 세션 (access token 의 sid)
     * @throws CustomException PASSWORD_CONFIRM_MISMATCH, INVALID_CURRENT_PASSWORD, SAME_AS_CURRENT_PASSWORD (400)
     * @throws DetailedCustomException 429 PASSWORD_CHANGE_TEMPORARILY_LOCKED
     */
    @Transactional(rollbackFor = {Exception.class}, noRollbackFor = {DetailedCustomException.class})
    public void changePassword(Long memberId, String currentSessionId, PasswordChangeRequest request) {
        log.info("비밀번호 변경 시작 - memberId: {}", memberId);

        // 새 비밀번호 확인 일치 검증 (시도 횟수를 쓰지 않는다)
        if (!request.isPasswordConfirmed()) {
            throw new CustomException(ErrorCode.PASSWORD_CONFIRM_MISMATCH);
        }

        AttemptKey attemptKey = AttemptKey.passwordChange(memberId);
        long attempt = loginAttemptService.reserveAttempt(attemptKey);

        Member member = memberRepository.findById(memberId)
                .orElseThrow(MemberNotFoundException::new);

        // 현재 비밀번호 확인
        if (!passwordEncoder.matches(request.currentPassword(), member.getPassword())) {
            recordWrongCurrentPassword(memberId, currentSessionId, attemptKey, attempt);
            throw new CustomException(ErrorCode.INVALID_CURRENT_PASSWORD);
        }
        loginAttemptService.recordSuccess(attemptKey);

        // 새 비밀번호가 현재와 같은지 확인
        if (passwordEncoder.matches(request.newPassword(), member.getPassword())) {
            throw new CustomException(ErrorCode.SAME_AS_CURRENT_PASSWORD);
        }

        // 비밀번호 변경
        String encodedNewPassword = passwordEncoder.encode(request.newPassword());
        member.changePassword(encodedNewPassword);
        int endedSessions = loginSessionService.endOtherSessionsAfterCredentialChange(memberId, currentSessionId);

        log.info("비밀번호 변경 완료 - memberId: {}, 종료한 다른 세션: {}", memberId, endedSessions);
    }

    /** 현재 비밀번호가 틀림 → 횟수 기록. 이번 실패로 잠기면 이 요청의 세션을 끝내고 429 를 그대로 던진다 */
    private void recordWrongCurrentPassword(Long memberId, String currentSessionId, AttemptKey attemptKey, long attempt) {
        try {
            loginAttemptService.recordFailure(attemptKey, attempt);
        } catch (DetailedCustomException locked) {
            loginSessionService.endCurrentSession(memberId, currentSessionId);
            log.warn("[SECURITY] 비밀번호 변경: 현재 비밀번호 반복 실패로 잠금 + 이 세션 종료 - memberId: {}", memberId);
            throw locked;
        }
    }
}

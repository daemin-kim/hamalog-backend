package com.Hamalog.service.auth;

import com.Hamalog.domain.member.Member;
import com.Hamalog.dto.auth.request.SignupRequest;
import com.Hamalog.dto.auth.response.EmailCheckResponse;
import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.repository.member.MemberRepository;
import com.Hamalog.security.LoginIds;
import java.time.Clock;
import java.time.LocalDateTime;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 회원 등록 관련 서비스
 * 회원가입, 회원 정보 검증 등의 책임을 담당합니다.
 */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
@Slf4j
public class MemberRegistrationService {

    private final MemberRepository memberRepository;
    private final PasswordEncoder passwordEncoder;
    private final MemberConsentService memberConsentService;
    private final Clock clock;

    /**
     * 새 회원을 등록하고 약관 동의를 함께 기록합니다. 동의 기록에 실패하면 가입도 롤백됩니다.
     *
     * @param request 회원가입 요청 정보
     * @throws CustomException 이미 존재하는 회원인 경우 DUPLICATE_MEMBER, 소셜 로그인 내부 도메인 RESERVED_EMAIL_DOMAIN,
     *                         필수 약관 미동의 TERMS_REQUIRED_NOT_AGREED, 약관 버전 불일치 TERMS_VERSION_MISMATCH
     */
    @Transactional(rollbackFor = {Exception.class})
    public void registerMember(SignupRequest request) {
        validateMemberRegistration(request);

        Member member = createMemberFromRequest(request);
        // IDENTITY 키라 save 가 바로 INSERT 한다 → 아래 조회가 방금 넣은 행을 본다
        memberRepository.save(member);
        rejectIfDbEquivalentToSocialLoginId(member);
        memberConsentService.recordConsent(member, request.agreements(), "agreements.");

        log.info("[REGISTRATION] New member registered - loginId: {}",
            maskEmail(request.loginId()));
    }

    /**
     * 이미 가입된 로그인 ID(이메일)인지 확인합니다. 2단계 로그인 화면에서 쓴다.
     * 가입 API 가 중복이면 409 를 주므로 이 값이 추가로 노출하는 정보는 없다.
     *
     * @throws CustomException RESERVED_EMAIL_DOMAIN (소셜 로그인 내부 도메인 — 이메일로 가입·로그인할 수 없는 주소)
     */
    public EmailCheckResponse checkLoginIdExists(String loginId) {
        rejectReservedLoginId(loginId);
        return EmailCheckResponse.from(memberRepository.existsByLoginId(loginId));
    }

    /**
     * 회원가입 요청을 검증합니다.
     *
     * @param request 검증할 회원가입 요청
     * @throws CustomException 소셜 로그인 내부 도메인(RESERVED_EMAIL_DOMAIN), 이미 존재하는 회원(DUPLICATE_MEMBER)
     */
    private void validateMemberRegistration(SignupRequest request) {
        rejectReservedLoginId(request.loginId());
        if (memberRepository.findByLoginId(request.loginId()).isPresent()) {
            throw new CustomException(ErrorCode.DUPLICATE_MEMBER);
        }
    }

    /**
     * 소셜 로그인 회원의 내부 loginId(…@oauth2.internal)로는 이메일 가입을 받지 않는다.
     * 받으면 그 소셜 사용자의 첫 로그인이 가입자(비밀번호를 아는 사람)의 계정으로 이어질 수 있었다.
     */
    private void rejectReservedLoginId(String loginId) {
        if (LoginIds.isReservedSocialLoginId(loginId)) {
            log.warn("[SECURITY] 소셜 로그인 내부 도메인으로 가입·확인 시도 거절");
            throw new CustomException(ErrorCode.RESERVED_EMAIL_DOMAIN);
        }
    }

    /**
     * 예약 도메인 이중 확인 (DB 기준): 방금 넣은 행을 같은 로컬 부분의 소셜 내부 ID({@code <로컬>@oauth2.internal})로
     * 찾을 수 있으면 DB 콜레이션이 둘을 같다고 보는 것이다 → 거절하고 가입 트랜잭션을 롤백한다.
     * 문자열 검사({@link LoginIds#isReservedSocialLoginId})는 자바 정규형이라 MySQL {@code utf8mb4_unicode_ci} 의 규칙
     * (결합 라틴 글자 U+0363~036F 가 a·e·i·o·u… 와 같음 등)을 다 따라가지 못한다. 그런 ID 로 먼저 가입해 두면 그 소셜(당시 카카오·Apple)
     * 사용자의 첫 로그인이 409 로 막혔다 (2026-11 보안 점검, {@code kakao_<id>@oauth2.ͥnternal}). 요청 형식이 ASCII 만 받아
     * 지금은 오지 않는 경우지만, 형식 검사를 거치지 않는 호출도 같은 결과가 되도록 DB 로 한 번 더 본다.
     */
    private void rejectIfDbEquivalentToSocialLoginId(Member saved) {
        String loginId = saved.getLoginId();
        int at = loginId.lastIndexOf('@');
        if (at <= 0) {
            return;
        }
        // 같은 로컬 부분의 실제 소셜 회원(예: kakao_1@oauth2.internal 과 kakao_1@example.com)과 헷갈리지 않게 방금 넣은 행인지 본다
        String socialForm = loginId.substring(0, at + 1) + LoginIds.SOCIAL_INTERNAL_DOMAIN;
        boolean sameRow = memberRepository.findMemberIdByLoginId(socialForm)
                .filter(id -> id.equals(saved.getMemberId()))
                .isPresent();
        if (sameRow) {
            log.warn("[SECURITY] 소셜 로그인 내부 ID 와 DB 에서 같은 로그인 ID 로 가입 시도 거절");
            throw new CustomException(ErrorCode.RESERVED_EMAIL_DOMAIN);
        }
    }

    /**
     * SignupRequest로부터 Member 엔티티를 생성합니다.
     *
     * @param request 회원가입 요청
     * @return 생성된 Member 엔티티
     */
    private Member createMemberFromRequest(SignupRequest request) {
        return Member.builder()
                .loginId(request.loginId())
                .password(passwordEncoder.encode(request.password()))
                .name(request.name())
                .nickName(request.nickName())
                .phoneNumber(request.phoneNumber())
                .birth(request.birth())
                .createdAt(LocalDateTime.now(clock))
                .build();
    }

    /**
     * 이메일 마스킹 처리
     */
    private String maskEmail(String email) {
        if (email == null || !email.contains("@")) {
            return "***";
        }
        String[] parts = email.split("@");
        String local = parts[0];
        if (local.length() <= 2) {
            return "**@" + parts[1];
        }
        return local.substring(0, 2) + "***@" + parts[1];
    }
}

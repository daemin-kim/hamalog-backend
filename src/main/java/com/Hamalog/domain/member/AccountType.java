package com.Hamalog.domain.member;

/**
 * 회원 계정 종류 (가입 경로)
 *
 * <p>앱의 마이 > 로그인 정보 화면이 이 값으로 이메일 계정/카카오 계정을 구분한다.
 * 비밀번호 변경·재설정은 EMAIL 계정만 대상이다.
 */
public enum AccountType {
    /** 이메일 + 비밀번호로 가입한 계정 */
    EMAIL,
    /** 카카오 로그인으로 가입한 계정 (이름·휴대폰·생년월일을 받지 않는다) */
    KAKAO,
    /** Apple로 로그인(iOS)으로 가입한 계정 (휴대폰·생년월일을 받지 않고, 이름·이메일은 Apple 이 첫 인증 때만 준다) */
    APPLE,
    /** Google 로그인으로 가입한 계정 (Google sub 로 식별, 휴대폰·생년월일을 받지 않고 이름·이메일은 Google ID 토큰에서) */
    GOOGLE
}

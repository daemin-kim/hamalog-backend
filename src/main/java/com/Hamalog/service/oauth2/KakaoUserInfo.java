package com.Hamalog.service.oauth2;

/**
 * 카카오 사용자 정보 ({@code GET /v2/user/me}) 중 하마로그가 쓰는 값
 *
 * @param kakaoId  카카오 회원번호
 * @param nickname 카카오 프로필 닉네임 (사용자가 제공에 동의하지 않았으면 null)
 */
public record KakaoUserInfo(long kakaoId, String nickname) {}

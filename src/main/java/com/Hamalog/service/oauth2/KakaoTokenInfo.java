package com.Hamalog.service.oauth2;

/**
 * 카카오 액세스 토큰 정보 ({@code GET /v1/user/access_token_info})
 *
 * @param kakaoId   토큰 주인의 카카오 회원번호
 * @param appId     토큰을 발급한 카카오 앱 ID
 * @param expiresIn 남은 유효 시간(초)
 */
public record KakaoTokenInfo(long kakaoId, long appId, long expiresIn) {}

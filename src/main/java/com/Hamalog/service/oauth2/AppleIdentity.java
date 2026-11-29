package com.Hamalog.service.oauth2;

/**
 * 검증을 마친 Apple identity token 에서 꺼낸 사용자 정보
 *
 * @param sub          Apple 사용자 고유 ID (앱 팀 단위로 고정, 회원 식별에 쓴다)
 * @param email        이메일 (첫 인증 이후엔 없을 수 있고, '이메일 가리기'면 privaterelay.appleid.com 주소)
 * @param privateEmail 이메일 가리기(비공개 릴레이) 주소인지
 */
public record AppleIdentity(String sub, String email, boolean privateEmail) {}

package com.Hamalog.service.oauth2;

/**
 * 검증을 마친 Google ID 토큰에서 꺼낸 사용자 정보
 *
 * @param sub   Google 계정 고유 ID (바뀌지 않고 재사용되지 않는다 — 회원 식별에 쓴다)
 * @param email Google 계정 이메일 (email_verified=true 확인 뒤). 연락 이메일로만 저장하고 식별·계정 연결에는 쓰지 않는다
 * @param name  표시 이름 (profile 범위, 없으면 null)
 */
public record GoogleIdentity(String sub, String email, String name) {}

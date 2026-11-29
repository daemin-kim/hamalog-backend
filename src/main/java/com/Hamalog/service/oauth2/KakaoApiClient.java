package com.Hamalog.service.oauth2;

/**
 * 카카오 API 클라이언트
 *
 * <p>네트워크 호출을 이 인터페이스 뒤로 숨겨 테스트에서 가짜 구현으로 바꿀 수 있게 한다.
 * 구현은 실패를 {@link com.Hamalog.exception.CustomException} 으로 바꿔 던진다:
 * 토큰 무효(카카오 4xx) → KAKAO_TOKEN_INVALID, 카카오 서버 오류·응답 형식 이상 → KAKAO_API_ERROR,
 * 연결·응답 시간 초과 → EXTERNAL_API_TIMEOUT.
 */
public interface KakaoApiClient {

    /** 토큰을 발급한 앱 ID 와 토큰 주인의 회원번호 조회 */
    KakaoTokenInfo fetchTokenInfo(String kakaoAccessToken);

    /** 토큰 주인의 사용자 정보 조회 */
    KakaoUserInfo fetchUserInfo(String kakaoAccessToken);
}

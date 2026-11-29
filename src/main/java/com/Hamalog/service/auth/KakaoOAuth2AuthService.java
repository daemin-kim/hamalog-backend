package com.Hamalog.service.auth;

import com.Hamalog.config.KakaoLoginProperties;
import com.Hamalog.domain.member.Member;
import com.Hamalog.dto.auth.response.LoginResponse;
import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.service.oauth2.KakaoApiClient;
import com.Hamalog.service.oauth2.KakaoMemberService;
import com.Hamalog.service.oauth2.KakaoTokenInfo;
import com.Hamalog.service.oauth2.KakaoUserInfo;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 카카오 앱(네이티브 SDK) 로그인 서비스
 *
 * <p>앱이 카카오 SDK 로 받은 액세스 토큰을 하마로그 토큰(AccessToken + RefreshToken)으로 바꾼다.
 * <ol>
 *   <li>토큰 정보 조회 → 하마로그 카카오 앱({@code hamalog.oauth2.kakao.app-id})에서 발급된 토큰인지 확인</li>
 *   <li>사용자 정보 조회 → 토큰 주인과 같은 회원번호인지 확인</li>
 *   <li>회원 조회·생성 후 /auth/login 과 같은 응답 발급</li>
 * </ol>
 *
 * <p>카카오 API 를 기다리는 동안 DB 커넥션을 잡지 않도록 이 클래스는 트랜잭션을 열지 않는다.
 * 회원 생성과 토큰 발급은 각 서비스의 트랜잭션에서 처리된다.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class KakaoOAuth2AuthService {

    private final KakaoApiClient kakaoApiClient;
    private final KakaoMemberService kakaoMemberService;
    private final AuthenticationService authenticationService;
    private final KakaoLoginProperties kakaoLoginProperties;

    /**
     * 카카오 액세스 토큰으로 로그인(없으면 가입)합니다.
     *
     * @param kakaoAccessToken 앱이 카카오 SDK 로 받은 액세스 토큰
     * @return /auth/login 과 같은 로그인 응답
     * @throws CustomException KAKAO_LOGIN_NOT_CONFIGURED(앱 ID 미설정), KAKAO_TOKEN_INVALID(다른 앱 토큰·무효 토큰),
     *                         KAKAO_API_ERROR / EXTERNAL_API_TIMEOUT(카카오 장애)
     */
    public LoginResponse loginWithKakaoAccessToken(String kakaoAccessToken) {
        Long expectedAppId = kakaoLoginProperties.getAppId();
        if (expectedAppId == null) {
            log.error("[KAKAO_LOGIN] hamalog.oauth2.kakao.app-id(KAKAO_APP_ID) 가 설정되지 않아 토큰 로그인을 거부합니다");
            throw new CustomException(ErrorCode.KAKAO_LOGIN_NOT_CONFIGURED);
        }

        KakaoTokenInfo tokenInfo = kakaoApiClient.fetchTokenInfo(kakaoAccessToken);
        if (tokenInfo.appId() != expectedAppId) {
            // 다른 카카오 앱에서 발급된 토큰 (토큰 재사용 공격 또는 앱 설정 오류)
            log.warn("[KAKAO_LOGIN] 다른 앱에서 발급된 카카오 토큰 거부 - appId: {}", tokenInfo.appId());
            throw new CustomException(ErrorCode.KAKAO_TOKEN_INVALID);
        }

        KakaoUserInfo userInfo = kakaoApiClient.fetchUserInfo(kakaoAccessToken);
        if (userInfo.kakaoId() != tokenInfo.kakaoId()) {
            log.warn("[KAKAO_LOGIN] 토큰 정보와 사용자 정보의 회원번호가 다릅니다");
            throw new CustomException(ErrorCode.KAKAO_TOKEN_INVALID);
        }

        Member member = kakaoMemberService.findOrCreate(userInfo.kakaoId(), userInfo.nickname());
        return authenticationService.issueLoginTokens(member);
    }
}

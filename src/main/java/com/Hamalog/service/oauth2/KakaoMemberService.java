package com.Hamalog.service.oauth2;

import com.Hamalog.domain.member.AccountType;
import com.Hamalog.domain.member.Member;
import com.Hamalog.security.LoginIds;
import com.Hamalog.validation.ValidNickname;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 카카오 계정 회원 조회·생성
 *
 * <p>웹 OAuth2 로그인({@link KakaoOAuth2UserService})과 앱 SDK 토큰 로그인
 * ({@link com.Hamalog.service.auth.KakaoOAuth2AuthService})이 같은 규칙으로 회원을 만든다.
 * 카카오 가입자는 이름·휴대폰·생년월일을 받지 않으므로 null 로 둔다 (가짜 값을 채우지 않는다).
 * 기존 계정을 이어받는 규칙과 첫 로그인 동시 요청 처리는 {@link SocialMemberResolver} 가 맡는다.
 *
 * <p>트랜잭션을 열지 않는다: {@link SocialMemberResolver} 가 조회·저장·이어받기를 단계마다 짧은 트랜잭션으로 한다
 * (바깥에서 트랜잭션·영속성 컨텍스트를 열어 두면 단계마다 커넥션을 하나 더 잡아 동시 요청 때 풀이 바닥난다).
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class KakaoMemberService {

    /** 카카오 닉네임을 그대로 쓸 수 없을 때의 기본 닉네임. 앱은 이 값이면 닉네임 설정 화면을 띄운다. */
    public static final String DEFAULT_NICKNAME = "카카오유저";

    private static final Pattern NICKNAME_PATTERN = Pattern.compile(ValidNickname.REGEX);

    private final SocialMemberResolver socialMemberResolver;
    private final Clock clock;

    /**
     * 카카오 회원번호로 만든 내부 로그인 ID. 기존 회원과의 호환을 위해 형식을 바꾸지 않는다.
     */
    public static String toLoginId(long kakaoId) {
        return "kakao_" + kakaoId + "@" + LoginIds.SOCIAL_INTERNAL_DOMAIN;
    }

    /**
     * 카카오 회원을 찾고, 없으면 만든다.
     *
     * <p>조회·저장·이어받기는 {@link SocialMemberResolver} 가 단계마다 짧은 트랜잭션으로 한다 (첫 로그인 동시 요청 대비).
     *
     * @param kakaoId        카카오 회원번호
     * @param kakaoNickname  카카오 프로필 닉네임 (없으면 null)
     * @return 저장된 회원
     * @throws com.Hamalog.exception.CustomException 409 SOCIAL_ACCOUNT_CONFLICT (같은 loginId 의 이메일 가입 계정 등)
     */
    public Member findOrCreate(long kakaoId, String kakaoNickname) {
        String loginId = toLoginId(kakaoId);
        return socialMemberResolver.findOrCreate(
                loginId, AccountType.KAKAO, () -> newMember(loginId, kakaoNickname, LocalDateTime.now(clock)), Member::normalizeKakaoAccount);
    }

    /**
     * 카카오 닉네임이 하마로그 닉네임 규칙(한글·영문·숫자 1~10자)에 맞으면 그대로, 아니면 기본 닉네임.
     * 공백·이모지가 섞인 닉네임을 잘라 붙이면 어색한 값이 되므로, 사용자가 앱에서 새로 정하게 한다.
     */
    static String resolveNickname(String kakaoNickname) {
        if (kakaoNickname == null) {
            return DEFAULT_NICKNAME;
        }
        String trimmed = kakaoNickname.strip();
        return NICKNAME_PATTERN.matcher(trimmed).matches() ? trimmed : DEFAULT_NICKNAME;
    }

    private static Member newMember(String loginId, String kakaoNickname, LocalDateTime createdAt) {
        return Member.builder()
                .loginId(loginId)
                .password(SocialMemberResolver.OAUTH2_PASSWORD_MARKER)
                .accountType(AccountType.KAKAO)
                .nickName(resolveNickname(kakaoNickname))
                .createdAt(createdAt)
                .build();
    }
}

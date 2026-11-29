package com.Hamalog.service.oauth2;

import com.Hamalog.domain.member.AccountType;
import com.Hamalog.domain.member.Member;
import com.Hamalog.logging.SensitiveDataMasker;
import com.Hamalog.repository.member.MemberRepository;
import com.Hamalog.validation.ValidNickname;
import java.time.LocalDateTime;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 카카오 계정 회원 조회·생성
 *
 * <p>웹 OAuth2 로그인({@link KakaoOAuth2UserService})과 앱 SDK 토큰 로그인
 * ({@link com.Hamalog.service.auth.KakaoOAuth2AuthService})이 같은 규칙으로 회원을 만든다.
 * 카카오 가입자는 이름·휴대폰·생년월일을 받지 않으므로 null 로 둔다 (가짜 값을 채우지 않는다).
 */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
@Slf4j
public class KakaoMemberService {

    /** 카카오 닉네임을 그대로 쓸 수 없을 때의 기본 닉네임. 앱은 이 값이면 닉네임 설정 화면을 띄운다. */
    public static final String DEFAULT_NICKNAME = "카카오유저";

    /** 비밀번호 로그인을 막는 표식. BCrypt 해시 형식이 아니라 어떤 비밀번호와도 일치하지 않는다. */
    static final String OAUTH2_PASSWORD_MARKER = "{oauth2}";

    private static final Pattern NICKNAME_PATTERN = Pattern.compile(ValidNickname.REGEX);

    private final MemberRepository memberRepository;

    /**
     * 카카오 회원번호로 만든 내부 로그인 ID. 기존 회원과의 호환을 위해 형식을 바꾸지 않는다.
     */
    public static String toLoginId(long kakaoId) {
        return "kakao_" + kakaoId + "@oauth2.internal";
    }

    /**
     * 카카오 회원을 찾고, 없으면 만든다.
     *
     * @param kakaoId        카카오 회원번호
     * @param kakaoNickname  카카오 프로필 닉네임 (없으면 null)
     * @return 저장된 회원
     */
    @Transactional(rollbackFor = {Exception.class})
    public Member findOrCreate(long kakaoId, String kakaoNickname) {
        String loginId = toLoginId(kakaoId);
        return memberRepository.findByLoginId(loginId)
                .map(this::normalize)
                .orElseGet(() -> create(loginId, kakaoNickname));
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

    private Member normalize(Member member) {
        member.normalizeKakaoAccount();
        return member;
    }

    private Member create(String loginId, String kakaoNickname) {
        Member member = Member.builder()
                .loginId(loginId)
                .password(OAUTH2_PASSWORD_MARKER)
                .accountType(AccountType.KAKAO)
                .nickName(resolveNickname(kakaoNickname))
                .createdAt(LocalDateTime.now())
                .build();
        Member saved = memberRepository.save(member);
        log.info("[KAKAO] 새 카카오 회원 생성 - loginId: {}", SensitiveDataMasker.maskEmail(loginId));
        return saved;
    }
}

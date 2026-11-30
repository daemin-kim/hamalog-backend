package com.Hamalog.service.oauth2;

import com.Hamalog.domain.member.AccountType;
import com.Hamalog.domain.member.Member;
import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.repository.member.MemberRepository;
import com.Hamalog.security.LoginIds;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Apple 계정 회원 조회·생성·상태 변경
 *
 * <p>회원은 Apple sub 로 식별한다 (이메일은 가림 주소일 수 있고 첫 인증 이후엔 오지 않는다).
 * 이름·이메일은 Apple 이 첫 인증 때만 주므로 비어 있을 때만 채운다 (G-A3).
 *
 * <p>클래스 단위 트랜잭션을 두지 않는다: {@link #findOrCreate} 는 {@link SocialMemberResolver} 가 단계마다 짧은
 * 트랜잭션을 연다 (바깥에서 트랜잭션·영속성 컨텍스트를 열어 두면 단계마다 커넥션을 하나 더 잡아 동시 요청 때 풀이 바닥난다).
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class AppleMemberService {

    /** Apple 회원의 기본 닉네임. 앱은 이 값이면 닉네임 설정 화면을 띄운다 (Apple 이 준 이름을 기본값으로) */
    public static final String DEFAULT_NICKNAME = "애플유저";

    /** Apple sub 형식 (예: 001234.0b1c2d...e5f.0123). 내부 loginId 의 이메일 local-part(64자) 안에 들어가야 한다 */
    private static final Pattern SUB_PATTERN = Pattern.compile("^[A-Za-z0-9._-]{1,58}$");
    private static final int NAME_MAX_LENGTH = 15;

    private final MemberRepository memberRepository;
    private final SocialMemberResolver socialMemberResolver;
    private final Clock clock;

    /**
     * Apple sub 로 만든 내부 로그인 ID (카카오와 같은 형식)
     *
     * @throws CustomException APPLE_TOKEN_INVALID (예상하지 못한 sub 형식)
     */
    public static String toLoginId(String appleSub) {
        if (appleSub == null || !SUB_PATTERN.matcher(appleSub).matches()) {
            throw new CustomException(ErrorCode.APPLE_TOKEN_INVALID);
        }
        return "apple_" + appleSub + "@" + LoginIds.SOCIAL_INTERNAL_DOMAIN;
    }

    /**
     * Apple 회원을 찾고, 없으면 만든다. 이름·이메일은 비어 있을 때만 채운다.
     *
     * @param identity 검증된 identity token 정보
     * @param fullName 앱이 첫 인증에서 받은 이름 (없으면 null)
     * @throws com.Hamalog.exception.CustomException 409 SOCIAL_ACCOUNT_CONFLICT (이어받을 수 없는 기존 계정)
     */
    public Member findOrCreate(AppleIdentity identity, String fullName) {
        String loginId = toLoginId(identity.sub());
        String name = normalizeName(fullName);
        return socialMemberResolver.findOrCreate(
                loginId, AccountType.APPLE, () -> newMember(loginId, name, identity.email(), LocalDateTime.now(clock)),
                member -> member.fillSocialProfileIfAbsent(name, identity.email()));
    }

    /**
     * 탈퇴 때 폐기할 Apple refresh token 보관
     */
    @Transactional(rollbackFor = {Exception.class})
    public void saveAppleRefreshToken(Long memberId, String appleRefreshToken) {
        memberRepository.findById(memberId).ifPresent(member -> member.updateAppleRefreshToken(appleRefreshToken));
    }

    /**
     * Apple 이메일 전달 상태 변경 (email-disabled / email-enabled 알림)
     */
    @Transactional(rollbackFor = {Exception.class})
    public void updateEmailDelivery(Long memberId, boolean enabled) {
        memberRepository.findById(memberId).ifPresent(member -> member.updateEmailDelivery(enabled, LocalDateTime.now(clock)));
    }

    /**
     * Apple sub 로 회원 조회. 형식이 이상한 sub 는 우리 회원일 수 없으므로 empty.
     */
    @Transactional(readOnly = true)
    public Optional<Member> findBySub(String appleSub) {
        if (appleSub == null || !SUB_PATTERN.matcher(appleSub).matches()) {
            return Optional.empty();
        }
        return memberRepository.findByLoginId(toLoginId(appleSub));
    }

    /** "  김 하마  " → "김 하마", 15자 초과는 자른다, 비면 null */
    static String normalizeName(String fullName) {
        if (fullName == null || fullName.isBlank()) {
            return null;
        }
        String trimmed = fullName.strip().replaceAll("\\s+", " ");
        return truncateGraphemes(trimmed, NAME_MAX_LENGTH);
    }

    /** 보이는 글자(grapheme) 기준으로 자른다 (이모지·결합 문자를 반으로 자르지 않는다, 회원 이름 한도와 같은 규칙) */
    private static String truncateGraphemes(String text, int max) {
        if (com.Hamalog.validation.TextLength.fits(text, max)) {
            return text;
        }
        java.text.BreakIterator iterator = java.text.BreakIterator.getCharacterInstance(java.util.Locale.ROOT);
        iterator.setText(text);
        int end = 0;
        for (int i = 0; i < max; i++) {
            int next = iterator.next();
            if (next == java.text.BreakIterator.DONE
                    || next > max * com.Hamalog.validation.TextLength.MAX_UTF16_UNITS_PER_GRAPHEME) {
                break;
            }
            end = next;
        }
        return text.substring(0, end).strip();
    }

    private static Member newMember(String loginId, String name, String email, LocalDateTime createdAt) {
        return Member.builder()
                .loginId(loginId)
                .password(SocialMemberResolver.OAUTH2_PASSWORD_MARKER)
                .accountType(AccountType.APPLE)
                .nickName(DEFAULT_NICKNAME)
                .name(name)
                .email(email)
                .createdAt(createdAt)
                .build();
    }
}

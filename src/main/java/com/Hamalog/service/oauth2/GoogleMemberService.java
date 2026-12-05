package com.Hamalog.service.oauth2;

import com.Hamalog.domain.member.AccountType;
import com.Hamalog.domain.member.Member;
import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.security.LoginIds;
import com.Hamalog.validation.TextLength;
import java.text.BreakIterator;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Locale;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * Google 계정 회원 조회·생성
 *
 * <p>회원은 Google {@code sub} 로만 식별한다 (내부 loginId {@code google_<sub>@oauth2.internal}).
 * <b>이메일로 기존 계정을 찾거나 잇지 않는다</b>: Google 이메일이 이메일 가입 회원의 loginId 와 같아도 그 계정에 로그인되지 않고
 * 별도의 GOOGLE 회원이 생긴다 (예전 카카오·Apple 과 같은 규칙 — 이메일만으로 남의 계정에 들어가거나, 미리 만든 계정을 떠안지 않게).
 * 이름·이메일은 비어 있을 때만 채운다 (사용자가 앱에서 고친 이름을 다음 로그인이 덮지 않게). 휴대폰·생년월일은 받지 않는다.
 * 기존 계정을 이어받는 규칙과 첫 로그인 동시 요청 처리는 {@link SocialMemberResolver} 가 맡는다.
 *
 * <p>트랜잭션을 열지 않는다: {@link SocialMemberResolver} 가 단계마다 짧은 트랜잭션을 연다.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class GoogleMemberService {

    /** Google 회원의 기본 닉네임. 앱은 이 값이면 닉네임 설정 화면을 띄운다 (Google 이 준 이름을 기본값으로) */
    public static final String DEFAULT_NICKNAME = "구글유저";

    /**
     * Google sub 형식. 지금은 숫자 21자리지만 Google 은 "최대 255자 ASCII" 로만 정하므로 영문·숫자·._- 를 받는다.
     * 내부 loginId 의 이메일 local-part(64자, "google_" 포함) 안에 들어가야 한다.
     */
    private static final Pattern SUB_PATTERN = Pattern.compile("^[A-Za-z0-9._-]{1,57}$");
    private static final int NAME_MAX_LENGTH = 15;
    /** member.email 컬럼 길이 */
    private static final int EMAIL_MAX_LENGTH = 255;

    private final SocialMemberResolver socialMemberResolver;
    private final Clock clock;

    /**
     * Google sub 로 만든 내부 로그인 ID
     *
     * @throws CustomException GOOGLE_TOKEN_INVALID (예상하지 못한 sub 형식)
     */
    public static String toLoginId(String googleSub) {
        if (googleSub == null || !SUB_PATTERN.matcher(googleSub).matches()) {
            log.warn("[GOOGLE] 예상하지 못한 sub 형식");
            throw new CustomException(ErrorCode.GOOGLE_TOKEN_INVALID);
        }
        return "google_" + googleSub + "@" + LoginIds.SOCIAL_INTERNAL_DOMAIN;
    }

    /**
     * Google 회원을 찾고, 없으면 만든다. 이름·이메일은 비어 있을 때만 채운다.
     *
     * @param identity 검증된 ID 토큰 정보
     * @throws CustomException 409 SOCIAL_ACCOUNT_CONFLICT (같은 내부 loginId 의 비밀번호 계정·다른 종류 계정 — 이어받지 않는다)
     */
    public Member findOrCreate(GoogleIdentity identity) {
        String loginId = toLoginId(identity.sub());
        String name = normalizeName(identity.name());
        String email = identity.email() != null && identity.email().length() <= EMAIL_MAX_LENGTH ? identity.email() : null;
        return socialMemberResolver.findOrCreate(
                loginId, AccountType.GOOGLE, () -> newMember(loginId, name, email, LocalDateTime.now(clock)),
                member -> member.fillSocialProfileIfAbsent(name, email));
    }

    /** "  김 하마  " → "김 하마", 보이는 글자 15자 초과는 자른다, 비면 null (회원 이름 한도와 같은 규칙) */
    static String normalizeName(String fullName) {
        if (fullName == null || fullName.isBlank()) {
            return null;
        }
        String trimmed = fullName.strip().replaceAll("\\s+", " ");
        return truncateGraphemes(trimmed, NAME_MAX_LENGTH);
    }

    /** 보이는 글자(grapheme) 기준으로 자른다 (이모지·결합 문자를 반으로 자르지 않는다) */
    private static String truncateGraphemes(String text, int max) {
        if (TextLength.fits(text, max)) {
            return text;
        }
        BreakIterator iterator = BreakIterator.getCharacterInstance(Locale.ROOT);
        iterator.setText(text);
        int end = 0;
        for (int i = 0; i < max; i++) {
            int next = iterator.next();
            if (next == BreakIterator.DONE || next > max * TextLength.MAX_UTF16_UNITS_PER_GRAPHEME) {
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
                .accountType(AccountType.GOOGLE)
                .nickName(DEFAULT_NICKNAME)
                .name(name)
                .email(email)
                .createdAt(createdAt)
                .build();
    }
}

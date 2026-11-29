package com.Hamalog.service.oauth2;

import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.oauth2.client.userinfo.DefaultOAuth2UserService;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserRequest;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 웹 OAuth2 로그인(Spring Security oauth2Login)용 카카오 사용자 로더
 * 회원 조회·생성 규칙은 {@link KakaoMemberService} 와 앱 SDK 로그인이 공유한다.
 */
@Service
public class KakaoOAuth2UserService extends DefaultOAuth2UserService {

    private static final Logger log = LoggerFactory.getLogger(KakaoOAuth2UserService.class);

    protected final KakaoMemberService kakaoMemberService;

    public KakaoOAuth2UserService(KakaoMemberService kakaoMemberService) {
        this.kakaoMemberService = kakaoMemberService;
    }

    @Override
    @Transactional(rollbackFor = {Exception.class})
    public OAuth2User loadUser(OAuth2UserRequest userRequest) throws OAuth2AuthenticationException {
        if (!"kakao".equalsIgnoreCase(userRequest.getClientRegistration().getRegistrationId())) {
            throw new OAuth2AuthenticationException(new OAuth2Error("invalid_request"),
                    "지원하지 않는 OAuth2 제공자입니다: " + userRequest.getClientRegistration().getRegistrationId());
        }

        OAuth2User oAuth2User = super.loadUser(userRequest);
        createOrUpdateMemberFromKakao(oAuth2User);
        return oAuth2User;
    }

    protected void createOrUpdateMemberFromKakao(OAuth2User oAuth2User) {
        Map<String, Object> attributes = safeAsMap(oAuth2User.getAttributes(), "root attributes");

        Long kakaoId = safeAsLong(attributes.get("id"), "id")
                .orElseThrow(() -> new OAuth2AuthenticationException(new OAuth2Error("invalid_user_info"),
                        "카카오 사용자 정보에 'id' 값이 없습니다."));

        Map<String, Object> kakaoAccount = safeAsMap(attributes.get("kakao_account"), "kakao_account");
        Map<String, Object> profile = safeAsMap(kakaoAccount.get("profile"), "profile");

        String nickname = safeAsString(profile.get("nickname")).orElse(null);

        createOrUpdateMember(kakaoId, nickname);
    }

    protected void createOrUpdateMember(Long kakaoId, String nickname) {
        kakaoMemberService.findOrCreate(kakaoId, nickname);
    }

    protected Map<String, Object> safeAsMap(Object obj, String fieldName) {
        if (obj instanceof Map<?, ?> map) {
            java.util.Map<String, Object> result = new java.util.HashMap<>();
            for (java.util.Map.Entry<?, ?> entry : map.entrySet()) {
                Object k = entry.getKey();
                if (k instanceof String key) {
                    result.put(key, entry.getValue());
                }
            }
            return result;
        }
        if (obj == null) {
            return Map.of();
        }
        log.debug("Expected '{}' to be a Map but was {} — treating as empty.", fieldName, obj.getClass().getName());
        return Map.of();
    }

    protected Optional<String> safeAsString(Object obj) {
        if (obj == null) return Optional.empty();
        if (obj instanceof String s) return Optional.of(s);
        return Optional.ofNullable(String.valueOf(obj));
    }

    protected Optional<Long> safeAsLong(Object obj, String fieldName) {
        if (obj == null) return Optional.empty();
        if (obj instanceof Number n) return Optional.of(n.longValue());
        if (obj instanceof String s) {
            try {
                return Optional.of(Long.parseLong(s));
            } catch (NumberFormatException e) {
                log.warn("Field '{}' expected to be numeric but was string '{}'", fieldName, s);
                return Optional.empty();
            }
        }
        log.warn("Field '{}' expected to be numeric but was {}", fieldName, obj.getClass().getName());
        return Optional.empty();
    }

    @SuppressWarnings("unused")
    protected Optional<Boolean> safeAsBoolean(Object obj) {
        if (obj == null) return Optional.empty();
        if (obj instanceof Boolean b) return Optional.of(b);
        if (obj instanceof String s) return Optional.of(Boolean.parseBoolean(s));
        return Optional.empty();
    }
}

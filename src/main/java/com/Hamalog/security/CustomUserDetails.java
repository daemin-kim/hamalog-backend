package com.Hamalog.security;

import com.Hamalog.domain.member.Member;
import java.util.Collection;
import java.util.Collections;
import lombok.Getter;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

@Getter
public class CustomUserDetails implements UserDetails {

    private final Member member;

    /** 요청을 보낸 로그인 세션 ID (access token 의 sid 클레임). 세션 도입 전 토큰이면 null */
    private final String sessionId;

    public CustomUserDetails(Member member) {
        this(member, null);
    }

    public CustomUserDetails(Member member, String sessionId) {
        this.member = member;
        this.sessionId = sessionId;
    }

    /** 같은 회원, 다른 세션으로 인증된 주체 */
    public CustomUserDetails withSessionId(String sessionId) {
        return new CustomUserDetails(member, sessionId);
    }

    /**
     * 회원 ID 반환 (편의 메서드)
     */
    public Long getMemberId() {
        return member.getMemberId();
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return Collections.emptyList();
    }

    @Override
    public String getPassword() {
        return member.getPassword();
    }

    @Override
    public String getUsername() {
        return member.getLoginId();
    }

    @Override
    public boolean isAccountNonExpired() {
        return true;
    }

    @Override
    public boolean isAccountNonLocked() {
        return true;
    }

    @Override
    public boolean isCredentialsNonExpired() {
        return true;
    }

    /**
     * 탈퇴 유예 중인 계정은 비활성. 이메일 로그인(비밀번호 확인 뒤)·JWT 필터가 403 ACCOUNT_DELETION_SCHEDULED 로 막는다.
     */
    @Override
    public boolean isEnabled() {
        return !member.isDeletionScheduled();
    }
}

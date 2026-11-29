package com.Hamalog.support;

import com.Hamalog.domain.member.Member;
import com.Hamalog.security.CurrentPrincipalArgumentResolver;
import com.Hamalog.security.CustomUserDetails;
import java.time.LocalDate;
import java.time.LocalDateTime;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;

/**
 * 컨트롤러 단위 테스트(standalone MockMvc)용 인증 주체.
 *
 * <p>운영과 같은 {@link CurrentPrincipalArgumentResolver} 를 쓰고, JWT 필터가 하던 일(SecurityContext 에 주체를 넣기)만
 * 대신한다. 테스트가 끝나면 {@link #signOut()} 으로 비운다.
 */
public final class TestPrincipals {

    private TestPrincipals() {
    }

    /** standalone MockMvc 의 setCustomArgumentResolvers 에 넣는 실제 리졸버 */
    public static HandlerMethodArgumentResolver resolver() {
        return new CurrentPrincipalArgumentResolver();
    }

    public static CustomUserDetails principal(Long memberId, String loginId, String sessionId) {
        Member member = Member.builder()
                .memberId(memberId)
                .loginId(loginId)
                .password("encoded")
                .name("사용자")
                .phoneNumber("01012345678")
                .nickName("테스터")
                .birth(LocalDate.of(1990, 1, 1))
                .createdAt(LocalDateTime.now())
                .build();
        return new CustomUserDetails(member, sessionId);
    }

    /** memberId 회원으로 로그인한 상태 (loginId = member{id}@example.com, 세션 sid-{id}) */
    public static CustomUserDetails signIn(Long memberId) {
        return signIn(principal(memberId, "member" + memberId + "@example.com", "sid-" + memberId));
    }

    public static CustomUserDetails signIn(CustomUserDetails principal) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));
        return principal;
    }

    public static void signOut() {
        SecurityContextHolder.clearContext();
    }
}

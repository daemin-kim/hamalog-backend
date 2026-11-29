package com.Hamalog.service.sideEffect;

import com.Hamalog.domain.member.Member;
import com.Hamalog.domain.sideEffect.SideEffect;
import com.Hamalog.domain.sideEffect.SystemSideEffect;
import java.time.LocalDate;
import java.time.LocalDateTime;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * 증상 서비스 단위 테스트용 엔티티 생성 도우미 (ID 를 직접 넣는다)
 */
final class SideEffectTestFixtures {

    private SideEffectTestFixtures() {
    }

    static Member member(long memberId) {
        Member member = Member.builder()
                .loginId("member" + memberId + "@hamalog.com")
                .password("encoded")
                .name("회원" + memberId)
                .nickName("닉" + memberId)
                .phoneNumber("01000000000")
                .birth(LocalDate.of(1990, 1, 1))
                .createdAt(LocalDateTime.now())
                .build();
        ReflectionTestUtils.setField(member, "memberId", memberId);
        return member;
    }

    static SideEffect system(SystemSideEffect definition, long sideEffectId) {
        SideEffect sideEffect = SideEffect.system(definition);
        ReflectionTestUtils.setField(sideEffect, "sideEffectId", sideEffectId);
        return sideEffect;
    }

    static SideEffect custom(Member owner, String name, long sideEffectId) {
        SideEffect sideEffect = SideEffect.custom(owner, name);
        ReflectionTestUtils.setField(sideEffect, "sideEffectId", sideEffectId);
        return sideEffect;
    }

    static SideEffect custom(Member owner, String name, long sideEffectId, LocalDateTime createdAt) {
        SideEffect sideEffect = custom(owner, name, sideEffectId);
        ReflectionTestUtils.setField(sideEffect, "createdAt", createdAt);
        return sideEffect;
    }
}

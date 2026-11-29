package com.Hamalog.domain.events.member;

/**
 * 회원 탈퇴 접수 이벤트
 *
 * <p>탈퇴를 접수한 트랜잭션이 커밋된 뒤 할 일(Apple 토큰 폐기 - {@code AppleTokenRevocationHandler})을 위해
 * {@code MemberDeletionService} 가 Spring 이벤트로 발행한다. 저장하지 않으며, 토큰·로그인 ID 같은 개인정보는 싣지 않는다.
 * (액세스 토큰 차단·세션 종료는 {@code MemberDeletionService} 가 트랜잭션 안에서 바로 한다)
 */
public final class MemberDeletedEvent {

    private final Long memberId;

    public MemberDeletedEvent(Long memberId) {
        this.memberId = memberId;
    }

    public Long getMemberId() {
        return memberId;
    }

    @Override
    public String toString() {
        return "MemberDeletedEvent{memberId=" + memberId + "}";
    }
}

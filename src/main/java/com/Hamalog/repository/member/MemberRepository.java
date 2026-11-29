package com.Hamalog.repository.member;

import com.Hamalog.domain.member.Member;
import jakarta.persistence.LockModeType;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MemberRepository extends JpaRepository<Member, Long> {
    Optional<Member> findByLoginId(String loginId);
    boolean existsByLoginId(String loginId);

    /**
     * 회원 행 잠금 읽기 (SELECT … FOR UPDATE). 탈퇴 취소와 최종 삭제가 같은 회원을 동시에 다루지 않게 한다.
     * 쓰기 트랜잭션 안에서만 부를 수 있다.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT m FROM Member m WHERE m.memberId = :memberId")
    Optional<Member> findByIdForUpdate(@Param("memberId") Long memberId);
    List<Member> findAllByDeletionScheduledTrueAndDeletionDueAtBefore(LocalDateTime threshold);
}

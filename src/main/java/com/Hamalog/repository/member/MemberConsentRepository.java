package com.Hamalog.repository.member;

import com.Hamalog.domain.member.MemberConsent;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * 회원 약관 동의 Repository
 */
public interface MemberConsentRepository extends JpaRepository<MemberConsent, Long> {

    Optional<MemberConsent> findByMember_MemberId(Long memberId);

    // 회원 최종 삭제
    @Modifying
    @Query("DELETE FROM MemberConsent c WHERE c.member.memberId = :memberId")
    int deleteByMemberId(@Param("memberId") Long memberId);
}

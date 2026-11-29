package com.Hamalog.repository.member;

import com.Hamalog.domain.member.MemberConsent;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * 회원 약관 동의 Repository
 */
public interface MemberConsentRepository extends JpaRepository<MemberConsent, Long> {

    Optional<MemberConsent> findByMember_MemberId(Long memberId);
}

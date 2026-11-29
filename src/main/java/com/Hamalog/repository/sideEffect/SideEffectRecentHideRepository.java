package com.Hamalog.repository.sideEffect;

import com.Hamalog.domain.sideEffect.SideEffectRecentHide;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SideEffectRecentHideRepository extends JpaRepository<SideEffectRecentHide, Long> {

    // 회원이 최근 목록에서 숨긴 증상 전체
    List<SideEffectRecentHide> findByMember_MemberId(Long memberId);

    // 회원·증상별 숨김 정보
    Optional<SideEffectRecentHide> findByMember_MemberIdAndSideEffect_SideEffectId(Long memberId, Long sideEffectId);

    // 회원 탈퇴 시 일괄 삭제
    @Modifying
    @Query("DELETE FROM SideEffectRecentHide h WHERE h.member.memberId = :memberId")
    void deleteByMemberId(@Param("memberId") Long memberId);
}

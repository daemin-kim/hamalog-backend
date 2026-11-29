package com.Hamalog.repository.hama;

import com.Hamalog.domain.hama.MissionCompletion;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MissionCompletionRepository extends JpaRepository<MissionCompletion, Long> {

    // 기간(하루)의 달성 기록 - 중복 지급 확인과 하루 상한 계산
    List<MissionCompletion> findByMemberIdAndPeriodKey(Long memberId, String periodKey);

    // 회원 탈퇴 시 삭제
    @Modifying
    @Query("DELETE FROM MissionCompletion c WHERE c.memberId = :memberId")
    void deleteByMemberId(@Param("memberId") Long memberId);
}

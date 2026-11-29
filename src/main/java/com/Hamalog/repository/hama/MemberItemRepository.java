package com.Hamalog.repository.hama;

import com.Hamalog.domain.hama.MemberItem;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MemberItemRepository extends JpaRepository<MemberItem, Long> {

    // 구매한 아이템 (기본 아이템은 행이 없음)
    List<MemberItem> findByMemberId(Long memberId);

    // 회원 탈퇴 시 삭제
    @Modifying
    @Query("DELETE FROM MemberItem i WHERE i.memberId = :memberId")
    void deleteByMemberId(@Param("memberId") Long memberId);
}

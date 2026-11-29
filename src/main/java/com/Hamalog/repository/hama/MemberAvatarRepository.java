package com.Hamalog.repository.hama;

import com.Hamalog.domain.hama.MemberAvatar;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MemberAvatarRepository extends JpaRepository<MemberAvatar, Long> {

    // 회원 탈퇴 시 삭제
    @Modifying
    @Query("DELETE FROM MemberAvatar a WHERE a.memberId = :memberId")
    void deleteByMemberId(@Param("memberId") Long memberId);
}

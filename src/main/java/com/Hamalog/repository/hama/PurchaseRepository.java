package com.Hamalog.repository.hama;

import com.Hamalog.domain.hama.Purchase;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PurchaseRepository extends JpaRepository<Purchase, Long> {

    // 같은 멱등 키 재요청 확인
    Optional<Purchase> findByMemberIdAndIdempotencyKey(Long memberId, String idempotencyKey);

    // 회원 탈퇴 시 삭제
    @Modifying
    @Query("DELETE FROM Purchase p WHERE p.memberId = :memberId")
    void deleteByMemberId(@Param("memberId") Long memberId);
}

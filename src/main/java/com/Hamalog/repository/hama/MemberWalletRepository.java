package com.Hamalog.repository.hama;

import com.Hamalog.domain.hama.MemberWallet;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MemberWalletRepository extends JpaRepository<MemberWallet, Long>, MemberWalletCustomRepository {

    // 회원 단위 코인 요청 직렬화 (SELECT … FOR UPDATE)
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT w FROM MemberWallet w WHERE w.memberId = :memberId")
    Optional<MemberWallet> findByIdForUpdate(@Param("memberId") Long memberId);

    // 회원 탈퇴 시 삭제
    @Modifying
    @Query("DELETE FROM MemberWallet w WHERE w.memberId = :memberId")
    void deleteByMemberId(@Param("memberId") Long memberId);
}

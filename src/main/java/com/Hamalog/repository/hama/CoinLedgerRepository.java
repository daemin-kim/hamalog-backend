package com.Hamalog.repository.hama;

import com.Hamalog.domain.hama.CoinLedger;
import com.Hamalog.domain.hama.CoinLedgerType;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CoinLedgerRepository extends JpaRepository<CoinLedger, Long> {

    // 코인 내역 첫 페이지 (최신순)
    List<CoinLedger> findByMemberIdOrderByCoinLedgerIdDesc(Long memberId, Pageable pageable);

    // 코인 내역 다음 페이지 (커서 = 이전 페이지 마지막 ID, 그보다 작은 것)
    List<CoinLedger> findByMemberIdAndCoinLedgerIdLessThanOrderByCoinLedgerIdDesc(
            Long memberId, Long cursor, Pageable pageable);

    // 점 배지: 마지막으로 본 뒤(그때의 마지막 내역 ID 이후) 지급된 보상
    boolean existsByMemberIdAndTypeAndCoinLedgerIdGreaterThan(Long memberId, CoinLedgerType type, Long coinLedgerId);

    boolean existsByMemberIdAndType(Long memberId, CoinLedgerType type);

    // 보상 연출: 마지막으로 본 뒤 지급된 보상 (오래된 순)
    List<CoinLedger> findByMemberIdAndTypeAndCoinLedgerIdGreaterThanOrderByCoinLedgerIdAsc(
            Long memberId, CoinLedgerType type, Long coinLedgerId, Pageable pageable);

    // 보상 연출: 하마씨 화면을 본 적 없으면 오늘(논리적 날짜) 지급된 보상만 (오래된 순)
    List<CoinLedger> findByMemberIdAndTypeAndCreatedAtGreaterThanEqualOrderByCoinLedgerIdAsc(
            Long memberId, CoinLedgerType type, LocalDateTime since, Pageable pageable);

    // 점 배지 기준점: 회원의 마지막 내역
    Optional<CoinLedger> findTopByMemberIdOrderByCoinLedgerIdDesc(Long memberId);

    // 회원 탈퇴 시 삭제
    @Modifying
    @Query("DELETE FROM CoinLedger l WHERE l.memberId = :memberId")
    void deleteByMemberId(@Param("memberId") Long memberId);
}

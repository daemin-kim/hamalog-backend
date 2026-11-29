package com.Hamalog.repository.sideEffect;

import com.Hamalog.domain.idClass.SideEffectSideEffectRecordId;
import com.Hamalog.domain.sideEffect.SideEffectSideEffectRecord;
import com.Hamalog.dto.sideEffect.projection.SideEffectUsageProjection;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SideEffectSideEffectRecordRepository extends JpaRepository<SideEffectSideEffectRecord, SideEffectSideEffectRecordId> {

    // 부작용 기록 ID로 연관된 모든 부작용 조회
    @Query("SELECT ssr FROM SideEffectSideEffectRecord ssr " +
           "JOIN FETCH ssr.sideEffect " +
           "WHERE ssr.sideEffectRecord.sideEffectRecordId = :recordId")
    List<SideEffectSideEffectRecord> findBySideEffectRecordIdWithSideEffect(@Param("recordId") Long recordId);

    // 부작용 기록 ID로 연관 데이터 삭제
    @Modifying
    @Query("DELETE FROM SideEffectSideEffectRecord ssr WHERE ssr.sideEffectRecord.sideEffectRecordId = :recordId")
    void deleteBySideEffectRecordId(@Param("recordId") Long recordId);

    // 여러 부작용 기록 ID로 연관된 모든 부작용 배치 조회 (N+1 문제 해결)
    @Query("SELECT ssr FROM SideEffectSideEffectRecord ssr " +
           "JOIN FETCH ssr.sideEffect " +
           "WHERE ssr.sideEffectRecord.sideEffectRecordId IN :recordIds")
    List<SideEffectSideEffectRecord> findByRecordIdsWithSideEffect(@Param("recordIds") List<Long> recordIds);

    // 회원이 특정 시각 이후 기록한 증상별 마지막 기록 시각 (최근 증상 목록용)
    @Query("SELECT new com.Hamalog.dto.sideEffect.projection.SideEffectUsageProjection(" +
           "ssr.sideEffectId, MAX(r.createdAt)) " +
           "FROM SideEffectSideEffectRecord ssr JOIN ssr.sideEffectRecord r " +
           "WHERE r.member.memberId = :memberId AND r.createdAt >= :since " +
           "GROUP BY ssr.sideEffectId")
    List<SideEffectUsageProjection> findLastUsedSince(@Param("memberId") Long memberId,
                                                      @Param("since") LocalDateTime since);

    // 회원 탈퇴 시 해당 회원 기록의 증상 항목 일괄 삭제 (기록 삭제 전에 호출)
    @Modifying
    @Query("DELETE FROM SideEffectSideEffectRecord ssr WHERE ssr.sideEffectRecordId IN " +
           "(SELECT r.sideEffectRecordId FROM SideEffectRecord r WHERE r.member.memberId = :memberId)")
    void deleteByMemberId(@Param("memberId") Long memberId);

    // 기간 내 회원의 증상 항목을 기록·증상과 함께 한 번에 조회 (하루 로그·리포트, [startAt, endBefore))
    @Query("SELECT ssr FROM SideEffectSideEffectRecord ssr " +
           "JOIN FETCH ssr.sideEffectRecord r " +
           "JOIN FETCH ssr.sideEffect " +
           "WHERE r.member.memberId = :memberId " +
           "AND r.createdAt >= :startAt AND r.createdAt < :endBefore")
    List<SideEffectSideEffectRecord> findWithRecordByMemberIdAndCreatedAtRange(
            @Param("memberId") Long memberId,
            @Param("startAt") LocalDateTime startAt,
            @Param("endBefore") LocalDateTime endBefore
    );
}

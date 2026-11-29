package com.Hamalog.repository.sideEffect;

import com.Hamalog.domain.sideEffect.SideEffectRecord;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SideEffectRecordRepository extends JpaRepository<SideEffectRecord, Long> {
    
    // Efficient batch delete for member deletion
    @Modifying
    @Query("DELETE FROM SideEffectRecord ser WHERE ser.member.memberId = :memberId")
    void deleteByMemberId(@Param("memberId") Long memberId);

    /**
     * 약을 지울 때 그 약에 연결된 증상 기록의 연결만 끊는다 (기록은 남김). 운영 MySQL 은 FK ON DELETE SET NULL(V1)이지만
     * Hibernate 가 만든 로컬·테스트 스키마에는 없어서 명시적으로 끊는다.
     */
    @Modifying(flushAutomatically = true)
    @Query("UPDATE SideEffectRecord ser SET ser.linkedMedicationSchedule = null "
            + "WHERE ser.linkedMedicationSchedule.medicationScheduleId = :scheduleId")
    int unlinkMedicationSchedule(@Param("scheduleId") Long scheduleId);

    // 회원별 부작용 기록 목록 조회 (페이징, 최신순)
    @EntityGraph(attributePaths = {"member"})
    Page<SideEffectRecord> findByMember_MemberIdOrderByCreatedAtDesc(Long memberId, Pageable pageable);

    // 내 데이터 내보내기: 회원의 증상 기록을 오래된 순으로 나눠 읽기
    org.springframework.data.domain.Slice<SideEffectRecord> findByMember_MemberIdOrderByCreatedAtAsc(
            Long memberId, Pageable pageable);

    // 부작용 기록 단건 조회 (회원 검증용)
    @Query("SELECT ser FROM SideEffectRecord ser " +
           "JOIN FETCH ser.member " +
           "WHERE ser.sideEffectRecordId = :recordId")
    Optional<SideEffectRecord> findByIdWithMember(@Param("recordId") Long recordId);

    // 부작용 기록이 특정 회원의 것인지 확인
    @Query("SELECT CASE WHEN COUNT(ser) > 0 THEN true ELSE false END " +
           "FROM SideEffectRecord ser " +
           "WHERE ser.sideEffectRecordId = :recordId AND ser.member.memberId = :memberId")
    boolean existsByIdAndMemberId(@Param("recordId") Long recordId, @Param("memberId") Long memberId);

    // 기간 내 증상 기록 시각 (홈 캘린더·연속 기록일. 논리적 날짜 변환은 서비스에서)
    @Query("SELECT ser.createdAt FROM SideEffectRecord ser " +
           "WHERE ser.member.memberId = :memberId " +
           "AND ser.createdAt >= :startAt AND ser.createdAt < :endBefore")
    List<LocalDateTime> findCreatedAtsByMemberId(
            @Param("memberId") Long memberId,
            @Param("startAt") LocalDateTime startAt,
            @Param("endBefore") LocalDateTime endBefore
    );

    // 회원의 증상 기록이 하나라도 있는지 (홈 첫 방문 판단)
    boolean existsByMember_MemberId(Long memberId);

    // 기간 내 증상 기록 목록 (페이징, 최신순, [startAt, endBefore))
    @Query(value = "SELECT ser FROM SideEffectRecord ser " +
                   "WHERE ser.member.memberId = :memberId " +
                   "AND ser.createdAt >= :startAt AND ser.createdAt < :endBefore " +
                   "ORDER BY ser.createdAt DESC",
           countQuery = "SELECT COUNT(ser) FROM SideEffectRecord ser " +
                        "WHERE ser.member.memberId = :memberId " +
                        "AND ser.createdAt >= :startAt AND ser.createdAt < :endBefore")
    Page<SideEffectRecord> findByMemberIdAndCreatedAtRange(
            @Param("memberId") Long memberId,
            @Param("startAt") LocalDateTime startAt,
            @Param("endBefore") LocalDateTime endBefore,
            Pageable pageable
    );
}
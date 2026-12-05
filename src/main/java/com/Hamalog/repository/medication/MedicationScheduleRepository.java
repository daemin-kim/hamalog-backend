package com.Hamalog.repository.medication;

import com.Hamalog.domain.medication.MedicationSchedule;
import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MedicationScheduleRepository extends JpaRepository<MedicationSchedule, Long> {

    // N+1 문제 해결: @EntityGraph를 사용하여 Member를 EAGER로 함께 조회
    @EntityGraph(attributePaths = {"member"})
    List<MedicationSchedule> findAllByMember_MemberId(Long memberId);

    // N+1 문제 해결: @EntityGraph를 사용하여 Member를 EAGER로 함께 조회 (페이징)
    @EntityGraph(attributePaths = {"member"})
    Page<MedicationSchedule> findByMember_MemberId(Long memberId, Pageable pageable);
    
    // N+1 문제 해결: 단일 조회 시에도 Member를 함께 조회
    @EntityGraph(attributePaths = {"member"})
    Optional<MedicationSchedule> findById(Long id);

    /**
     * 회원의 스케줄 하나 (소유권 확인 겸 조회 - 쿼리 1번). 없거나 다른 회원의 스케줄이면 비어 있다 → 둘 다 SCHEDULE_NOT_FOUND.
     */
    @EntityGraph(attributePaths = {"member"})
    Optional<MedicationSchedule> findByMedicationScheduleIdAndMember_MemberId(Long medicationScheduleId, Long memberId);

    /** 회원의 스케줄이 있는지 (없거나 남의 것이면 false → SCHEDULE_NOT_FOUND) */
    boolean existsByMedicationScheduleIdAndMember_MemberId(Long medicationScheduleId, Long memberId);

    /** 회원의 스케줄 여러 개 (일괄 기록·그룹 구성, 쿼리 1번). 요청한 ID 중 없거나 남의 것은 빠진다 → 개수로 SCHEDULE_NOT_FOUND */
    List<MedicationSchedule> findAllByMedicationScheduleIdInAndMember_MemberId(
            Collection<Long> medicationScheduleIds, Long memberId);

    /**
     * 스케줄 행 잠금 읽기 (SELECT … FOR UPDATE). 복용 시각 추가·수정이 같은 스케줄에서 동시에 일어나도 시각 개수 상한·
     * 같은 시각 중복 확인이 차례로 되게 한다. 쓰기 트랜잭션 안에서만 부를 수 있다.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT ms FROM MedicationSchedule ms WHERE ms.medicationScheduleId = :id AND ms.member.memberId = :memberId")
    Optional<MedicationSchedule> findByIdAndMemberIdForUpdate(@Param("id") Long id, @Param("memberId") Long memberId);

    // 회원당 스케줄 수 (등록 상한)
    long countByMember_MemberId(Long memberId);

    // 복용 회차 계산용: 복용 중이거나 복용을 끝낸(끝낸 시각을 아는) 스케줄과 복용 시각(삭제된 시각 포함)을 한 번에 조회
    @Query("SELECT DISTINCT ms FROM MedicationSchedule ms " +
           "LEFT JOIN FETCH ms.medicationTimes " +
           "WHERE ms.member.memberId = :memberId AND (ms.isActive = true OR ms.finishedAt IS NOT NULL)")
    List<MedicationSchedule> findDoseTargetsWithTimesByMemberId(@Param("memberId") Long memberId);

    // 회원 최종 삭제용: 엔티티를 올리지 않고 ID 만 (영속성 컨텍스트에 회원을 참조하는 스케줄이 남지 않게)
    @Query("SELECT ms.medicationScheduleId FROM MedicationSchedule ms WHERE ms.member.memberId = :memberId")
    List<Long> findIdsByMemberId(@Param("memberId") Long memberId);

    // 내 데이터 내보내기: 회원의 모든 스케줄 + 복용 시각(삭제·변경된 시각 포함)
    @Query("SELECT DISTINCT ms FROM MedicationSchedule ms LEFT JOIN FETCH ms.medicationTimes "
            + "WHERE ms.member.memberId = :memberId ORDER BY ms.medicationScheduleId")
    List<MedicationSchedule> findAllWithTimesByMemberId(@Param("memberId") Long memberId);

    // 회원 최종 삭제용: 지울 약 사진 파일 이름 (스케줄을 지우기 전에 모아 커밋 후 파일 삭제)
    @Query("SELECT ms.imagePath FROM MedicationSchedule ms WHERE ms.member.memberId = :memberId "
            + "AND ms.imagePath IS NOT NULL AND ms.imagePath <> ''")
    List<String> findImagePathsByMemberId(@Param("memberId") Long memberId);

    // Efficient batch delete for member deletion
    @Modifying
    @Query("DELETE FROM MedicationSchedule ms WHERE ms.member.memberId = :memberId")
    void deleteByMemberId(@Param("memberId") Long memberId);

    // 약 이름으로 검색
    @EntityGraph(attributePaths = {"member"})
    @Query("SELECT ms FROM MedicationSchedule ms " +
           "WHERE ms.member.memberId = :memberId " +
           "AND LOWER(ms.name) LIKE LOWER(CONCAT('%', :keyword, '%'))")
    Page<MedicationSchedule> searchByName(
            @Param("memberId") Long memberId,
            @Param("keyword") String keyword,
            Pageable pageable
    );

    // 활성 상태로 필터링
    @EntityGraph(attributePaths = {"member"})
    Page<MedicationSchedule> findByMember_MemberIdAndIsActive(Long memberId, Boolean isActive, Pageable pageable);
}

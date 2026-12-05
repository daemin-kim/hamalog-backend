package com.Hamalog.repository.medication;

import com.Hamalog.domain.medication.MedicationRecord;
import com.Hamalog.dto.medication.projection.RecordedDoseProjection;
import jakarta.persistence.LockModeType;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MedicationRecordRepository extends JpaRepository<MedicationRecord, Long> {

    // N+1 문제 해결: @EntityGraph를 사용하여 연관된 엔티티들을 함께 조회
    @EntityGraph(attributePaths = {"medicationSchedule", "medicationSchedule.member", "medicationTime"})
    List<MedicationRecord> findAllByMedicationSchedule_MedicationScheduleId(Long medicationScheduleId);
    
    // N+1 문제 해결: 단일 조회 시에도 연관된 엔티티들을 함께 조회
    @EntityGraph(attributePaths = {"medicationSchedule", "medicationSchedule.member", "medicationTime"})
    Optional<MedicationRecord> findById(Long id);

    // 회원의 복약 기록 하나 (기록 스케줄의 회원으로 확인, 쿼리 1번). 없거나 남의 기록이면 비어 있다 → RECORD_NOT_FOUND
    @EntityGraph(attributePaths = {"medicationSchedule", "medicationSchedule.member", "medicationTime"})
    Optional<MedicationRecord> findByMedicationRecordIdAndMedicationSchedule_Member_MemberId(
            Long medicationRecordId, Long memberId);

    // 일괄 수정: 회원의 복약 기록 여러 개 (쿼리 1번). 요청한 ID 중 없거나 남의 것은 빠진다 → 개수로 RECORD_NOT_FOUND
    @EntityGraph(attributePaths = {"medicationSchedule", "medicationSchedule.member", "medicationTime"})
    List<MedicationRecord> findAllByMedicationRecordIdInAndMedicationSchedule_Member_MemberId(
            Collection<Long> medicationRecordIds, Long memberId);

    // 배치 조회: 여러 스케줄의 복약 기록을 한 번에 조회 (ExportService 등에서 사용)
    @Query("SELECT mr FROM MedicationRecord mr " +
           "JOIN FETCH mr.medicationSchedule ms " +
           "JOIN FETCH mr.medicationTime mt " +
           "WHERE ms.medicationScheduleId IN :scheduleIds")
    List<MedicationRecord> findAllByScheduleIds(@Param("scheduleIds") List<Long> scheduleIds);

    // 복용 회차(복약 시간 + 날짜) 기록 존재 여부 (중복 생성 방지)
    boolean existsByMedicationTime_MedicationTimeIdAndScheduledDate(Long medicationTimeId, LocalDate scheduledDate);

    boolean existsByMedicationTime_MedicationTimeId(Long medicationTimeId);

    // 복용 회차 기록 잠금 조회 (SELECT … FOR UPDATE) - 같은 회차 동시 덮어쓰기·취소를 줄 세워 낙관적 락 충돌을 막는다
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT mr FROM MedicationRecord mr " +
           "WHERE mr.medicationTime.medicationTimeId = :medicationTimeId AND mr.scheduledDate = :scheduledDate")
    Optional<MedicationRecord> findDoseRecordForUpdate(
            @Param("medicationTimeId") Long medicationTimeId,
            @Param("scheduledDate") LocalDate scheduledDate);

    // 회원의 기간 내 회차 기록 조회 (논리적 날짜 기준, 날짜를 모르는 과거 기록은 제외)
    @Query("SELECT mr FROM MedicationRecord mr " +
           "JOIN FETCH mr.medicationTime mt " +
           "WHERE mr.medicationSchedule.member.memberId = :memberId " +
           "AND mr.scheduledDate BETWEEN :fromDate AND :toDate")
    List<MedicationRecord> findByMemberIdAndScheduledDateBetween(
            @Param("memberId") Long memberId,
            @Param("fromDate") LocalDate fromDate,
            @Param("toDate") LocalDate toDate
    );

    // 스케줄들의 회차 기록 (전체 회차·누적 복용 횟수: 회차 규칙에 맞는 것만 ScheduleDoseProgress 가 센다)
    @Query("SELECT new com.Hamalog.dto.medication.projection.RecordedDoseProjection(" +
           "mr.medicationSchedule.medicationScheduleId, mr.medicationTime.medicationTimeId, mr.scheduledDate, " +
           "mr.isTakeMedication) " +
           "FROM MedicationRecord mr " +
           "WHERE mr.medicationSchedule.medicationScheduleId IN :scheduleIds AND mr.scheduledDate IS NOT NULL")
    List<RecordedDoseProjection> findRecordedDosesByScheduleIds(@Param("scheduleIds") Collection<Long> scheduleIds);

    // 내 데이터 내보내기: 회원의 복약 기록을 회차 날짜 순으로 나눠 읽기
    @Query("SELECT mr FROM MedicationRecord mr JOIN FETCH mr.medicationTime " +
           "WHERE mr.medicationSchedule.member.memberId = :memberId " +
           "ORDER BY mr.scheduledDate ASC, mr.medicationRecordId ASC")
    org.springframework.data.domain.Slice<MedicationRecord> findForExportByMemberId(
            @Param("memberId") Long memberId, org.springframework.data.domain.Pageable pageable);

    // Efficient batch delete for member deletion (by schedule IDs)
    @Modifying
    @Query("DELETE FROM MedicationRecord mr WHERE mr.medicationSchedule.medicationScheduleId IN :scheduleIds")
    void deleteByScheduleIds(@Param("scheduleIds") List<Long> scheduleIds);

    // 기간 내 복약 기록(먹음·안 먹음)이 있는 회차 날짜 (홈 캘린더·연속 기록일)
    @Query("SELECT DISTINCT mr.scheduledDate FROM MedicationRecord mr " +
           "WHERE mr.medicationSchedule.member.memberId = :memberId " +
           "AND mr.scheduledDate BETWEEN :fromDate AND :toDate")
    List<LocalDate> findRecordedDatesByMemberId(
            @Param("memberId") Long memberId,
            @Param("fromDate") LocalDate fromDate,
            @Param("toDate") LocalDate toDate
    );

    // 회원의 복약 기록이 하나라도 있는지 (홈 첫 방문 판단)
    boolean existsByMedicationSchedule_Member_MemberId(Long memberId);
}

package com.Hamalog.repository.medication;

import com.Hamalog.domain.medication.MedicationTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MedicationTimeRepository extends JpaRepository<MedicationTime, Long> {

    // 스케줄별 알림 시간 목록 조회 (삭제되지 않은 시간만)
    List<MedicationTime> findByMedicationSchedule_MedicationScheduleIdAndDeletedAtIsNullOrderByTakeTimeAsc(
            Long scheduleId);

    // 스케줄의 복용 시각 하나 (삭제된 시각 포함). 없거나 다른 스케줄의 시각이면 비어 있다 → TIME_NOT_FOUND
    Optional<MedicationTime> findByMedicationTimeIdAndMedicationSchedule_MedicationScheduleId(
            Long medicationTimeId, Long medicationScheduleId);

    // 회원의 알림 시간 단건 (스케줄·회원 포함, 소유권 확인 겸 조회 - 쿼리 1번). 없거나 남의 시각이면 비어 있다 → TIME_NOT_FOUND
    @Query("SELECT mt FROM MedicationTime mt " +
           "JOIN FETCH mt.medicationSchedule ms " +
           "JOIN FETCH ms.member m " +
           "WHERE mt.medicationTimeId = :timeId AND m.memberId = :memberId")
    Optional<MedicationTime> findByIdAndMemberIdWithSchedule(@Param("timeId") Long timeId, @Param("memberId") Long memberId);

    // 스케줄별 알림 시간 삭제
    @Modifying
    @Query("DELETE FROM MedicationTime mt WHERE mt.medicationSchedule.medicationScheduleId = :scheduleId")
    void deleteByScheduleId(@Param("scheduleId") Long scheduleId);

    // 회원 최종 삭제: 스케줄들의 복용 시각 (복약 기록을 먼저 지운 뒤)
    @Modifying
    @Query("DELETE FROM MedicationTime mt WHERE mt.medicationSchedule.medicationScheduleId IN :scheduleIds")
    int deleteByScheduleIds(@Param("scheduleIds") java.util.Collection<Long> scheduleIds);
}

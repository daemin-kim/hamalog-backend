package com.Hamalog.repository.medication;

import com.Hamalog.domain.idClass.MedicationScheduleMedicationScheduleGroupId;
import com.Hamalog.domain.medication.MedicationScheduleMedicationScheduleGroup;
import com.Hamalog.dto.medication.projection.GroupScheduleCountProjection;
import com.Hamalog.dto.medication.projection.ScheduleGroupProjection;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/**
 * 스케줄 ↔ 그룹 연결 조회·정리. 연결 추가는 애그리게이트 루트(MedicationScheduleGroup.addSchedule)로 한다.
 */
@Repository
public interface MedicationScheduleMedicationScheduleGroupRepository
        extends JpaRepository<MedicationScheduleMedicationScheduleGroup, MedicationScheduleMedicationScheduleGroupId> {

    /** 스케줄 목록의 그룹 정보 (목록 한 번에 쿼리 1번) */
    @Query("SELECT new com.Hamalog.dto.medication.projection.ScheduleGroupProjection("
            + "l.medicationScheduleId, g.medicationScheduleGroupId, g.name, g.color) "
            + "FROM MedicationScheduleMedicationScheduleGroup l JOIN l.medicationScheduleGroup g "
            + "WHERE l.medicationScheduleId IN :scheduleIds")
    List<ScheduleGroupProjection> findGroupsByScheduleIds(@Param("scheduleIds") Collection<Long> scheduleIds);

    /** 회원의 그룹별 약 개수 (전체 / 복용 중) */
    @Query("SELECT new com.Hamalog.dto.medication.projection.GroupScheduleCountProjection("
            + "l.medicationScheduleGroupId, COUNT(l), "
            + "SUM(CASE WHEN s.isActive = true THEN 1L ELSE 0L END)) "
            + "FROM MedicationScheduleMedicationScheduleGroup l JOIN l.medicationSchedule s "
            + "WHERE s.member.memberId = :memberId GROUP BY l.medicationScheduleGroupId")
    List<GroupScheduleCountProjection> countSchedulesByMemberId(@Param("memberId") Long memberId);

    /** 스케줄을 지금 그룹에서 뺀다 (0~1개 규칙: 새 그룹에 넣기 전에 부른다). 즉시 실행된다 */
    @Modifying(flushAutomatically = true)
    @Query("DELETE FROM MedicationScheduleMedicationScheduleGroup l WHERE l.medicationScheduleId = :scheduleId")
    int deleteByScheduleId(@Param("scheduleId") Long scheduleId);

    /** 스케줄들을 다른 그룹에서 뺀다 (그룹 저장의 scheduleIds 로 옮겨 올 때) */
    @Modifying(flushAutomatically = true)
    @Query("DELETE FROM MedicationScheduleMedicationScheduleGroup l "
            + "WHERE l.medicationScheduleId IN :scheduleIds AND l.medicationScheduleGroupId <> :groupId")
    int deleteByScheduleIdsOutsideGroup(@Param("scheduleIds") Collection<Long> scheduleIds,
                                        @Param("groupId") Long groupId);

    /** 회원 최종 삭제: 회원의 그룹·스케줄에 걸린 연결 모두 */
    @Modifying
    @Query("DELETE FROM MedicationScheduleMedicationScheduleGroup l WHERE "
            + "l.medicationScheduleGroupId IN (SELECT g.medicationScheduleGroupId FROM MedicationScheduleGroup g WHERE g.member.memberId = :memberId) "
            + "OR l.medicationScheduleId IN (SELECT s.medicationScheduleId FROM MedicationSchedule s WHERE s.member.memberId = :memberId)")
    int deleteByMemberId(@Param("memberId") Long memberId);
}

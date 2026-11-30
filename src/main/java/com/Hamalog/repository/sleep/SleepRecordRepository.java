package com.Hamalog.repository.sleep;

import com.Hamalog.domain.sleep.SleepRecord;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SleepRecordRepository extends JpaRepository<SleepRecord, Long> {

    // 회원의 수면 기록 하나 (소유권 확인 겸 조회 - 쿼리 1번). 없거나 남의 기록이면 비어 있다 → SLEEP_RECORD_NOT_FOUND
    Optional<SleepRecord> findBySleepRecordIdAndMember_MemberId(Long sleepRecordId, Long memberId);

    // 회원·날짜별 수면 기록
    Optional<SleepRecord> findByMember_MemberIdAndRecordDate(Long memberId, LocalDate recordDate);

    // 회원·날짜 중복 확인
    boolean existsByMember_MemberIdAndRecordDate(Long memberId, LocalDate recordDate);

    // 기간 조회 (날짜 오름차순)
    List<SleepRecord> findByMember_MemberIdAndRecordDateBetweenOrderByRecordDateAsc(
            Long memberId, LocalDate from, LocalDate to);

    // 회원 탈퇴 시 일괄 삭제
    @Modifying
    @Query("DELETE FROM SleepRecord s WHERE s.member.memberId = :memberId")
    void deleteByMemberId(@Param("memberId") Long memberId);

    // 기간 내 수면 기록이 있는 날짜 (홈 캘린더·연속 기록일)
    @Query("SELECT s.recordDate FROM SleepRecord s " +
           "WHERE s.member.memberId = :memberId AND s.recordDate BETWEEN :fromDate AND :toDate")
    List<LocalDate> findRecordDatesByMemberId(
            @Param("memberId") Long memberId,
            @Param("fromDate") LocalDate fromDate,
            @Param("toDate") LocalDate toDate
    );

    // 회원의 수면 기록이 하나라도 있는지 (홈 첫 방문 판단)
    boolean existsByMember_MemberId(Long memberId);

    // 내 데이터 내보내기: 회원의 수면 기록을 날짜 순으로 나눠 읽기
    org.springframework.data.domain.Slice<SleepRecord> findByMember_MemberIdOrderByRecordDateAsc(
            Long memberId, org.springframework.data.domain.Pageable pageable);
}

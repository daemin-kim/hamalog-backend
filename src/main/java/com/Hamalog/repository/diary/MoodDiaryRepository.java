package com.Hamalog.repository.diary;

import com.Hamalog.domain.diary.MoodDiary;
import com.Hamalog.domain.member.Member;
import com.Hamalog.dto.diary.projection.MoodDiaryProjection;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface MoodDiaryRepository extends JpaRepository<MoodDiary, Long> {

    @EntityGraph(attributePaths = {"member"})
    Optional<MoodDiary> findByMemberAndDiaryDate(Member member, LocalDate diaryDate);

    boolean existsByMemberAndDiaryDate(Member member, LocalDate diaryDate);

    /** 소유권 검증용. 연관 엔티티를 로딩하지 않고 한 번의 쿼리로 확인한다. */
    boolean existsByMoodDiaryIdAndMember_LoginId(Long moodDiaryId, String loginId);

    @EntityGraph(attributePaths = {"member"})
    Page<MoodDiary> findByMemberOrderByDiaryDateDesc(Member member, Pageable pageable);

    @Query("SELECT m FROM MoodDiary m WHERE m.moodDiaryId = :moodDiaryId AND m.member.memberId = :memberId")
    Optional<MoodDiary> findByIdAndMemberId(@Param("moodDiaryId") Long moodDiaryId, @Param("memberId") Long memberId);

    @Modifying
    @Query("DELETE FROM MoodDiary m WHERE m.member.memberId = :memberId")
    void deleteByMember_MemberId(@Param("memberId") Long memberId);

    // 기간별 일기 조회 (통계용)
    @Query("SELECT m FROM MoodDiary m WHERE m.member.memberId = :memberId " +
           "AND m.diaryDate BETWEEN :startDate AND :endDate ORDER BY m.diaryDate ASC")
    List<MoodDiary> findByMemberIdAndDateRange(
            @Param("memberId") Long memberId,
            @Param("startDate") LocalDate startDate,
            @Param("endDate") LocalDate endDate
    );

    // DTO Projection: 기간별 일기 조회 (캘린더용 - 필요한 필드만)
    @Query("SELECT new com.Hamalog.dto.diary.projection.MoodDiaryProjection(" +
           "m.moodDiaryId, m.member.memberId, m.diaryDate, m.moodType, m.diaryType, m.createdAt) " +
           "FROM MoodDiary m WHERE m.member.memberId = :memberId " +
           "AND m.diaryDate BETWEEN :startDate AND :endDate ORDER BY m.diaryDate ASC")
    List<MoodDiaryProjection> findProjectionsByMemberIdAndDateRange(
            @Param("memberId") Long memberId,
            @Param("startDate") LocalDate startDate,
            @Param("endDate") LocalDate endDate
    );

    // 월별 일기 조회 (캘린더용)
    @Query("SELECT m FROM MoodDiary m WHERE m.member.memberId = :memberId " +
           "AND YEAR(m.diaryDate) = :year AND MONTH(m.diaryDate) = :month ORDER BY m.diaryDate ASC")
    List<MoodDiary> findByMemberIdAndYearMonth(
            @Param("memberId") Long memberId,
            @Param("year") int year,
            @Param("month") int month
    );

    // 기간 내 일기가 있는 날짜 (홈 캘린더·연속 기록일)
    @Query("SELECT m.diaryDate FROM MoodDiary m " +
           "WHERE m.member.memberId = :memberId AND m.diaryDate BETWEEN :startDate AND :endDate")
    List<LocalDate> findDiaryDatesByMemberId(
            @Param("memberId") Long memberId,
            @Param("startDate") LocalDate startDate,
            @Param("endDate") LocalDate endDate
    );

    // 내 데이터 내보내기: 회원의 일기를 날짜 순으로 나눠 읽기
    org.springframework.data.domain.Slice<MoodDiary> findByMember_MemberIdOrderByDiaryDateAsc(Long memberId, Pageable pageable);

    // 회원의 일기가 하나라도 있는지 (홈 첫 방문 판단)
    boolean existsByMember_MemberId(Long memberId);

    // 회원·날짜별 일기 (하루 로그 미리보기용, 회원 엔티티는 불러오지 않음)
    Optional<MoodDiary> findByMember_MemberIdAndDiaryDate(Long memberId, LocalDate diaryDate);
}

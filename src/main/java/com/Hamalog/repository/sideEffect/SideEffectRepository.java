package com.Hamalog.repository.sideEffect;

import com.Hamalog.domain.sideEffect.SideEffect;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SideEffectRepository extends JpaRepository<SideEffect, Long> {

    // 시스템 증상 목록 (화면 순서)
    @Query("SELECT s FROM SideEffect s " +
           "WHERE s.member IS NULL AND s.code IS NOT NULL AND s.category IS NOT NULL " +
           "ORDER BY s.sortOrder ASC, s.sideEffectId ASC")
    List<SideEffect> findSystemSideEffects();

    // code 로 시스템 증상 조회 (시드 동기화용)
    List<SideEffect> findByCodeIn(Collection<String> codes);

    // 회원의 사용자 정의 증상 목록 (최신순)
    List<SideEffect> findByMember_MemberIdOrderByCreatedAtDesc(Long memberId);

    // 회원의 직접 입력 증상 중 DB 비교 규칙으로 같은 이름 (MySQL utf8mb4_0900_ai_ci: 대소문자·악센트 무시, 유니크 제약과 같은 기준)
    List<SideEffect> findByMember_MemberIdAndName(Long memberId, String name);

    // 회원의 사용자 정의 증상 중 특정 시각 이후 생성된 것 (최근 목록용)
    List<SideEffect> findByMember_MemberIdAndCreatedAtGreaterThanEqual(Long memberId, LocalDateTime since);

    // 회원 탈퇴 시 사용자 정의 증상 일괄 삭제
    @Modifying
    @Query("DELETE FROM SideEffect s WHERE s.member.memberId = :memberId")
    void deleteByMemberId(@Param("memberId") Long memberId);
}

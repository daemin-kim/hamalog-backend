package com.Hamalog.repository.security;

import com.Hamalog.domain.security.LoginHistory;
import com.Hamalog.domain.security.LoginHistory.LoginStatus;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface LoginHistoryRepository extends JpaRepository<LoginHistory, Long> {

    // 회원별 로그인 이력 조회 (최신순)
    Page<LoginHistory> findByMember_MemberIdOrderByLoginTimeDesc(Long memberId, Pageable pageable);

    // 회원별 로그인 이력 조회 (보관 기간 안, 최신순)
    Page<LoginHistory> findByMember_MemberIdAndLoginTimeGreaterThanEqualOrderByLoginTimeDescLoginHistoryIdDesc(
            Long memberId, LocalDateTime since, Pageable pageable);

    // 회원별 최근 로그인 이력 조회 (기본 10개)
    List<LoginHistory> findTop10ByMember_MemberIdOrderByLoginTimeDesc(Long memberId);

    // 살아 있는 세션 조회 (종료되지 않았고 만료 전)
    @Query("SELECT lh FROM LoginHistory lh WHERE lh.member.memberId = :memberId AND lh.isActive = true "
            + "AND lh.sessionId IS NOT NULL AND (lh.expiresAt IS NULL OR lh.expiresAt > :now) "
            + "ORDER BY lh.loginTime DESC, lh.loginHistoryId DESC")
    List<LoginHistory> findLiveSessionsByMemberId(@Param("memberId") Long memberId, @Param("now") LocalDateTime now);

    // 종료되지 않은 세션 ID (만료된 것 포함 — 전체 로그아웃 때 모두 닫는다)
    @Query("SELECT lh.sessionId FROM LoginHistory lh WHERE lh.member.memberId = :memberId "
            + "AND lh.isActive = true AND lh.sessionId IS NOT NULL")
    List<String> findOpenSessionIdsByMemberId(@Param("memberId") Long memberId);

    // 세션 ID로 조회
    Optional<LoginHistory> findBySessionId(String sessionId);

    // 세션 ID와 회원 ID로 조회 (보안 검증용)
    Optional<LoginHistory> findBySessionIdAndMember_MemberId(String sessionId, Long memberId);

    // 세션이 종료되지 않았는지 (access token 검사의 DB 대체 경로)
    boolean existsBySessionIdAndIsActiveTrue(String sessionId);

    // 세션 종료 (세션 ID 인덱스로만 잠근다)
    @Modifying(flushAutomatically = true)
    @Query("UPDATE LoginHistory lh SET lh.isActive = false, lh.logoutTime = :logoutTime "
            + "WHERE lh.sessionId IN :sessionIds AND lh.isActive = true")
    int deactivateSessions(@Param("sessionIds") Collection<String> sessionIds,
                           @Param("logoutTime") LocalDateTime logoutTime);

    // 최근 실패 횟수
    @Query("SELECT COUNT(lh) FROM LoginHistory lh WHERE lh.member.memberId = :memberId "
            + "AND lh.loginStatus = :status AND lh.loginTime >= :since")
    long countByStatusSince(@Param("memberId") Long memberId, @Param("status") LoginStatus status,
                            @Param("since") LocalDateTime since);

    // 회원 탈퇴 시 이력 삭제
    @Modifying
    @Query("DELETE FROM LoginHistory lh WHERE lh.member.memberId = :memberId")
    void deleteByMemberId(@Param("memberId") Long memberId);

    // 보관 기간이 지난 이력 정리. 아직 살아 있는 세션 행은 남긴다 (지우면 그 기기가 로그아웃된다)
    @Modifying
    @Query("DELETE FROM LoginHistory lh WHERE lh.loginTime < :before "
            + "AND (lh.sessionId IS NULL OR lh.isActive = false OR lh.expiresAt IS NULL OR lh.expiresAt < :now)")
    int deleteExpiredHistory(@Param("before") LocalDateTime before, @Param("now") LocalDateTime now);
}

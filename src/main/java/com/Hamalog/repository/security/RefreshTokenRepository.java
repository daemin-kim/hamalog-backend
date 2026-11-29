package com.Hamalog.repository.security;

import com.Hamalog.domain.security.RefreshToken;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/**
 * RefreshToken 저장소
 *
 * <p>폐기는 회원 단위 일괄 UPDATE 를 쓰지 않는다. 같은 회원의 로그인·갱신이 겹치면 회원의 모든 행을 잠그는 UPDATE 가
 * 교착(deadlock)을 일으켰다. 세션(session_id 인덱스) 또는 PK 로 좁혀서 잠근다.
 */
@Repository
public interface RefreshTokenRepository extends JpaRepository<RefreshToken, Long> {

    /** 토큰 원문의 SHA-256 해시로 찾는다 ({@link com.Hamalog.security.TokenDigests#sha256Hex}) */
    @EntityGraph(attributePaths = {"member"})
    Optional<RefreshToken> findByTokenHash(String tokenHash);

    @Query("SELECT rt FROM RefreshToken rt WHERE rt.member.memberId = :memberId")
    List<RefreshToken> findByMemberId(@Param("memberId") Long memberId);

    @Query("SELECT rt FROM RefreshToken rt WHERE rt.sessionId = :sessionId")
    List<RefreshToken> findBySessionId(@Param("sessionId") String sessionId);

    @Modifying
    @Query("DELETE FROM RefreshToken WHERE expiresAt < :now")
    void deleteExpiredTokens(@Param("now") LocalDateTime now);

    /**
     * 로테이션용 compare-and-set. 아직 폐기되지 않았을 때만 폐기하고 1 을 돌려준다.
     * 같은 토큰으로 갱신이 동시에 두 번 오면 한 쪽만 1 을 받는다 (나머지는 0 → 401).
     */
    @Modifying(flushAutomatically = true)
    @Query("UPDATE RefreshToken rt SET rt.revoked = true, rt.revokedAt = :now, rt.lastUsedAt = :now "
            + "WHERE rt.id = :id AND rt.revoked = false")
    int revokeIfActive(@Param("id") Long id, @Param("now") LocalDateTime now);

    /** 세션(들)의 살아 있는 refresh token 폐기 (세션 종료·탈취 의심) */
    @Modifying(flushAutomatically = true)
    @Query("UPDATE RefreshToken rt SET rt.revoked = true, rt.revokedAt = :now "
            + "WHERE rt.sessionId IN :sessionIds AND rt.revoked = false")
    int revokeBySessionIds(@Param("sessionIds") Collection<String> sessionIds, @Param("now") LocalDateTime now);

    /** 세션이 없는(2026-11 이전 발급) 살아 있는 토큰 ID — 전체 로그아웃 때 PK 로 폐기한다 */
    @Query("SELECT rt.id FROM RefreshToken rt "
            + "WHERE rt.member.memberId = :memberId AND rt.sessionId IS NULL AND rt.revoked = false")
    List<Long> findActiveLegacyTokenIds(@Param("memberId") Long memberId);

    @Modifying(flushAutomatically = true)
    @Query("UPDATE RefreshToken rt SET rt.revoked = true, rt.revokedAt = :now WHERE rt.id IN :ids AND rt.revoked = false")
    int revokeByIds(@Param("ids") Collection<Long> ids, @Param("now") LocalDateTime now);

    @Modifying
    @Query("DELETE FROM RefreshToken rt WHERE rt.member.memberId = :memberId")
    void deleteByMemberId(@Param("memberId") Long memberId);
}

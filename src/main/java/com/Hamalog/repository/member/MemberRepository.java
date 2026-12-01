package com.Hamalog.repository.member;

import com.Hamalog.domain.member.Member;
import jakarta.persistence.LockModeType;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MemberRepository extends JpaRepository<Member, Long> {
    Optional<Member> findByLoginId(String loginId);
    boolean existsByLoginId(String loginId);

    /**
     * 로그인 ID 로 회원 ID 만 (로그인 시도 횟수 키). 비교는 DB 콜레이션(utf8mb4_unicode_ci)을 따르므로
     * 대소문자 등만 다른 ID 도 같은 회원을 찾는다 — 그래서 잠금을 회원 ID 로 세면 변형 ID 로 새 횟수를 얻지 못한다.
     */
    @Query("SELECT m.memberId FROM Member m WHERE m.loginId = :loginId")
    Optional<Long> findMemberIdByLoginId(@Param("loginId") String loginId);

    /**
     * 회원 행 잠금 읽기 (SELECT … FOR UPDATE). 탈퇴 취소와 최종 삭제가 같은 회원을 동시에 다루지 않게 한다.
     * 쓰기 트랜잭션 안에서만 부를 수 있다.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT m FROM Member m WHERE m.memberId = :memberId")
    Optional<Member> findByIdForUpdate(@Param("memberId") Long memberId);
    List<Member> findAllByDeletionScheduledTrueAndDeletionDueAtBefore(LocalDateTime threshold);

    /**
     * 아무 회원 한 명의 암호화 컬럼(휴대폰·생년월일·Apple 토큰) 암호문 하나 - 복호화하지 않은 DB 값 그대로 (없으면 빈 목록).
     * 키 지문이 아직 기록되지 않은 DB(이 확인 전의 백업 복원 등)에서 지금 키로 풀리는지 볼 때만 쓴다
     * ({@link com.Hamalog.security.encryption.EncryptionKeyVerifier}). 값은 로그에 남기지 않는다.
     */
    @Query(value = "SELECT COALESCE(NULLIF(phone_number, ''), NULLIF(birthday, ''), NULLIF(apple_refresh_token, '')) "
            + "FROM member WHERE COALESCE(NULLIF(phone_number, ''), NULLIF(birthday, ''), NULLIF(apple_refresh_token, '')) "
            + "IS NOT NULL LIMIT 1", nativeQuery = true)
    List<String> findAnyEncryptedValue();
}

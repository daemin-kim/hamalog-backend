package com.Hamalog.domain.security;

import com.Hamalog.domain.member.Member;
import jakarta.persistence.*;
import java.time.LocalDateTime;
import lombok.*;

@Entity
@Table(name = "refresh_tokens", indexes = {
    @Index(name = "idx_refresh_tokens_member_id", columnList = "member_id"),
    @Index(name = "idx_refresh_tokens_expires_at", columnList = "expires_at"),
    @Index(name = "idx_refresh_tokens_session_id", columnList = "session_id")
})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class RefreshToken {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /**
     * 회원 연관관계 (FK 제약조건 적용)
     * 회원 삭제 시 RefreshToken도 함께 관리되어야 함
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "member_id", nullable = false)
    private Member member;

    /**
     * 토큰 원문의 SHA-256 소문자 hex (64자). 원문은 발급 응답에만 싣고 저장하지 않는다 (DB 가 새도 토큰을 쓸 수 없게).
     * 컬럼 이름은 예전 그대로 token_value (V30 에서 기존 원문을 해시로 바꿨다).
     */
    @Column(name = "token_value", nullable = false, unique = true, length = 500)
    private String tokenHash;

    /**
     * 이 토큰이 속한 로그인 세션 ID (JWT 의 sid 클레임, login_history.session_id 와 같은 값).
     * 로테이션해도 같은 값이 이어지므로 "같은 sid 계열" = 한 기기의 로그인 한 번.
     * 세션 도입(2026-11) 전에 발급된 토큰은 null 이며, 다음 갱신 때 새 세션으로 옮겨진다.
     */
    @Column(name = "session_id", length = 100)
    private String sessionId;

    /** 폐기 시각 (로테이션·세션 종료). 동시 갱신 경합(직후 재사용)과 탈취 재사용을 구분하는 데 쓴다 */
    @Column(name = "revoked_at")
    private LocalDateTime revokedAt;

    @Column(nullable = false)
    private LocalDateTime createdAt;

    @Column(nullable = false)
    private LocalDateTime expiresAt;

    @Column(nullable = false)
    private LocalDateTime rotatedAt;

    @Column
    private LocalDateTime lastUsedAt;

    @Column
    private LocalDateTime reuseDetectedAt;

    @Column(length = 255)
    private String reuseClientFingerprint;

    @Column(nullable = false)
    @Builder.Default
    private boolean reuseDetected = false;

    @Column(nullable = false)
    @Builder.Default
    private long reuseCount = 0L;

    @Column(nullable = false)
    @Builder.Default
    private boolean revoked = false;

    public boolean isExpired() {
        return LocalDateTime.now().isAfter(expiresAt);
    }

    public boolean isValid() {
        return !revoked && !isExpired() && !reuseDetected;
    }

    /**
     * 폐기된 지 grace 이내인지 (같은 토큰으로 거의 동시에 들어온 갱신 요청을 탈취로 보지 않기 위함)
     */
    public boolean isRevokedWithin(LocalDateTime now, long graceSeconds) {
        return revoked && revokedAt != null && !revokedAt.isBefore(now.minusSeconds(graceSeconds));
    }

    public void markReuse(String fingerprint) {
        this.reuseDetected = true;
        this.reuseDetectedAt = LocalDateTime.now();
        this.reuseClientFingerprint = fingerprint;
    }

    public void touchUsage() {
        this.lastUsedAt = LocalDateTime.now();
    }

    public void incrementReuseCounter() {
        this.reuseCount += 1;
    }

    /**
     * 회원 ID 조회 (하위 호환성 유지)
     * @return 회원 ID
     */
    public Long getMemberId() {
        return this.member != null ? this.member.getMemberId() : null;
    }
}

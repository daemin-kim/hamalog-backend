package com.Hamalog.domain.security;

import com.Hamalog.domain.member.Member;
import jakarta.persistence.*;
import java.time.LocalDateTime;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 로그인 이력 + 로그인 세션
 *
 * <p>로그인에 성공한 행은 그 자체가 세션이다: {@code sessionId}(JWT 의 sid 클레임)로 refresh token·access token 과
 * 묶이고, {@code isActive=false} 가 되면 그 세션의 토큰이 모두 막힌다. 실패한 행은 sessionId 가 없다.
 */
@Entity
@Table(name = "login_history", indexes = {
    @Index(name = "idx_login_history_member_login_time", columnList = "member_id, login_time"),
    @Index(name = "idx_login_history_login_time", columnList = "login_time"),
    @Index(name = "idx_login_history_session_id", columnList = "session_id")
})
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class LoginHistory {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "login_history_id")
    private Long loginHistoryId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "member_id", nullable = false)
    private Member member;

    @Column(name = "login_time", nullable = false)
    private LocalDateTime loginTime;

    @Column(name = "ip_address", nullable = false, length = 45)
    private String ipAddress;

    @Column(name = "user_agent", length = 500)
    private String userAgent;

    @Column(name = "device_type", length = 50)
    @Enumerated(EnumType.STRING)
    private DeviceType deviceType;

    /** 사람이 읽는 기기 이름 ("iPhone · 하마로그 앱", "Chrome · Mac"). 로그인 때 User-Agent·X-Client 로 만든다 */
    @Column(name = "device_name", length = 100)
    private String deviceName;

    @Column(name = "login_status", nullable = false, length = 20)
    @Enumerated(EnumType.STRING)
    private LoginStatus loginStatus;

    @Column(name = "failure_reason", length = 255)
    private String failureReason;

    @Column(name = "session_id", length = 100)
    private String sessionId;

    @Column(name = "is_active")
    private Boolean isActive = true;

    @Column(name = "logout_time")
    private LocalDateTime logoutTime;

    /** 이 세션으로 마지막에 토큰을 갱신한 시각 (로그인 직후엔 로그인 시각) */
    @Column(name = "last_active_at")
    private LocalDateTime lastActiveAt;

    /** 세션 만료 시각 = 마지막으로 발급한 refresh token 의 만료 시각 (refresh token 이 없는 웹 로그인은 access token 만료) */
    @Column(name = "expires_at")
    private LocalDateTime expiresAt;

    @Column(name = "created_at")
    private LocalDateTime createdAt;

    @PrePersist
    protected void onCreate() {
        this.createdAt = LocalDateTime.now();
        if (this.loginTime == null) {
            this.loginTime = LocalDateTime.now();
        }
    }

    @Builder
    public LoginHistory(Member member, String ipAddress, String userAgent,
                       DeviceType deviceType, String deviceName, LoginStatus loginStatus,
                       String failureReason, String sessionId, LocalDateTime loginTime,
                       LocalDateTime expiresAt) {
        this.member = member;
        this.loginTime = loginTime != null ? loginTime : LocalDateTime.now();
        this.ipAddress = ipAddress;
        this.userAgent = userAgent;
        this.deviceType = deviceType;
        this.deviceName = deviceName;
        this.loginStatus = loginStatus;
        this.failureReason = failureReason;
        this.sessionId = sessionId;
        this.isActive = loginStatus == LoginStatus.SUCCESS;
        this.lastActiveAt = loginStatus == LoginStatus.SUCCESS ? this.loginTime : null;
        this.expiresAt = expiresAt;
    }

    public void deactivateSession() {
        this.isActive = false;
        this.logoutTime = LocalDateTime.now();
    }

    /** 토큰 갱신으로 세션이 이어졌다 */
    public void extendSession(LocalDateTime now, LocalDateTime newExpiresAt) {
        this.lastActiveAt = now;
        this.expiresAt = newExpiresAt;
    }

    /** 아직 살아 있는 세션인지 (종료되지 않았고 만료 전) */
    public boolean isLiveSessionAt(LocalDateTime now) {
        return sessionId != null
                && Boolean.TRUE.equals(isActive)
                && (expiresAt == null || expiresAt.isAfter(now));
    }

    public enum DeviceType {
        MOBILE, DESKTOP, TABLET, UNKNOWN
    }

    public enum LoginStatus {
        SUCCESS, FAILED
    }
}

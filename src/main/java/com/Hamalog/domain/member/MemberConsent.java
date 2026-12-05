package com.Hamalog.domain.member;

import jakarta.persistence.*;
import java.time.LocalDateTime;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

/**
 * 회원 약관 동의
 *
 * <p>회원당 1행. 필수 약관(만 14세 이상·서비스 이용약관·개인정보 수집·이용)은 셋을 함께만 동의할 수 있으므로
 * 버전과 동의 시각 하나로 남긴다. 선택 동의(야간 알림·홍보/마케팅·마케팅 목적 제3자 제공)는 항목마다
 * 동의 시각을 두고, null 이면 미동의다 (광고성 정보 수신 동의 일시 기록용).
 *
 * <p>Member 에 넣지 않고 따로 둔 이유: 동의는 프로필과 다른 시점(약관 개정·선택 동의 변경)에 바뀌므로
 * 회원 엔티티의 낙관적 락·캐시와 엮이지 않게 하고, 동의 이력 테이블로 넓히기 쉽게 하려는 것.
 * 이 행이 없으면 약관에 동의한 적 없는 회원이다 (예: 2026-11 이전 카카오 가입자).
 */
@Entity
@Table(name = "member_consent")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class MemberConsent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "member_consent_id")
    private Long memberConsentId;

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "member_id", nullable = false, unique = true)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private Member member;

    /** 동의한 필수 약관 버전 */
    @Column(name = "terms_version", nullable = false, length = 20)
    private String termsVersion;

    /** 필수 약관에 (마지막으로) 동의한 시각 - 항목별 시각은 아래 *_agreed_at */
    @Column(name = "terms_agreed_at", nullable = false)
    private LocalDateTime termsAgreedAt;

    /** (선택) 야간(21시 이후) 알림 수신 동의 시각 */
    /** 필수 항목별 동의 시각 — 사용자가 실제로 체크한 시점만 남긴다 (재동의 때 빠진 항목만 갱신) */
    @Column(name = "age_over14_agreed_at")
    private LocalDateTime ageOver14AgreedAt;

    @Column(name = "terms_of_service_agreed_at")
    private LocalDateTime termsOfServiceAgreedAt;

    @Column(name = "privacy_policy_agreed_at")
    private LocalDateTime privacyPolicyAgreedAt;

    /** 건강 정보(민감정보) 처리 동의 시각 — 일반 수집·이용 동의와 별도로 남긴다 (개인정보보호법 제23조) */
    @Column(name = "sensitive_info_agreed_at")
    private LocalDateTime sensitiveInfoAgreedAt;

    @Column(name = "night_notification_agreed_at")
    private LocalDateTime nightNotificationAgreedAt;

    /** (선택) 홍보 및 마케팅 이용 동의 시각 */
    @Column(name = "marketing_agreed_at")
    private LocalDateTime marketingAgreedAt;

    /** (선택) 마케팅 목적 개인정보 제3자 제공 동의 시각 */
    @Column(name = "marketing_third_party_agreed_at")
    private LocalDateTime marketingThirdPartyAgreedAt;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @Version
    @Column(name = "version")
    private Long version;

    /**
     * 필수 약관에 처음 동의할 때 만든다.
     */
    public MemberConsent(Member member, String termsVersion, LocalDateTime agreedAt) {
        this.member = member;
        this.termsVersion = termsVersion;
        this.termsAgreedAt = agreedAt;
        this.createdAt = agreedAt;
    }

    /**
     * 필수 약관에 (다시) 동의한다. 약관 개정 후 재동의하면 버전과 시각을 새로 남긴다.
     */
    public void agreeRequiredTerms(String termsVersion, java.util.Collection<String> agreedItems, LocalDateTime agreedAt) {
        this.termsVersion = termsVersion;
        this.termsAgreedAt = agreedAt;
        for (String item : agreedItems) {
            switch (item) {
                case "ageOver14" -> this.ageOver14AgreedAt = agreedAt;
                case "termsOfService" -> this.termsOfServiceAgreedAt = agreedAt;
                case "privacyPolicy" -> this.privacyPolicyAgreedAt = agreedAt;
                case "sensitiveInfo" -> this.sensitiveInfoAgreedAt = agreedAt;
                default -> throw new IllegalArgumentException("알 수 없는 필수 약관 항목: " + item);
            }
        }
        this.updatedAt = agreedAt;
    }

    /**
     * 선택 동의를 바꾼다. null 인 항목은 그대로 둔다.
     * 이미 동의한 항목에 다시 동의해도 처음 동의 시각을 유지하고, 철회하면 시각을 지운다.
     */
    public void updateOptionalConsents(Boolean nightNotification, Boolean marketing, Boolean marketingThirdParty,
                                       LocalDateTime now) {
        this.nightNotificationAgreedAt = apply(nightNotificationAgreedAt, nightNotification, now);
        this.marketingAgreedAt = apply(marketingAgreedAt, marketing, now);
        this.marketingThirdPartyAgreedAt = apply(marketingThirdPartyAgreedAt, marketingThirdParty, now);
        this.updatedAt = now;
    }

    /**
     * 현재 시행 중인 약관 버전에 동의했는지
     */
    public boolean isAgreedTo(String currentTermsVersion) {
        return termsVersion != null && termsVersion.equals(currentTermsVersion);
    }

    private static LocalDateTime apply(LocalDateTime current, Boolean agreed, LocalDateTime now) {
        if (agreed == null) {
            return current;
        }
        if (!agreed) {
            return null;
        }
        return current != null ? current : now;
    }
}

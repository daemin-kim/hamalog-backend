package com.Hamalog.service.oauth2;

/**
 * Apple 서버 간 알림의 events 클레임
 *
 * @param type  email-disabled | email-enabled | consent-revoked | account-delete
 * @param sub   대상 사용자의 Apple sub
 * @param email 이메일 관련 이벤트일 때의 이메일 (없으면 null)
 */
public record AppleNotificationEvent(String type, String sub, String email) {

    public static final String EMAIL_DISABLED = "email-disabled";
    public static final String EMAIL_ENABLED = "email-enabled";
    public static final String CONSENT_REVOKED = "consent-revoked";
    public static final String ACCOUNT_DELETE = "account-delete";
}

package com.Hamalog.security.encryption;

/**
 * 지금 암호화 키가 DB 의 암호화 데이터를 만든 키와 달라 기동을 멈출 때 ({@link EncryptionKeyVerifier}).
 * 운영자에게 보이는 설명·조치는 {@link EncryptionKeyMismatchFailureAnalyzer} 가 만든다. 메시지에는 지문만 넣고 키는 넣지 않는다.
 */
public class EncryptionKeyMismatchException extends IllegalStateException {

    /** 다르다고 판단한 근거 */
    public enum Reason {
        /** DB 에 기록된 키 지문과 지금 키의 지문이 다르다 */
        FINGERPRINT_DIFFERS,
        /** 지문이 기록되지 않은 DB 인데 지금 키로 기존 회원의 암호문이 풀리지 않는다 (지문 기록 전의 백업 복원 등) */
        EXISTING_DATA_UNREADABLE
    }

    private final Reason reason;
    private final String storedFingerprint;
    private final String currentFingerprint;

    private EncryptionKeyMismatchException(Reason reason, String storedFingerprint, String currentFingerprint,
                                           String message, Throwable cause) {
        super(message, cause);
        this.reason = reason;
        this.storedFingerprint = storedFingerprint;
        this.currentFingerprint = currentFingerprint;
    }

    static EncryptionKeyMismatchException fingerprintDiffers(String storedFingerprint, String currentFingerprint) {
        return new EncryptionKeyMismatchException(Reason.FINGERPRINT_DIFFERS, storedFingerprint, currentFingerprint,
                "암호화 키가 이 DB 의 데이터를 암호화한 키와 다릅니다 - DB 에 기록된 키 지문 " + storedFingerprint
                        + " ≠ 지금 HAMALOG_ENCRYPTION_KEY 지문 " + currentFingerprint, null);
    }

    static EncryptionKeyMismatchException existingDataUnreadable(String currentFingerprint, Throwable cause) {
        return new EncryptionKeyMismatchException(Reason.EXISTING_DATA_UNREADABLE, null, currentFingerprint,
                "지금 HAMALOG_ENCRYPTION_KEY(지문 " + currentFingerprint + ")로 DB 의 기존 회원 암호화 데이터를 풀 수 없습니다 "
                        + "(키 지문이 기록되기 전의 DB)", cause);
    }

    public Reason getReason() {
        return reason;
    }

    /** DB 에 기록된 지문 ({@link Reason#EXISTING_DATA_UNREADABLE} 이면 null) */
    public String getStoredFingerprint() {
        return storedFingerprint;
    }

    public String getCurrentFingerprint() {
        return currentFingerprint;
    }
}

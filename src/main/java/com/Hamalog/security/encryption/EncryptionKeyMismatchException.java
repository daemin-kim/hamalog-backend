package com.Hamalog.security.encryption;

import org.springframework.boot.ExitCodeGenerator;

/**
 * 지금 암호화 키가 DB 의 암호화 데이터를 만든 키와 달라 기동을 멈출 때 ({@link EncryptionKeyVerifier}).
 * 운영자에게 보이는 설명·조치는 {@link EncryptionKeyMismatchFailureAnalyzer} 가 만든다. 메시지에는 지문만 넣고 키는 넣지 않는다.
 *
 * <p>JVM 은 종료 코드 {@value #EXIT_CODE}(EX_CONFIG, 설정 오류)로 끝난다 - 기동 실패의 원인 사슬에 {@link ExitCodeGenerator} 가 있으면
 * SpringApplication 이 그 값으로 {@code System.exit} 한다 (컨텍스트가 닫힌 뒤라 ExitCodeExceptionMapper 빈은 쓰이지 않는다).
 * deploy.sh·restore.sh 가 이 종료 코드로 키 불일치를 알아보고 롤백하지 않는다 (deploy/scripts/lib/app-exit.sh).
 */
public class EncryptionKeyMismatchException extends IllegalStateException implements ExitCodeGenerator {

    /** 키 불일치로 기동을 멈춘 JVM 의 종료 코드 (sysexits.h EX_CONFIG). deploy/scripts/lib/app-exit.sh 와 같은 값 */
    public static final int EXIT_CODE = 78;

    /** 다르다고 판단한 근거 */
    public enum Reason {
        /** DB 에 기록된 키 지문과 지금 키의 지문이 다르다 */
        FINGERPRINT_DIFFERS,
        /** 지문이 기록되지 않은 DB 인데 지금 키로 기존 암호문(암호화 컬럼마다 최근 몇 개)이 하나도 풀리지 않는다 (지문 기록 전의 백업 복원 등) */
        EXISTING_DATA_UNREADABLE,
        /** 키를 설정하지 않았는데(기동마다 바뀌는 임시 키·암호화 꺼짐) DB 에 키 지문이 있다 - 그 DB 의 데이터는 실제 키로만 읽힌다 */
        KEY_NOT_CONFIGURED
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
                "지금 HAMALOG_ENCRYPTION_KEY(지문 " + currentFingerprint + ")로 DB 의 기존 암호화 데이터를 하나도 풀 수 없습니다 "
                        + "(키 지문이 기록되기 전의 DB)", cause);
    }

    static EncryptionKeyMismatchException keyNotConfigured(String storedFingerprint) {
        return new EncryptionKeyMismatchException(Reason.KEY_NOT_CONFIGURED, storedFingerprint, null,
                "암호화 키(HAMALOG_ENCRYPTION_KEY)가 설정되지 않았는데 이 DB 에는 키 지문 " + storedFingerprint
                        + " 이 기록돼 있습니다 (그 키로 암호화된 데이터)", null);
    }

    public Reason getReason() {
        return reason;
    }

    /** DB 에 기록된 지문 ({@link Reason#EXISTING_DATA_UNREADABLE} 이면 null) */
    public String getStoredFingerprint() {
        return storedFingerprint;
    }

    /** 지금 키의 지문 ({@link Reason#KEY_NOT_CONFIGURED} 이면 null) */
    public String getCurrentFingerprint() {
        return currentFingerprint;
    }

    @Override
    public int getExitCode() {
        return EXIT_CODE;
    }
}

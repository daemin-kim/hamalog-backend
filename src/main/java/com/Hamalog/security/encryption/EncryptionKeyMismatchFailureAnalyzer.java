package com.Hamalog.security.encryption;

import org.springframework.boot.diagnostics.AbstractFailureAnalyzer;
import org.springframework.boot.diagnostics.FailureAnalysis;

/**
 * 암호화 키가 달라 기동을 멈췄을 때 운영자가 {@code docker compose logs app} 에서 보는 "APPLICATION FAILED TO START" 설명·조치.
 * META-INF/spring.factories 에 등록한다. 지문만 보여 주고 키는 보여 주지 않는다.
 */
public class EncryptionKeyMismatchFailureAnalyzer extends AbstractFailureAnalyzer<EncryptionKeyMismatchException> {

    /**
     * 설명 첫 줄 맨 앞의 표시. deploy.sh·restore.sh 는 종료 코드({@link EncryptionKeyMismatchException#EXIT_CODE})로 키 불일치를 알아보고,
     * 종료 코드를 모를 때만 로그에서 이 글자로 <b>시작하는 줄</b>을 찾는다 (deploy/scripts/lib/app-exit.sh, 바꾸면 스크립트도 같이)
     */
    static final String LOG_MARKER = "ENCRYPTION_KEY_MISMATCH";

    /**
     * 서버 .env 의 키 지문을 보는 명령. backup.sh·restore.sh 와 같은 계산이다: 마지막 줄의 값에서 CR 을 지우고 감싼 따옴표 한 쌍
     * (" 또는 ')을 벗긴 문자열의 SHA-256 앞 16자 (compose 가 앱에 넘기는 값과 같게). 예전 명령은 따옴표·CR 을 그대로 넣어 지문이 달랐다
     */
    static final String FINGERPRINT_COMMAND = "sed -n 's/^HAMALOG_ENCRYPTION_KEY=//p' .env | tail -1 | tr -d '\\r' "
            + "| sed -E \"s/^\\\"(.*)\\\"\\$/\\1/; s/^'(.*)'\\$/\\1/\" | tr -d '\\n' | sha256sum | cut -c1-16";

    @Override
    protected FailureAnalysis analyze(Throwable rootFailure, EncryptionKeyMismatchException cause) {
        return new FailureAnalysis(description(cause), action(cause), cause);
    }

    private static String description(EncryptionKeyMismatchException cause) {
        String fingerprints = switch (cause.getReason()) {
            case FINGERPRINT_DIFFERS -> """
                      DB 에 기록된 키 지문: %s (app_setting 의 %s)
                      지금 키의 지문      : %s (HAMALOG_ENCRYPTION_KEY)
                    """.formatted(cause.getStoredFingerprint(), EncryptionKeyVerifier.FINGERPRINT_SETTING,
                    cause.getCurrentFingerprint());
            case EXISTING_DATA_UNREADABLE -> """
                      키 지문이 아직 기록되지 않은 DB 입니다 (지문 기록 전에 만든 백업을 복원했거나, 이 확인이 들어간 뒤 첫 기동).
                      그런데 지금 HAMALOG_ENCRYPTION_KEY(지문 %s)로 기존 암호화 데이터(회원 휴대폰·생년월일·Apple 토큰, 마음일기,
                      증상 메모 - 컬럼마다 최근 %d개)가 하나도 풀리지 않습니다 (GCM 태그 불일치).
                    """.formatted(cause.getCurrentFingerprint(), EncryptionKeyVerifier.SAMPLES_PER_COLUMN);
            case KEY_NOT_CONFIGURED -> """
                      DB 에 기록된 키 지문: %s (app_setting 의 %s)
                      지금 키             : 설정되지 않음 (HAMALOG_ENCRYPTION_KEY·hamalog.encryption.key 가 비어 기동마다 바뀌는 임시 키
                                            이거나 암호화가 꺼짐)
                    """.formatted(cause.getStoredFingerprint(), EncryptionKeyVerifier.FINGERPRINT_SETTING);
        };
        return """
                [%s] 암호화 키(HAMALOG_ENCRYPTION_KEY)가 이 DB 의 개인정보를 암호화한 키와 다릅니다. 기동을 멈춥니다.

                %s
                  지문 = 키 문자열의 SHA-256 앞 16자 (키 자체가 아님). 백업 덤프 첫 줄의 key-sha256= 과 같은 계산이다.

                이대로 뜨면 health 는 UP 이지만 이메일 로그인이 401, 로그인된 사용자는 모든 API 가 503, 마음일기·데이터 내보내기가 500 이 되고,
                그동안 저장되는 기록은 다른 키로 암호화돼 섞인다 (2026-12-01 복구 훈련에서 확인).""".formatted(LOG_MARKER,
                fingerprints.stripTrailing());
    }

    private static String action(EncryptionKeyMismatchException cause) {
        if (cause.getReason() == EncryptionKeyMismatchException.Reason.KEY_NOT_CONFIGURED) {
            return """
                    1. 지문이 위의 'DB 에 기록된 키 지문' 과 같은 키를 HAMALOG_ENCRYPTION_KEY(로컬 실행은 hamalog.encryption.key)로 넣고 다시 띄운다.
                       서버: /opt/hamalog/.env 에 넣고 cd /opt/hamalog && docker compose up -d app
                       .env 의 키 지문 보기: %s
                    2. 버려도 되는 개발 DB 면 app_setting 의 %s 행을 지운다 (그 DB 의 암호화 데이터는 읽을 수 없다).
                    임시 키로는 accept-key-change 로도 넘어가지 않는다 (기동마다 키가 바뀌어 기록할 지문이 없다).
                    자세히: docs/deploy/DEPLOY.md 10장 '암호화 키'""".formatted(FINGERPRINT_COMMAND,
                    EncryptionKeyVerifier.FINGERPRINT_SETTING);
        }
        String rightKey = cause.getReason() == EncryptionKeyMismatchException.Reason.FINGERPRINT_DIFFERS
                ? "지문이 위의 'DB 에 기록된 키 지문' 과 같은 키"
                : "복원한 백업을 만들 때 쓰던 키";
        return """
                1. 보관해 둔 .env 의 HAMALOG_ENCRYPTION_KEY(%s)를 /opt/hamalog/.env 에 넣고
                   cd /opt/hamalog && docker compose up -d app        (restart 로는 .env 가 반영되지 않는다)
                   .env 의 키 지문 보기: %s
                2. 키를 일부러 바꾼 것이면 (예전 키로 암호화된 휴대폰·생년월일·마음일기·증상 메모·Apple 토큰은 영영 읽을 수 없게 된다):
                   .env 에 HAMALOG_ENCRYPTION_ACCEPT_KEY_CHANGE=true 를 넣고 docker compose up -d app → 기동을 확인한 뒤
                   그 줄을 지우고 다시 docker compose up -d app (켜 두면 다음 사고를 막지 못한다)
                자세히: docs/deploy/DEPLOY.md 10장 '암호화 키'""".formatted(rightKey, FINGERPRINT_COMMAND);
    }
}

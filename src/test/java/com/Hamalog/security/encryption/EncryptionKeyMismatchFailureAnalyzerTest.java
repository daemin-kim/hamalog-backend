package com.Hamalog.security.encryption;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.BeanCreationException;
import org.springframework.boot.diagnostics.FailureAnalysis;

@DisplayName("암호화 키 불일치 기동 실패 설명 (docker compose logs app 에 보이는 내용)")
class EncryptionKeyMismatchFailureAnalyzerTest {

    private final EncryptionKeyMismatchFailureAnalyzer analyzer = new EncryptionKeyMismatchFailureAnalyzer();

    @Test
    @DisplayName("지문이 다르면: 두 지문, 증상, 올바른 키를 넣는 방법·의도한 교체 방법, DEPLOY.md 10장")
    void fingerprintDiffers() {
        EncryptionKeyMismatchException cause = EncryptionKeyMismatchException.fingerprintDiffers("16a000cf1e45ea99", "4ced2ce6f43e5cdd");

        FailureAnalysis analysis = analyzer.analyze(new BeanCreationException("encryptionKeyVerifier", "wrapped", cause));

        assertThat(analysis).isNotNull();
        assertThat(analysis.getDescription())
                .as("deploy.sh·restore.sh 가 찾는 표시").startsWith("[ENCRYPTION_KEY_MISMATCH] ")
                .contains("DB 에 기록된 키 지문: 16a000cf1e45ea99", "지금 키의 지문      : 4ced2ce6f43e5cdd",
                        "encryption.key-fingerprint", "401", "503");
        assertThat(analysis.getAction())
                .contains("docker compose up -d app", "HAMALOG_ENCRYPTION_ACCEPT_KEY_CHANGE=true", "DEPLOY.md 10장",
                        "'DB 에 기록된 키 지문' 과 같은 키", "sha256sum | cut -c1-16");
        assertThat(analysis.getCause()).isSameAs(cause);
    }

    @Test
    @DisplayName("지문 기록 전 DB 의 암호문이 풀리지 않으면: 지금 지문과 '백업 때의 키' 안내")
    void existingDataUnreadable() {
        EncryptionKeyMismatchException cause = EncryptionKeyMismatchException.existingDataUnreadable("4ced2ce6f43e5cdd", null);

        FailureAnalysis analysis = analyzer.analyze(cause);

        assertThat(analysis.getDescription()).contains("4ced2ce6f43e5cdd", "아직 기록되지 않은 DB", "GCM 태그 불일치")
                .doesNotContain("DB 에 기록된 키 지문:");
        assertThat(analysis.getAction()).contains("복원한 백업을 만들 때 쓰던 키", "HAMALOG_ENCRYPTION_ACCEPT_KEY_CHANGE=true");
    }

    @Test
    @DisplayName("키를 설정하지 않았는데 DB 에 지문이 있으면: 기록된 지문, 그 키를 넣는 방법, 버려도 되는 개발 DB 의 정리 방법")
    void keyNotConfigured() {
        EncryptionKeyMismatchException cause = EncryptionKeyMismatchException.keyNotConfigured("16a000cf1e45ea99");

        FailureAnalysis analysis = analyzer.analyze(cause);

        assertThat(analysis.getDescription()).startsWith("[ENCRYPTION_KEY_MISMATCH] ")
                .contains("DB 에 기록된 키 지문: 16a000cf1e45ea99", "설정되지 않음").doesNotContain("null");
        assertThat(analysis.getAction()).contains("hamalog.encryption.key", "encryption.key-fingerprint", "sha256sum | cut -c1-16")
                .doesNotContain("HAMALOG_ENCRYPTION_ACCEPT_KEY_CHANGE=true");
    }

    @Test
    @DisplayName("다른 원인의 기동 실패는 설명하지 않는다")
    void otherFailuresAreNotAnalyzed() {
        assertThat(analyzer.analyze(new IllegalStateException("other"))).isNull();
    }
}

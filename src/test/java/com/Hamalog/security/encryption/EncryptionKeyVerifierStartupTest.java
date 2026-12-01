package com.Hamalog.security.encryption;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.Hamalog.HamalogApplication;
import com.Hamalog.config.TestRedisConfig;
import com.Hamalog.domain.member.Member;
import com.Hamalog.repository.member.MemberRepository;
import com.Hamalog.repository.setting.AppSettingRepository;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ConfigurableApplicationContext;

/**
 * 앱 전체를 띄워 본다 (H2, 기동 사이에 남는 DB): 처음 기동이 지문을 기록하고, 다른 키로는 컨텍스트가 뜨지 않으며
 * 운영자가 보는 "APPLICATION FAILED TO START" 설명이 나오고, accept-key-change 로만 넘어간다.
 */
@ExtendWith(OutputCaptureExtension.class)
@DisplayName("암호화 키 지문 확인 - 다른 키로는 앱이 뜨지 않는다 (전체 컨텍스트)")
class EncryptionKeyVerifierStartupTest {

    private final String dbUrl = "jdbc:h2:mem:keyverify-" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE";

    @Test
    @DisplayName("기록 → 다른 키면 기동 실패(설명 출력) → 지문 없는 예전 DB 도 암호문으로 막음 → accept-key-change 로만 바꿈")
    void mismatchedKeyStopsStartup(CapturedOutput output) throws Exception {
        try (ConfigurableApplicationContext app = start(EncryptionKeyVerifierTest.KEY_1, false)) {
            assertThat(storedFingerprint(app)).isEqualTo(EncryptionKeyVerifierTest.FINGERPRINT_1);
            // 휴대폰이 KEY_1 로 암호화된 회원
            app.getBean(MemberRepository.class).save(Member.builder().loginId("keyverify@hamalog.test").password("x")
                    .name("회원").nickName("회원").phoneNumber("01012345678").createdAt(LocalDateTime.now()).build());
        }

        assertThatThrownBy(() -> start(EncryptionKeyVerifierTest.KEY_2, false))
                .satisfies(e -> assertThat(mismatch(e).getReason())
                        .isEqualTo(EncryptionKeyMismatchException.Reason.FINGERPRINT_DIFFERS));
        assertThat(output.getOut())
                .contains("APPLICATION FAILED TO START", EncryptionKeyVerifierTest.FINGERPRINT_1,
                        EncryptionKeyVerifierTest.FINGERPRINT_2, "HAMALOG_ENCRYPTION_ACCEPT_KEY_CHANGE", "DEPLOY.md 10장")
                .doesNotContain(EncryptionKeyVerifierTest.KEY_2);

        // 지문을 기록하기 전에 만든 백업을 다른 키로 복원한 것과 같은 상태: 지문 행이 없다 → 회원 암호문으로 알아챈다
        executeSql("DELETE FROM app_setting");
        assertThatThrownBy(() -> start(EncryptionKeyVerifierTest.KEY_2, false))
                .satisfies(e -> assertThat(mismatch(e).getReason())
                        .isEqualTo(EncryptionKeyMismatchException.Reason.EXISTING_DATA_UNREADABLE));

        try (ConfigurableApplicationContext app = start(EncryptionKeyVerifierTest.KEY_2, true)) {
            assertThat(storedFingerprint(app)).as("의도한 키 교체").isEqualTo(EncryptionKeyVerifierTest.FINGERPRINT_2);
        }
        try (ConfigurableApplicationContext app = start(EncryptionKeyVerifierTest.KEY_2, false)) {
            assertThat(storedFingerprint(app)).isEqualTo(EncryptionKeyVerifierTest.FINGERPRINT_2);
        }
    }

    private ConfigurableApplicationContext start(String key, boolean acceptKeyChange) {
        return new SpringApplicationBuilder(HamalogApplication.class, TestRedisConfig.class)
                .profiles("test")
                .run("--spring.datasource.url=" + dbUrl,
                        "--spring.jpa.hibernate.ddl-auto=update",
                        "--hamalog.encryption.key=" + key,
                        "--hamalog.encryption.accept-key-change=" + acceptKeyChange,
                        "--server.port=0",
                        "--spring.main.banner-mode=off");
    }

    private static String storedFingerprint(ConfigurableApplicationContext app) {
        return app.getBean(AppSettingRepository.class).findBySettingKey(EncryptionKeyVerifier.FINGERPRINT_SETTING)
                .orElseThrow().getSettingValue();
    }

    private static EncryptionKeyMismatchException mismatch(Throwable failure) {
        for (Throwable t = failure; t != null; t = t.getCause()) {
            if (t instanceof EncryptionKeyMismatchException e) {
                return e;
            }
        }
        throw new AssertionError("기동 실패 원인이 EncryptionKeyMismatchException 이 아니다", failure);
    }

    private void executeSql(String sql) throws Exception {
        try (Connection connection = DriverManager.getConnection(dbUrl, "sa", "");
             Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }
}

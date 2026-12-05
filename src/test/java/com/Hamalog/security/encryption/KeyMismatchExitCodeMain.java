package com.Hamalog.security.encryption;

import com.Hamalog.HamalogApplication;
import com.Hamalog.config.TestRedisConfig;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import org.springframework.boot.builder.SpringApplicationBuilder;

/**
 * {@link EncryptionKeyMismatchExitCodeTest} 가 별도 JVM 으로 띄우는 main - 운영의 {@code java -jar} 처럼 main 스레드에서 기동이 실패하면
 * JVM 이 어떤 종료 코드로 끝나는지 본다 (System.exit 은 테스트 JVM 안에서 볼 수 없다).
 *
 * <p>H2 에 KEY_1 의 지문을 기록해 두고 KEY_2 로 앱을 띄운다 → EncryptionKeyVerifier 가 기동을 멈춘다.
 */
public final class KeyMismatchExitCodeMain {

    private KeyMismatchExitCodeMain() {
    }

    public static void main(String[] args) throws Exception {
        String dbUrl = "jdbc:h2:mem:exitcode;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE";
        try (Connection connection = DriverManager.getConnection(dbUrl, "sa", "");
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE app_setting (setting_key VARCHAR(64) PRIMARY KEY, "
                    + "setting_value VARCHAR(255) NOT NULL, updated_at TIMESTAMP(6) NOT NULL)");
            statement.execute("INSERT INTO app_setting VALUES ('" + EncryptionKeyVerifier.FINGERPRINT_SETTING + "', '"
                    + EncryptionKeyVerifierTest.FINGERPRINT_1 + "', CURRENT_TIMESTAMP)");
        }
        new SpringApplicationBuilder(HamalogApplication.class, TestRedisConfig.class)
                .profiles("test")
                .run("--spring.datasource.url=" + dbUrl,
                        "--spring.jpa.hibernate.ddl-auto=update",
                        "--hamalog.encryption.key=" + EncryptionKeyVerifierTest.KEY_2,
                        "--server.port=0",
                        "--spring.main.banner-mode=off");
        // 여기까지 오면 기동이 성공한 것 - 테스트가 종료 코드 0 으로 실패를 알아본다
        System.exit(0);
    }
}

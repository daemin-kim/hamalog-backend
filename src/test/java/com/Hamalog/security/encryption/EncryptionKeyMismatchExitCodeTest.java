package com.Hamalog.security.encryption;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 키 불일치로 기동을 멈춘 JVM 의 종료 코드 - deploy.sh·restore.sh 가 이 값으로 알아보고 롤백하지 않는다 (H1).
 *
 * <p>예전에는 {@code docker compose logs app | grep -q ENCRYPTION_KEY_MISMATCH} 로 찾았는데, set -o pipefail 에서 grep -q 가 먼저 끝나면
 * compose 가 SIGPIPE(141)로 죽어 파이프 전체가 거짓이 되어 키 불일치인데도 롤백했다. 이제 종료 코드로 본다.
 */
@DisplayName("암호화 키 불일치 기동 실패의 종료 코드 (별도 JVM, 운영의 java -jar 와 같은 main 스레드)")
class EncryptionKeyMismatchExitCodeTest {

    @Test
    @DisplayName("JVM 이 78(EX_CONFIG)로 끝나고, 로그에는 [ENCRYPTION_KEY_MISMATCH] 가 줄 맨 앞에 나온다 (스크립트의 대체 확인)")
    void mismatchExitsWithDedicatedCode(@TempDir Path tempDir) throws Exception {
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        Path output = tempDir.resolve("app.log");
        Process process = new ProcessBuilder(java, "-Xmx512m", "-cp", System.getProperty("java.class.path"),
                KeyMismatchExitCodeMain.class.getName())
                .redirectErrorStream(true)
                .redirectOutput(output.toFile())
                .directory(new File(System.getProperty("user.dir")))
                .start();

        boolean finished = process.waitFor(3, TimeUnit.MINUTES);
        if (!finished) {
            process.destroyForcibly();
        }
        String log = Files.readString(output, StandardCharsets.UTF_8);

        assertThat(finished).as("3분 안에 끝나야 한다\n%s", log).isTrue();
        assertThat(process.exitValue()).as(log).isEqualTo(EncryptionKeyMismatchException.EXIT_CODE).isEqualTo(78);
        List<String> lines = log.lines().toList();
        assertThat(lines).as("스크립트는 줄 맨 앞의 표시만 믿는다 (요청 경로 등 다른 줄 중간의 글자는 무시)")
                .anyMatch(line -> line.startsWith("[ENCRYPTION_KEY_MISMATCH] "));
        assertThat(log).contains("APPLICATION FAILED TO START").doesNotContain(EncryptionKeyVerifierTest.KEY_2);
    }
}

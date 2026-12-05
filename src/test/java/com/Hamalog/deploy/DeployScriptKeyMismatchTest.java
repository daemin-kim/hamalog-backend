package com.Hamalog.deploy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * deploy.sh·restore.sh 가 '암호화 키 불일치로 기동을 멈췄다' 를 알아보는 판단 (deploy/scripts/lib/app-exit.sh) - 실제 docker 없이
 * 가짜 docker 명령으로 도는 bash 시험(src/test/shell/app-exit-test.sh)을 실행한다.
 *
 * <p>회귀(H1·L1): {@code docker compose logs app | grep -q ENCRYPTION_KEY_MISMATCH} 가 pipefail 에서 SIGPIPE 로 거짓이 되어 키 불일치인데
 * 롤백했고, 누구나 404 로그로 그 글자를 심을 수 있었다. 이제 종료 코드 78 로 보고, 모를 때만 줄 맨 앞의 표시를 본다.
 */
@DisplayName("배포·복원 스크립트의 암호화 키 불일치 판단 (bash)")
class DeployScriptKeyMismatchTest {

    @Test
    @DisplayName("종료 코드 78·멈춘 컨테이너의 ExitCode·긴 로그·심은 404 줄·로그 오류·감시 정리")
    void detectionHarnessPasses() throws Exception {
        File bash = new File("/bin/bash");
        assumeTrue(bash.canExecute(), "bash 가 없는 환경");

        Process process = new ProcessBuilder(bash.getPath(), "src/test/shell/app-exit-test.sh")
                .directory(new File(System.getProperty("user.dir")))
                .redirectErrorStream(true)
                .start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = process.waitFor(2, TimeUnit.MINUTES);

        assertThat(finished).as(output).isTrue();
        assertThat(process.exitValue()).as(output).isZero();
        assertThat(output).contains("app-exit-test: 모두 통과").doesNotContain("FAIL");
    }
}

package com.Hamalog.security.encryption;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * 기동 실패 안내가 보여 주는 '.env 의 키 지문 보기' 명령이 backup.sh·restore.sh 와 같은 값을 내는지 (L6).
 * compose 는 .env 값의 CR 과 감싼 따옴표 한 쌍을 벗기고 같은 이름이 여럿이면 마지막 것을 앱에 넘긴다 - 그 값의 지문이어야 한다.
 * 예전 안내 명령(grep | cut | tr -d '\n')은 따옴표·CR 을 그대로 넣어, 맞는 키를 넣어도 지문이 다르게 보였다.
 */
@DisplayName(".env 키 지문 명령 - 기동 실패 안내·backup.sh·restore.sh·앱이 같은 값")
class EnvKeyFingerprintCommandTest {

    private static final String KEY = EncryptionKeyVerifierTest.KEY_1;

    @TempDir
    Path dir;

    @ParameterizedTest(name = "[{index}] {0}")
    @ValueSource(strings = {
            "plain", "double-quoted", "single-quoted", "crlf", "crlf-double-quoted", "crlf-single-quoted", "last-wins"})
    @DisplayName("따옴표·CR(윈도 줄바꿈)·같은 이름 여러 줄이어도 넷이 같다")
    void sameFingerprintEverywhere(String variant) throws Exception {
        assumeTrue(new File("/bin/bash").canExecute(), "bash 가 없는 환경");
        String line = switch (variant) {
            case "plain" -> "HAMALOG_ENCRYPTION_KEY=" + KEY + "\n";
            case "double-quoted" -> "HAMALOG_ENCRYPTION_KEY=\"" + KEY + "\"\n";
            case "single-quoted" -> "HAMALOG_ENCRYPTION_KEY='" + KEY + "'\n";
            case "crlf" -> "HAMALOG_ENCRYPTION_KEY=" + KEY + "\r\n";
            case "crlf-double-quoted" -> "HAMALOG_ENCRYPTION_KEY=\"" + KEY + "\"\r\n";
            case "crlf-single-quoted" -> "HAMALOG_ENCRYPTION_KEY='" + KEY + "'\r\n";
            case "last-wins" -> "HAMALOG_ENCRYPTION_KEY=" + EncryptionKeyVerifierTest.KEY_2 + "\nHAMALOG_ENCRYPTION_KEY=\"" + KEY + "\"\n";
            default -> throw new IllegalArgumentException(variant);
        };
        Files.writeString(dir.resolve(".env"), "MYSQL_DATABASE=hamalog\n" + line + "JWT_EXPIRY=1800000\n");
        Path fakeBin = Files.createDirectories(dir.resolve("bin"));
        Path docker = fakeBin.resolve("docker");
        Files.writeString(docker, "#!/bin/sh\nexit 1\n");   // backup.sh 는 app 컨테이너가 없으면 .env 로 계산한다
        assertThat(docker.toFile().setExecutable(true)).isTrue();

        String expected = DataEncryptionUtil.fingerprintOf(KEY);
        assertThat(bash(EncryptionKeyMismatchFailureAnalyzer.FINGERPRINT_COMMAND, fakeBin))
                .as("기동 실패 안내의 명령").isEqualTo(expected);
        assertThat(bash(scriptFunctions("deploy/scripts/restore.sh", "sha256", "env_value")
                + "\nenv_value HAMALOG_ENCRYPTION_KEY | sha256 | cut -c1-16", fakeBin))
                .as("restore.sh (ENV_FP)").isEqualTo(expected);
        assertThat(bash(scriptFunctions("deploy/scripts/backup.sh", "sha256", "key_fingerprint")
                + "\nkey_fingerprint", fakeBin))
                .as("backup.sh (덤프 머리줄 key-sha256)").isEqualTo(expected);
    }

    /** 스크립트에서 함수 정의만 꺼낸다 (한 줄 정의 또는 '이름() {' ~ '}' 줄) */
    private static String scriptFunctions(String script, String... names) throws Exception {
        String text = Files.readString(Path.of(script));
        StringBuilder functions = new StringBuilder();
        for (String name : names) {
            int start = text.indexOf("\n" + name + "() {");
            assertThat(start).as("%s 의 %s()", script, name).isNotNegative();
            int lineEnd = text.indexOf('\n', start + 1);
            String firstLine = text.substring(start + 1, lineEnd);
            int end = firstLine.trim().endsWith("}") ? lineEnd : text.indexOf("\n}\n", start) + 2;
            functions.append(text, start + 1, end).append('\n');
        }
        return functions.toString();
    }

    private String bash(String command, Path fakeBin) throws Exception {
        ProcessBuilder builder = new ProcessBuilder("/bin/bash", "-c", "set -euo pipefail\n" + command)
                .directory(dir.toFile())
                .redirectErrorStream(true);
        builder.environment().put("PATH", fakeBin + File.pathSeparator + System.getenv("PATH"));
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
        assertThat(process.waitFor(30, TimeUnit.SECONDS)).isTrue();
        assertThat(process.exitValue()).as(output).isZero();
        return output;
    }
}

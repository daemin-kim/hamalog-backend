package com.Hamalog.domain.medication;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * 복약 그룹 색 = 디자인 범주 색 8개의 키 (hamalog-app design/system/02-color.md §6, gaps G-I8)
 *
 * <p>서버는 키만 저장한다. 실제 색(라이트·다크, 대비)은 앱 토큰 {@code category.{key}} 가 맡는다.
 * JSON 은 토큰 키와 같은 소문자({@code "blue"}), 요청은 대소문자를 가리지 않는다. DB 에는 enum 이름(대문자)으로 저장한다.
 * 순서는 그룹 색 고르기 화면 순서(무지개)이고, 새 그룹에 색을 자동으로 줄 때도 이 순서를 쓴다.
 * hex 는 예전 자유 hex 값을 가장 가까운 키로 옮길 때만 쓰는 라이트 모드 fill 값이다.
 */
public enum MedicationGroupColor {
    RED("빨강", "#ED4A49"),
    ORANGE("주황", "#D96709"),
    YELLOW("노랑", "#BB7E00"),
    GREEN("초록", "#00A671"),
    TEAL("청록", "#0AA19B"),
    BLUE("파랑", "#0074C0"),
    PURPLE("보라", "#A271D6"),
    PINK("분홍", "#CC6398");

    private static final Pattern HEX = Pattern.compile("^#?[0-9A-Fa-f]{6}$");

    private final String label;
    private final String lightFillHex;

    MedicationGroupColor(String label, String lightFillHex) {
        this.label = label;
        this.lightFillHex = lightFillHex;
    }

    public String getLabel() {
        return label;
    }

    /** JSON 값 = 디자인 토큰 키 (category.{key}) */
    @JsonValue
    public String getKey() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** 요청 값 (대소문자 무시). 모르는 값이면 400 이 되도록 예외 */
    @JsonCreator
    public static MedicationGroupColor fromKey(String key) {
        if (key == null) {
            return null;
        }
        return parseKey(key).orElseThrow(() -> new IllegalArgumentException(
                "알 수 없는 그룹 색입니다: " + key + " (허용: " + Arrays.toString(values()) + ")"));
    }

    /**
     * 저장된 값 → 색. 키면 그대로, 예전 hex 면 가장 가까운 색, 그 밖(빈 값 포함)은 empty.
     */
    public static Optional<MedicationGroupColor> fromStoredValue(String value) {
        if (value == null || value.isBlank()) {
            return Optional.empty();
        }
        Optional<MedicationGroupColor> byKey = parseKey(value);
        if (byKey.isPresent()) {
            return byKey;
        }
        return HEX.matcher(value.trim()).matches() ? Optional.of(nearestTo(value.trim())) : Optional.empty();
    }

    /** RGB 거리로 가장 가까운 색 */
    public static MedicationGroupColor nearestTo(String hex) {
        int[] target = rgb(hex);
        return Arrays.stream(values())
                .min(Comparator.comparingInt(color -> distance(rgb(color.lightFillHex), target)))
                .orElse(BLUE);
    }

    private static Optional<MedicationGroupColor> parseKey(String value) {
        String normalized = value.trim().toUpperCase(Locale.ROOT);
        return Arrays.stream(values()).filter(color -> color.name().equals(normalized)).findFirst();
    }

    private static int[] rgb(String hex) {
        String digits = hex.startsWith("#") ? hex.substring(1) : hex;
        int value = Integer.parseInt(digits, 16);
        return new int[] {(value >> 16) & 0xFF, (value >> 8) & 0xFF, value & 0xFF};
    }

    private static int distance(int[] a, int[] b) {
        int dr = a[0] - b[0];
        int dg = a[1] - b[1];
        int db = a[2] - b[2];
        return dr * dr + dg * dg + db * db;
    }
}

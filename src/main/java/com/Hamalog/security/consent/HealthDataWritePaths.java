package com.Hamalog.security.consent;

import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 약관(개인정보 수집·이용) 동의 전에는 쓸 수 없는 건강 기록 API — 한 곳에서만 관리한다 (gaps G3).
 *
 * <p>막는 것: 아래 경로(와 그 하위 경로)의 POST·PUT·PATCH (새로 저장하거나 고치는 요청).
 * 막지 않는 것: 같은 경로의 GET(내 기록 보기)·DELETE(내 기록 지우기 — 동의하지 않은 회원도 지울 수는 있어야 한다),
 * 프로필·약관(/member/**), 인증·로그아웃(/auth/**, /oauth2/**), 알림 설정, 내보내기(GET), 홈·리포트 조회.
 * 새 건강 기록 API 를 만들면 여기에 경로를 더한다.
 */
public final class HealthDataWritePaths {

    /** 건강 기록 API 경로 접두사 (세그먼트 단위로 비교: "/mood-diary" 는 "/mood-diary/1" 은 막고 "/mood-diaryx" 는 안 막음) */
    public static final List<String> PROTECTED_PATH_PREFIXES = List.of(
            "/medication-schedule",   // 복약 스케줄 (+ /{id}/times 복용 시각 추가, /{id}/image, /{id}/active, /{id}/group)
            "/medication-time",       // 복용 시각 수정
            "/medication-record",     // 복약 기록
            "/medication-doses",      // 복용 회차 체크
            "/medication-group",      // 복약 그룹 (이름이 진료 정보를 드러낸다: "정신과 약")
            "/side-effect",           // 증상 기록·직접 입력 증상
            "/sleep-record",          // 수면 기록
            "/mood-diary"             // 마음 일기
    );

    /** 막는 HTTP 메서드 */
    public static final Set<String> PROTECTED_METHODS = Set.of("POST", "PUT", "PATCH");

    private HealthDataWritePaths() {}

    /**
     * @param path 디코딩·정규화한 요청 경로 ({@link com.Hamalog.security.RequestPaths#lookupPath}). 원문 URI 를 넘기면
     *             {@code /mood-diar%79} 같은 인코딩 경로를 놓친다.
     */
    public static boolean isProtected(String method, String path) {
        if (method == null || path == null || !PROTECTED_METHODS.contains(method.toUpperCase(Locale.ROOT))) {
            return false;
        }
        for (String prefix : PROTECTED_PATH_PREFIXES) {
            if (path.equals(prefix) || path.startsWith(prefix + "/")) {
                return true;
            }
        }
        return false;
    }
}

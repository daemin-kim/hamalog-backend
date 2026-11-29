package com.Hamalog.security;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Optional;
import java.util.regex.Pattern;
import org.springframework.http.server.PathContainer;
import org.springframework.http.server.RequestPath;

/**
 * 보안 규칙(약관 동의 쓰기 차단·레이트 리밋·CSRF 제외 경로)이 비교할 요청 경로.
 *
 * <p>{@code getRequestURI()} 는 디코딩 전 원문이라 {@code POST /mood-diar%79} 처럼 인코딩한 경로가 원문 비교를 빠져나가면서
 * 디스패처(PathPattern 은 세그먼트를 디코딩해 비교)는 같은 핸들러로 보냈다. 여기서는 디스패처와 같은 방식
 * ({@link RequestPath} → 세그먼트 {@code valueToMatch}: %XX 디코딩, {@code ;matrix} 제거)으로 경로를 만들고,
 * 뜻이 모호한 경로는 받지 않는다:
 * <ul>
 *   <li>인코딩된 구분자·점·퍼센트·NUL ({@code %2F %5C %2E %25 %00}), 역슬래시</li>
 *   <li>디코딩 후 {@code .}·{@code ..} 세그먼트, 세그먼트 안의 {@code /}·{@code \}·제어 문자, 잘못된 %인코딩</li>
 * </ul>
 * (Spring Security 의 StrictHttpFirewall 도 대부분을 먼저 막지만, 이 규칙들이 방화벽 설정에 기대지 않게 한다.)
 * 연속된 {@code /} 는 하나로 본다.
 */
public final class RequestPaths {

    private static final Pattern AMBIGUOUS_ENCODING = Pattern.compile("%(2f|5c|2e|25|00)", Pattern.CASE_INSENSITIVE);

    private RequestPaths() {}

    /**
     * context path 를 뺀, 디코딩·정규화한 경로 (예: {@code /mood-diary/1}). 받지 않는 경로면 empty.
     */
    public static Optional<String> lookupPath(HttpServletRequest request) {
        String rawUri = request.getRequestURI();
        if (rawUri == null || rawUri.isEmpty() || rawUri.indexOf('\\') >= 0 || AMBIGUOUS_ENCODING.matcher(rawUri).find()) {
            return Optional.empty();
        }
        String contextPath = request.getContextPath();
        try {
            PathContainer path = RequestPath.parse(rawUri, contextPath == null || contextPath.isEmpty() ? null : contextPath)
                    .pathWithinApplication();
            StringBuilder normalized = new StringBuilder();
            for (PathContainer.Element element : path.elements()) {
                if (element instanceof PathContainer.PathSegment segment) {
                    String value = segment.valueToMatch();
                    if (!isPlainSegment(value)) {
                        return Optional.empty();
                    }
                    normalized.append(value);
                } else if (normalized.isEmpty() || normalized.charAt(normalized.length() - 1) != '/') {
                    normalized.append('/');
                }
            }
            return Optional.of(normalized.isEmpty() ? "/" : normalized.toString());
        } catch (IllegalArgumentException e) {
            // 잘못된 %인코딩, context path 불일치
            return Optional.empty();
        }
    }

    private static boolean isPlainSegment(String value) {
        if (value.equals(".") || value.equals("..")) {
            return false;
        }
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '/' || c == '\\' || Character.isISOControl(c)) {
                return false;
            }
        }
        return true;
    }
}

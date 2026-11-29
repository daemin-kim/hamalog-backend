package com.Hamalog.security;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;

@DisplayName("보안 규칙용 요청 경로 정규화")
class RequestPathsTest {

    private static MockHttpServletRequest request(String rawUri) {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", rawUri);
        request.setRequestURI(rawUri);
        return request;
    }

    @ParameterizedTest(name = "{0} → {1}")
    @CsvSource({
            "/mood-diary, /mood-diary",
            "/mood-diar%79, /mood-diary",
            "/%6Dood-diary/3, /mood-diary/3",
            "/auth/%6Cogin, /auth/login",
            "/auth/%6cogin, /auth/login",
            "/mood-diary;jsessionid=1, /mood-diary",
            "//mood-diary, /mood-diary",
            "/mood-diary/, /mood-diary/",
            "/, /",
            "/%ED%95%98%EB%A7%88, /하마"
    })
    @DisplayName("디스패처와 같은 디코딩 경로를 돌려준다")
    void decodes(String raw, String expected) {
        assertThat(RequestPaths.lookupPath(request(raw))).contains(expected);
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {
            "/mood-diary%2F1", "/mood-diary%2f1",      // 인코딩된 /
            "/x/%2E%2E/mood-diary", "/x/%2e/a",         // 인코딩된 .
            "/mood-diary%5C1",                           // 인코딩된 \
            "/mood-diary%252F1",                         // 이중 인코딩
            "/mood-diary%00",                            // NUL
            "/x/../mood-diary", "/./mood-diary",         // 점 세그먼트
            "/mood\\diary",                              // 역슬래시
            "/mood-diary%zz",                            // 잘못된 인코딩
            "/a%0Ab"                                     // 제어 문자
    })
    @DisplayName("뜻이 모호한 경로는 empty")
    void rejectsAmbiguous(String raw) {
        assertThat(RequestPaths.lookupPath(request(raw))).isEmpty();
    }

    @Test
    @DisplayName("context path 를 뺀 경로를 쓴다")
    void stripsContextPath() {
        MockHttpServletRequest request = request("/api/mood-diar%79");
        request.setContextPath("/api");
        assertThat(RequestPaths.lookupPath(request)).contains("/mood-diary");
    }
}

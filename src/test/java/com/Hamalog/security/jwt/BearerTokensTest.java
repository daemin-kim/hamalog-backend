package com.Hamalog.security.jwt;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

@DisplayName("BearerTokens 테스트")
class BearerTokensTest {

    private static MockHttpServletRequest requestWith(String authorization) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        if (authorization != null) {
            request.addHeader("Authorization", authorization);
        }
        return request;
    }

    @Test
    @DisplayName("Bearer 토큰을 꺼낸다")
    void resolvesBearerToken() {
        assertThat(BearerTokens.resolve(requestWith("Bearer abc.def.ghi"))).contains("abc.def.ghi");
        assertThat(BearerTokens.hasBearerScheme(requestWith("Bearer abc.def.ghi"))).isTrue();
    }

    @Test
    @DisplayName("헤더가 없거나 Bearer 형식이 아니면 empty")
    void emptyWhenMissingOrOtherScheme() {
        assertThat(BearerTokens.resolve(requestWith(null))).isEmpty();
        assertThat(BearerTokens.resolve(requestWith(""))).isEmpty();
        assertThat(BearerTokens.resolve(requestWith("Basic dXNlcjpwdw=="))).isEmpty();
        assertThat(BearerTokens.resolve(requestWith("bearer abc"))).isEmpty();
        assertThat(BearerTokens.hasBearerScheme(requestWith(null))).isFalse();
        assertThat(BearerTokens.hasBearerScheme(requestWith("Basic dXNlcjpwdw=="))).isFalse();
    }

    @Test
    @DisplayName("'Bearer ' 뒤가 비었으면 토큰은 empty 지만 Bearer 형식은 맞다 (401 INVALID_TOKEN 분기)")
    void blankTokenAfterScheme() {
        assertThat(BearerTokens.resolve(requestWith("Bearer "))).isEmpty();
        assertThat(BearerTokens.parse("Bearer ")).isEmpty();
        assertThat(BearerTokens.hasBearerScheme(requestWith("Bearer "))).isTrue();
    }
}

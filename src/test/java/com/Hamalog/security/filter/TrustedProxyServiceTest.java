package com.Hamalog.security.filter;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.mock.web.MockHttpServletRequest;

@DisplayName("신뢰 프록시 뒤의 실제 클라이언트 IP")
class TrustedProxyServiceTest {

    private static final String PROXIES = "127.0.0.1/32,::1/128,10.0.0.0/8,172.16.0.0/12,192.168.0.0/16";
    private final TrustedProxyService service = new TrustedProxyService(PROXIES);

    private static MockHttpServletRequest from(String remoteAddr) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr(remoteAddr);
        return request;
    }

    @Nested
    @DisplayName("X-Forwarded-For")
    class XForwardedFor {

        @ParameterizedTest(name = "{0} → {1}")
        @CsvSource(delimiter = '|', value = {
                // 클라이언트가 왼쪽에 위조 값을 넣어도, 우리 프록시가 덧붙인 오른쪽의 실제 주소를 쓴다
                "6.6.6.6, 203.0.113.7|203.0.113.7",
                "6.6.6.6, 203.0.113.7, 172.18.0.5|203.0.113.7",
                "203.0.113.7, 10.0.0.2, 172.18.0.5|203.0.113.7",
                "203.0.113.7|203.0.113.7",
                // 오른쪽부터 보다가 IP 가 아닌 값을 만나면 그 왼쪽은 믿지 않는다
                "203.0.113.7, unknown|NONE",
                "203.0.113.7, evil.example.com|NONE",
                // 모두 신뢰 프록시면 맨 왼쪽
                "10.0.0.9, 172.18.0.5|10.0.0.9",
                "2001:db8::1, ::1|2001:db8::1"
        }, nullValues = "NONE")
        @DisplayName("오른쪽부터 신뢰 프록시를 건너뛴 첫 주소 (예전에는 맨 왼쪽 = 클라이언트가 고른 값)")
        void rightMostUntrustedHop(String header, String expected) {
            assertThat(service.extractClientIp(header).orElse(null)).isEqualTo(expected);
        }

        @Test
        @DisplayName("빈 헤더는 empty")
        void blank() {
            assertThat(service.extractClientIp(null)).isEmpty();
            assertThat(service.extractClientIp(" , ")).isEmpty();
        }
    }

    @Nested
    @DisplayName("resolveClientIp")
    class Resolve {

        @Test
        @DisplayName("신뢰 프록시가 아닌 곳에서 직접 오면 헤더를 무시하고 연결 주소")
        void untrustedRemoteIgnoresHeaders() {
            MockHttpServletRequest request = from("198.51.100.4");
            request.addHeader("X-Forwarded-For", "1.1.1.1");
            request.addHeader("CF-Connecting-IP", "1.1.1.1");
            request.addHeader("X-Real-IP", "1.1.1.1");

            assertThat(service.resolveClientIp(request)).contains("198.51.100.4");
        }

        @Test
        @DisplayName("신뢰 프록시면 XFF(오른쪽부터) → X-Real-IP → 연결 주소, X-Client-IP 같은 헤더는 보지 않는다")
        void trustedProxyFallbacks() {
            MockHttpServletRequest withXff = from("172.18.0.5");
            withXff.addHeader("X-Forwarded-For", "6.6.6.6, 203.0.113.7");
            assertThat(service.resolveClientIp(withXff)).contains("203.0.113.7");

            MockHttpServletRequest withRealIp = from("172.18.0.5");
            withRealIp.addHeader("X-Real-IP", "203.0.113.8");
            withRealIp.addHeader("X-Client-IP", "6.6.6.6");
            assertThat(service.resolveClientIp(withRealIp)).contains("203.0.113.8");

            MockHttpServletRequest spoofOnly = from("172.18.0.5");
            spoofOnly.addHeader("X-Client-IP", "6.6.6.6");
            assertThat(service.resolveClientIp(spoofOnly)).contains("172.18.0.5");
        }

        @Test
        @DisplayName("CF-Connecting-IP 는 설정으로 켰을 때 신뢰 프록시에서 온 요청에만 쓴다")
        void cloudflareHeader() {
            TrustedProxyService cloudflare = new TrustedProxyService(PROXIES, true);
            MockHttpServletRequest request = from("172.18.0.5");
            request.addHeader("CF-Connecting-IP", "203.0.113.9");
            request.addHeader("X-Forwarded-For", "6.6.6.6");

            assertThat(cloudflare.resolveClientIp(request)).contains("203.0.113.9");
            assertThat(service.resolveClientIp(request)).contains("6.6.6.6");

            MockHttpServletRequest direct = from("198.51.100.4");
            direct.addHeader("CF-Connecting-IP", "203.0.113.9");
            assertThat(cloudflare.resolveClientIp(direct)).contains("198.51.100.4");

            MockHttpServletRequest invalid = from("172.18.0.5");
            invalid.addHeader("CF-Connecting-IP", "not-an-ip");
            assertThat(cloudflare.resolveClientIp(invalid)).contains("172.18.0.5");
        }

        @Test
        @DisplayName("요청이 없으면 empty, 잘못된 CIDR 설정은 무시한다")
        void edgeCases() {
            assertThat(service.resolveClientIp(null)).isEmpty();
            TrustedProxyService partlyInvalid = new TrustedProxyService("not-a-cidr,10.0.0.0/8");
            assertThat(partlyInvalid.isTrustedProxy("10.1.2.3")).isTrue();
            assertThat(partlyInvalid.getTrustedProxyCidrs()).hasSize(2);
            assertThat(new TrustedProxyService("").isTrustedProxy("10.1.2.3")).isFalse();
        }
    }

    @Nested
    @DisplayName("레이트 리밋 키 (IPv6 /64)")
    class RateLimitBucket {

        @ParameterizedTest
        @CsvSource({
                "2001:db8:aa:bb:1111:2222:3333:4444, 2001:db8:aa:bb::/64",
                "2001:0db8:00aa:00bb::1, 2001:db8:aa:bb::/64",
                "0:0:0:0:0:0:0:1, 0:0:0:0::/64",
                "::ffff:203.0.113.7, 203.0.113.7",
                "203.0.113.7, 203.0.113.7",
                "unknown, unknown",
                "fe80::1%eth0, fe80::1%eth0"
        })
        @DisplayName("IPv6 는 앞 64비트로 묶고, IPv4(-mapped)·IP 가 아닌 값은 그대로")
        void bucket(String ip, String expected) {
            assertThat(TrustedProxyService.rateLimitBucket(ip)).isEqualTo(expected);
        }

        @Test
        @DisplayName("같은 /64 의 다른 주소는 같은 키, 다른 /64 는 다른 키, null 은 그대로")
        void samePrefixSameKey() {
            assertThat(TrustedProxyService.rateLimitBucket("2001:db8:1:2::a"))
                    .isEqualTo(TrustedProxyService.rateLimitBucket("2001:db8:1:2:ffff:ffff:ffff:ffff"))
                    .isNotEqualTo(TrustedProxyService.rateLimitBucket("2001:db8:1:3::a"));
            assertThat(TrustedProxyService.rateLimitBucket(null)).isNull();
        }
    }
}

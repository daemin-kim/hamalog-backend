package com.Hamalog.security.filter;

import jakarta.servlet.http.HttpServletRequest;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.web.util.matcher.IpAddressMatcher;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * 신뢰 프록시를 거친 요청의 실제 클라이언트 IP.
 *
 * <ul>
 *   <li>직접 연결한 쪽(remoteAddr)이 신뢰 프록시가 아니면 그 주소를 쓴다 (헤더는 클라이언트가 마음대로 넣을 수 있다).</li>
 *   <li>X-Forwarded-For 는 <b>오른쪽부터</b> 신뢰 프록시를 건너뛰고 처음 나오는 주소를 쓴다. 각 프록시는 받은 연결의 주소를
 *       오른쪽에 덧붙이므로, 왼쪽 값은 클라이언트가 보낸 위조 값일 수 있다 (예전에는 맨 왼쪽을 써서 레이트 리밋 키·로그인 기록
 *       IP 를 위조할 수 있었다).</li>
 *   <li>{@code hamalog.security.trust-cf-connecting-ip=true} 면 신뢰 프록시가 넘긴 CF-Connecting-IP(Cloudflare 가 덮어쓰는
 *       헤더)를 먼저 쓴다. 모든 요청이 Cloudflare 를 거치는 배포(운영: Cloudflare Tunnel)에서만 켠다.</li>
 *   <li>그 밖의 대체 헤더는 X-Real-IP 만 본다 (X-Client-IP 등은 프록시가 지우지 않으면 클라이언트 값 그대로라 쓰지 않는다).</li>
 * </ul>
 */
@Slf4j
@Component
public class TrustedProxyService {

    static final String CF_CONNECTING_IP = "CF-Connecting-IP";

    private final List<IpAddressMatcher> trustedProxyMatchers;
    private final List<String> trustedProxyCidrs;
    private final boolean trustCfConnectingIp;

    public TrustedProxyService(String trustedProxiesProperty) {
        this(trustedProxiesProperty, false);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public TrustedProxyService(
            @Value("${hamalog.security.trusted-proxies:127.0.0.1/32,::1/128}") String trustedProxiesProperty,
            @Value("${hamalog.security.trust-cf-connecting-ip:false}") boolean trustCfConnectingIp
    ) {
        this.trustCfConnectingIp = trustCfConnectingIp;
        this.trustedProxyCidrs = parseProperty(trustedProxiesProperty);
        this.trustedProxyMatchers = trustedProxyCidrs.stream()
                .map(this::createMatcher)
                .filter(Objects::nonNull)
                .collect(Collectors.toList());
    }

    public boolean isTrustedProxy(String remoteAddress) {
        if (!StringUtils.hasText(remoteAddress) || trustedProxyMatchers.isEmpty()) {
            return false;
        }
        return trustedProxyMatchers.stream().anyMatch(matcher -> matcher.matches(remoteAddress));
    }

    /**
     * X-Forwarded-For 에서 오른쪽부터 신뢰 프록시가 아닌 첫 주소. 그 전에 IP 가 아닌 값을 만나면 empty
     * (그 왼쪽은 믿을 수 없다). 모두 신뢰 프록시면 맨 왼쪽.
     */
    public Optional<String> extractClientIp(String xForwardedForHeader) {
        if (!StringUtils.hasText(xForwardedForHeader)) {
            return Optional.empty();
        }

        List<String> hops = Stream.of(xForwardedForHeader.split(","))
                .map(String::trim)
                .filter(StringUtils::hasText)
                .toList();
        for (int i = hops.size() - 1; i >= 0; i--) {
            String hop = hops.get(i);
            if ("unknown".equalsIgnoreCase(hop) || !isValidIpLiteral(hop)) {
                return Optional.empty();
            }
            if (!isTrustedProxy(hop)) {
                return Optional.of(hop);
            }
        }
        return hops.isEmpty() ? Optional.empty() : Optional.of(hops.get(0));
    }

    public Optional<String> extractSingleIp(String headerValue) {
        if (!StringUtils.hasText(headerValue)) {
            return Optional.empty();
        }

        String candidate = headerValue.trim();
        return isValidIpLiteral(candidate) ? Optional.of(candidate) : Optional.empty();
    }

    public List<String> getTrustedProxyCidrs() {
        return Collections.unmodifiableList(trustedProxyCidrs);
    }

    public Optional<String> resolveClientIp(HttpServletRequest request) {
        if (request == null) {
            return Optional.empty();
        }

        String remoteAddr = request.getRemoteAddr();
        if (!isTrustedProxy(remoteAddr)) {
            return Optional.ofNullable(remoteAddr);
        }

        if (trustCfConnectingIp) {
            Optional<String> cloudflareClient = extractSingleIp(request.getHeader(CF_CONNECTING_IP));
            if (cloudflareClient.isPresent()) {
                return cloudflareClient;
            }
        }
        return extractClientIp(request.getHeader("X-Forwarded-For"))
                .or(() -> extractSingleIp(request.getHeader("X-Real-IP")))
                .or(() -> Optional.ofNullable(remoteAddr));
    }

    /**
     * 레이트 리밋 키에 쓸 클라이언트 주소. IPv4 는 그대로, <b>IPv6 는 앞 64비트(/64)</b>, IPv4-mapped IPv6 는 IPv4.
     * 가입자 한 명이 보통 /64 하나를 통째로 받으므로 주소 끝만 바꿔 가며 IP 한도를 새로 받지 못하게 한다.
     * IP 가 아니면(unknown 등) 그대로 돌려준다. 로그인 기록·로그에는 원래 주소({@link #resolveClientIp})를 쓴다.
     */
    public static String rateLimitBucket(String ip) {
        if (!StringUtils.hasText(ip) || ip.indexOf(':') < 0 || !ip.matches("^[0-9a-fA-F:.]+$")) {
            return ip;
        }
        try {
            InetAddress address = InetAddress.getByName(ip);
            if (address instanceof Inet4Address) {
                return address.getHostAddress();
            }
            byte[] bytes = address.getAddress();
            return String.format("%x:%x:%x:%x::/64",
                    ((bytes[0] & 0xff) << 8) | (bytes[1] & 0xff), ((bytes[2] & 0xff) << 8) | (bytes[3] & 0xff),
                    ((bytes[4] & 0xff) << 8) | (bytes[5] & 0xff), ((bytes[6] & 0xff) << 8) | (bytes[7] & 0xff));
        } catch (UnknownHostException e) {
            return ip;
        }
    }

    private List<String> parseProperty(String property) {
        if (!StringUtils.hasText(property)) {
            return List.of();
        }

        return Stream.of(property.split(","))
                .map(String::trim)
                .filter(StringUtils::hasText)
                .toList();
    }

    private IpAddressMatcher createMatcher(String cidr) {
        try {
            return new IpAddressMatcher(cidr);
        } catch (IllegalArgumentException ex) {
            log.warn("Ignoring invalid trusted proxy CIDR: {}", cidr, ex);
            return null;
        }
    }

    private boolean isValidIpLiteral(String candidate) {
        // Reject anything that contains non-IP characters to avoid DNS lookups
        if (!candidate.matches("^[0-9a-fA-F:.]+$")) {
            return false;
        }
        try {
            InetAddress.getByName(candidate);
            return true;
        } catch (UnknownHostException e) {
            return false;
        }
    }
}

package com.Hamalog.security;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * {@code hamalog.cors.allowed-origins} (쉼표로 나눈 출처 목록)을 읽은 결과 — CORS 설정과 refresh 쿠키 요청의 Origin 검사가 같이 쓴다.
 *
 * <p>CORS 가 자격 증명(쿠키)을 허용하므로({@code Access-Control-Allow-Credentials: true}) 출처는 <b>정확한 값만</b> 받는다.
 * {@code *}·{@code https://*.example.com} 같은 와일드카드와 {@code null} 은 버리고 ERROR 로그를 남긴다
 * (예전에는 패턴으로 넣어 {@code *} 가 들어오면 모든 사이트에 자격 증명 CORS 를 열었을 것이다). 모두 버려지면 교차 출처 요청은
 * 하나도 허용되지 않는다. 설정이 비었으면 {@link #DEFAULT_ORIGIN} 하나.
 *
 * <p>비교는 브라우저가 보내는 {@code Origin} 형식({@code scheme://host[:port]}, 끝 {@code /} 없음)으로, 대소문자를 가리지 않는다.
 */
public final class AllowedOrigins {

    private static final Logger log = LoggerFactory.getLogger(AllowedOrigins.class);

    /** 설정이 없을 때 (개발 기본값) */
    public static final String DEFAULT_ORIGIN = "http://localhost:3000";

    private final List<String> origins;

    private AllowedOrigins(List<String> origins) {
        this.origins = Collections.unmodifiableList(origins);
    }

    /**
     * @param csv {@code hamalog.cors.allowed-origins} 값 (null·빈 값이면 {@link #DEFAULT_ORIGIN})
     */
    public static AllowedOrigins parse(String csv) {
        if (csv == null || csv.isBlank()) {
            return new AllowedOrigins(List.of(DEFAULT_ORIGIN));
        }
        List<String> origins = new ArrayList<>();
        for (String entry : csv.split(",")) {
            String origin = normalize(entry);
            if (origin.isEmpty()) {
                continue;
            }
            if (origin.contains("*") || origin.equalsIgnoreCase("null")) {
                log.error("[CORS] allowed-origins 의 '{}' 를 버립니다 - 자격 증명(쿠키)을 허용하므로 와일드카드·null 출처는 받지 않습니다. "
                        + "정확한 출처(예: https://hamalog.shop)를 적으세요.", origin);
                continue;
            }
            if (!origins.contains(origin)) {
                origins.add(origin);
            }
        }
        return new AllowedOrigins(origins);
    }

    /** 허용 출처 목록 (정규화한 값, 순서 유지) */
    public List<String> values() {
        return origins;
    }

    /** 요청의 Origin 헤더 값이 허용 목록에 있는지 (대소문자 무시, 끝 {@code /} 무시) */
    public boolean contains(String origin) {
        if (origin == null) {
            return false;
        }
        String normalized = normalize(origin);
        return origins.stream().anyMatch(allowed -> allowed.equalsIgnoreCase(normalized));
    }

    private static String normalize(String origin) {
        String trimmed = origin.trim();
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed.toLowerCase(Locale.ROOT);
    }

    @Override
    public String toString() {
        return "AllowedOrigins" + origins;
    }
}

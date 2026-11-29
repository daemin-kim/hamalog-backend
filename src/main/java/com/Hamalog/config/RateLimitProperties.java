package com.Hamalog.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@ConfigurationProperties(prefix = "hamalog.rate-limit")
@Data
public class RateLimitProperties {
    /** 인증 API: IP + 로그인 ID 버킷 */
    private Auth auth = new Auth();
    /** 인증 API: IP 버킷 (로그인 ID 를 바꿔 가며 두드리는 것 방지, 공유 IP 를 고려해 넉넉하게) */
    private AuthIp authIp = new AuthIp();
    /** 인증된 API: 회원(토큰) 버킷, 토큰이 없으면 IP */
    private Api api = new Api();
    private long degradeSeconds = 300;
    private boolean metricsEnabled = true;

    @Data
    public static class Auth {
        private int perMinute = 5;
        private int perHour = 20;
    }

    @Data
    public static class AuthIp {
        private int perMinute = 30;
        private int perHour = 300;
    }

    @Data
    public static class Api {
        private int perMinute = 60;
        private int perHour = 1000;
    }
}

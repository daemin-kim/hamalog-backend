package com.Hamalog.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * Apple로 로그인(iOS 네이티브) 설정
 *
 * <p>identity token·서버 간 알림 JWT 검증에 쓰는 값과, 토큰 교환·폐기(App Store 지침 5.1.1(v))에 쓸
 * 팀 키 자리를 둔다. {@code clientId} 가 비어 있으면 Apple 로그인을 거부한다(fail-closed).
 */
@Configuration
@ConfigurationProperties(prefix = "hamalog.oauth2.apple")
@Data
public class AppleLoginProperties {

    /** identity token 의 aud. 네이티브 앱은 번들 ID (예: com.hamalog.app) */
    private String clientId;

    /** identity token 의 iss */
    private String issuer = "https://appleid.apple.com";

    /** Apple 공개키(JWKS) 주소 */
    private String keysUrl = "https://appleid.apple.com/auth/keys";

    /** 공개키 캐시 유지 시간(초). 모르는 kid 가 오면 이 시간과 무관하게 다시 받는다(최소 간격 있음) */
    private long keysCacheSeconds = 3600;

    // ===== 토큰 교환·폐기용 (client_secret = 팀 키로 서명한 ES256 JWT). 아직 미설정 → 교환·폐기는 건너뛴다 =====

    /** Apple Developer Team ID (10자) */
    private String teamId;

    /** Sign in with Apple 용 키의 Key ID (10자) */
    private String keyId;

    /** 위 키의 .p8 개인키 PEM 내용 (환경 변수로 주입, 저장소에 넣지 않는다) */
    private String privateKey;

    private String tokenUrl = "https://appleid.apple.com/auth/token";

    private String revokeUrl = "https://appleid.apple.com/auth/revoke";
}

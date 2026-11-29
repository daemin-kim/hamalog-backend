package com.Hamalog.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * 카카오 앱(네이티브 SDK) 로그인 설정
 *
 * <p>앱이 보낸 카카오 액세스 토큰이 하마로그 카카오 앱에서 발급된 것인지 {@code app_id} 로 확인한다.
 * 다른 카카오 앱에서 받은 토큰을 재사용하는 공격을 막기 위한 값이라, 비어 있으면 토큰 로그인을 거부한다(fail-closed).
 */
@Configuration
@ConfigurationProperties(prefix = "hamalog.oauth2.kakao")
@Data
public class KakaoLoginProperties {

    /** 카카오 디벨로퍼스 > 내 애플리케이션 > 앱 ID (숫자, 비밀값 아님) */
    private Long appId;

    /** 카카오 API 기본 주소 (테스트에서만 바꾼다) */
    private String apiBaseUrl = "https://kapi.kakao.com";
}

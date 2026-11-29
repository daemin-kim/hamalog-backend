package com.Hamalog.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * 약관 설정
 *
 * <p>{@code version} 은 현재 시행 중인 필수 약관(이용약관·개인정보 수집·이용) 버전이다.
 * 회원가입·약관 동의 요청은 이 값과 같은 버전을 보내야 하고, 저장된 동의 버전이 이 값과 다르면
 * 로그인·프로필 응답의 {@code termsConsentRequired} 가 true 가 되어 앱이 약관 화면을 다시 띄운다.
 * 약관을 개정할 때는 이 값(TERMS_VERSION)과 앱의 약관 버전 상수를 함께 올린다.
 */
@Configuration
@ConfigurationProperties(prefix = "hamalog.terms")
@Data
public class TermsProperties {

    private String version = "v1";
}

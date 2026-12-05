package com.Hamalog.config;

import com.Hamalog.security.CurrentPrincipalArgumentResolver;
import com.Hamalog.security.consent.TermsConsentInterceptor;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverters;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * WebMvc 설정 - React Native 환경 호환성 지원
 *
 * RN에서 FormData의 JSON 파트가 text/plain이나 application/octet-stream으로
 * 전송될 수 있어 이를 처리하기 위한 설정입니다.
 */
@Configuration
public class WebMvcConfig implements WebMvcConfigurer {

    private static final MediaType TEXT_PLAIN_UTF8 = new MediaType("text", "plain", StandardCharsets.UTF_8);

    private final TextPlainJsonHttpMessageConverter textPlainJsonConverter;
    private final TermsConsentInterceptor termsConsentInterceptor;

    public WebMvcConfig(TextPlainJsonHttpMessageConverter textPlainJsonConverter,
                        TermsConsentInterceptor termsConsentInterceptor) {
        this.textPlainJsonConverter = textPlainJsonConverter;
        this.termsConsentInterceptor = termsConsentInterceptor;
    }

    /**
     * 약관 미동의 회원의 건강 기록 쓰기 차단. 막을 경로·메서드는 HealthDataWritePaths 한 곳에서 관리한다.
     */
    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(termsConsentInterceptor).addPathPatterns("/**");
    }

    /**
     * {@code @CurrentMemberId Long} · {@code @CurrentSessionId String} 컨트롤러 인자 (인증 주체에서 채움)
     */
    @Override
    public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
        resolvers.add(new CurrentPrincipalArgumentResolver());
    }

    /**
     * text/plain 으로 온 JSON 본문을 읽는다 (RN FormData 의 JSON 파트).
     *
     * <p>Spring Framework 7 · Spring Boot 4 의 변환기 설정 방식. 예전 {@code extendMessageConverters} 의
     * {@code instanceof MappingJackson2HttpMessageConverter} 는 Jackson 3 변환기({@link JacksonJsonHttpMessageConverter})를
     * 찾지 못해 아무 일도 하지 않는다 (JsonContentTypeE2ETest 가 지킨다).
     */
    @Override
    public void configureMessageConverters(HttpMessageConverters.ServerBuilder builder) {
        // 기본 변환기보다 앞에 둔다 (읽기 전용 - 응답은 Jackson 이 application/json 으로 쓴다)
        builder.addCustomConverter(textPlainJsonConverter);
        // Jackson 변환기도 text/plain 을 JSON 으로 읽게 한다
        builder.configureMessageConverters(converter -> {
            if (converter instanceof JacksonJsonHttpMessageConverter jackson) {
                List<MediaType> supportedMediaTypes = new ArrayList<>(jackson.getSupportedMediaTypes());
                if (!supportedMediaTypes.contains(MediaType.TEXT_PLAIN)) {
                    supportedMediaTypes.add(MediaType.TEXT_PLAIN);
                }
                if (!supportedMediaTypes.contains(TEXT_PLAIN_UTF8)) {
                    supportedMediaTypes.add(TEXT_PLAIN_UTF8);
                }
                jackson.setSupportedMediaTypes(supportedMediaTypes);
            }
        });
    }
}

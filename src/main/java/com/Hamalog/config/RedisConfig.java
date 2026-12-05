package com.Hamalog.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.serializer.GenericJacksonJsonRedisSerializer;
import org.springframework.data.redis.serializer.StringRedisSerializer;

@Configuration
@ConditionalOnProperty(name = "spring.data.redis.host")
public class RedisConfig {

    @Bean
    public RedisTemplate<String, Object> redisTemplate(RedisConnectionFactory connectionFactory) {
        RedisTemplate<String, Object> template = new RedisTemplate<>();
        template.setConnectionFactory(connectionFactory);

        // Key serializer
        template.setKeySerializer(new StringRedisSerializer());
        template.setHashKeySerializer(new StringRedisSerializer());

        // Value serializer
        template.setValueSerializer(valueSerializer());
        template.setHashValueSerializer(valueSerializer());

        template.afterPropertiesSet();
        return template;
    }

    /**
     * 값은 JSON 으로 저장한다 (문자열 "abc" → {@code "abc"}, 따옴표 포함).
     *
     * <p>저장하는 값은 모두 문자열(토큰 차단 표시·세션 폐기·CSRF 토큰·복구 토큰의 회원 ID)이라 타입 정보(@class)를 쓰지 않는다.
     * 예전 GenericJackson2JsonRedisSerializer 도 문자열에는 타입 정보를 붙이지 않았으므로 저장 형식이 같다 - 배포 중 예전 버전이 쓴
     * 값을 그대로 읽는다 (RedisValueFormatTest). 임의 클래스를 되살리는 기본 타입 지정(default typing)은 켜지 않는다.
     */
    static GenericJacksonJsonRedisSerializer valueSerializer() {
        return GenericJacksonJsonRedisSerializer.builder().build();
    }
}

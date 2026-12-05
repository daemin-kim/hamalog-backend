package com.Hamalog.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.serializer.RedisSerializer;

/**
 * Redis 에 저장하는 값의 바이트 형식 고정.
 *
 * <p>배포 중에는 예전 버전이 쓴 값(토큰 차단 목록·세션 폐기·CSRF 토큰·복구 토큰)을 새 버전이 읽는다.
 * 저장하는 값은 모두 문자열이고 JSON 문자열(따옴표 포함)로 저장된다 - 직렬화 라이브러리를 바꿔도 같아야 한다.
 */
@DisplayName("Redis 값 형식 (배포 전후 호환)")
class RedisValueFormatTest {

    private final RedisTemplate<String, Object> template =
            new RedisConfig().redisTemplate(mock(RedisConnectionFactory.class));

    @SuppressWarnings("unchecked")
    private RedisSerializer<Object> value() {
        return (RedisSerializer<Object>) template.getValueSerializer();
    }

    @SuppressWarnings("unchecked")
    private RedisSerializer<Object> hashValue() {
        return (RedisSerializer<Object>) template.getHashValueSerializer();
    }

    private static byte[] bytes(String raw) {
        return raw.getBytes(StandardCharsets.UTF_8);
    }

    @Test
    @DisplayName("문자열은 따옴표로 감싼 JSON 문자열로 저장한다 (\"abc\" ↔ \"\\\"abc\\\"\")")
    void stringIsStoredAsJsonString() {
        assertThat(value().serialize("abc")).isEqualTo(bytes("\"abc\""));
        assertThat(value().serialize("1")).isEqualTo(bytes("\"1\""));
        assertThat(value().serialize("blacklisted")).isEqualTo(bytes("\"blacklisted\""));
        assertThat(value().serialize("하마")).isEqualTo(bytes("\"하마\""));
        assertThat(hashValue().serialize("abc")).isEqualTo(bytes("\"abc\""));
    }

    @Test
    @DisplayName("예전 버전이 저장한 값을 그대로 읽는다")
    void readsPreviouslyStoredValues() {
        assertThat(value().deserialize(bytes("\"abc\""))).isEqualTo("abc");
        assertThat(value().deserialize(bytes("\"1\""))).isEqualTo("1");
        assertThat(value().deserialize(bytes("\"42\""))).isEqualTo("42");
        assertThat(value().deserialize(bytes("\"하마\""))).isEqualTo("하마");
        assertThat(hashValue().deserialize(bytes("\"abc\""))).isEqualTo("abc");
    }

    @Test
    @DisplayName("값이 없으면 null")
    void emptyIsNull() {
        assertThat(value().deserialize(null)).isNull();
        assertThat(value().deserialize(new byte[0])).isNull();
    }
}

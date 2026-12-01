package com.Hamalog.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Jackson 은 3 (tools.jackson) 만 쓴다.
 *
 * <p>Spring Boot 4 의 ObjectMapper 빈·HTTP 변환기·Redis 직렬화기는 Jackson 3 이다. 그런데 jjwt-jackson·springdoc(swagger-core)
 * 때문에 Jackson 2 (com.fasterxml.jackson.databind) 도 클래스패스에 남아 있어서, 예전 import 를 써도 컴파일은 된다.
 * 그런 코드는 Spring 이 설정한 매퍼를 주입받지 못하거나(빈 없음) {@code instanceof MappingJackson2HttpMessageConverter} 처럼
 * 아무 일도 하지 않는다. 어노테이션(com.fasterxml.jackson.annotation)은 Jackson 3 도 그대로 쓴다.
 */
@DisplayName("Jackson 3 만 쓴다 (Jackson 2 databind·core·datatype 금지)")
class JacksonVersionRulesTest {

    private static JavaClasses mainClasses;

    @BeforeAll
    static void setUp() {
        mainClasses = new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages("com.Hamalog");
    }

    @Test
    @DisplayName("운영 코드는 com.fasterxml.jackson.databind·core·datatype 에 의존하지 않는다 (어노테이션만 허용)")
    void noJackson2Databind() {
        noClasses()
                .should().dependOnClassesThat().resideInAnyPackage(
                        "com.fasterxml.jackson.databind..",
                        "com.fasterxml.jackson.core..",
                        "com.fasterxml.jackson.datatype..",
                        "com.fasterxml.jackson.module..")
                .because("Spring Boot 4 는 Jackson 3 (tools.jackson) 을 쓴다. Jackson 2 는 다른 라이브러리 때문에 남아 있을 뿐이다")
                .check(mainClasses);
    }

    @Test
    @DisplayName("Spring 의 Jackson 2 전용 클래스(MappingJackson2HttpMessageConverter·Jackson2ObjectMapperBuilder·GenericJackson2JsonRedisSerializer)를 쓰지 않는다")
    void noSpringJackson2Integrations() {
        noClasses()
                .should().dependOnClassesThat().haveFullyQualifiedName(
                        "org.springframework.http.converter.json.MappingJackson2HttpMessageConverter")
                .orShould().dependOnClassesThat().haveFullyQualifiedName(
                        "org.springframework.http.converter.json.Jackson2ObjectMapperBuilder")
                .orShould().dependOnClassesThat().haveFullyQualifiedName(
                        "org.springframework.data.redis.serializer.GenericJackson2JsonRedisSerializer")
                .orShould().dependOnClassesThat().haveFullyQualifiedName(
                        "org.springframework.data.redis.serializer.Jackson2JsonRedisSerializer")
                .because("Spring Boot 4 가 설정하는 것은 Jackson 3 쪽 (JacksonJsonHttpMessageConverter·JsonMapper·GenericJacksonJsonRedisSerializer)")
                .check(mainClasses);
    }
}

package com.Hamalog.repository.setting;

import static org.assertj.core.api.Assertions.assertThat;

import com.Hamalog.repository.setting.EncryptedValueSampleRepository.EncryptedColumn;
import com.Hamalog.security.encryption.EncryptedLocalDateConverter;
import com.Hamalog.security.encryption.EncryptedStringConverter;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.lang.reflect.Field;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AnnotationTypeFilter;

@DisplayName("키 확인 표본 컬럼 = 암호화해 저장하는 엔티티 필드 전부")
class EncryptedValueSampleRepositoryTest {

    @Test
    @DisplayName("@Convert(Encrypted*Converter) 필드를 새로 만들면 ENCRYPTED_COLUMNS 에도 넣어야 한다 (테이블·기본 키·컬럼 이름)")
    void coversEveryEncryptedField() throws Exception {
        ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(Entity.class));
        Set<EncryptedColumn> fromEntities = new HashSet<>();
        for (BeanDefinition definition : scanner.findCandidateComponents("com.Hamalog.domain")) {
            Class<?> entity = Class.forName(definition.getBeanClassName());
            for (Field field : entity.getDeclaredFields()) {
                Convert convert = field.getAnnotation(Convert.class);
                if (convert != null && (convert.converter() == EncryptedStringConverter.class
                        || convert.converter() == EncryptedLocalDateConverter.class)) {
                    fromEntities.add(new EncryptedColumn(tableOf(entity), columnOf(idField(entity)), columnOf(field)));
                }
            }
        }

        assertThat(fromEntities).as("회원 2 (휴대폰·생년월일) + 마음일기 5 + 증상 메모 1").hasSize(8);
        assertThat(EncryptedValueSampleRepository.ENCRYPTED_COLUMNS).containsExactlyInAnyOrderElementsOf(fromEntities);
    }

    private static String tableOf(Class<?> entity) {
        Table table = entity.getAnnotation(Table.class);
        return table != null && !table.name().isEmpty() ? table.name() : snake(entity.getSimpleName());
    }

    private static Field idField(Class<?> entity) {
        for (Field field : entity.getDeclaredFields()) {
            if (field.isAnnotationPresent(Id.class)) {
                return field;
            }
        }
        throw new AssertionError(entity + " 에 @Id 가 없다");
    }

    private static String columnOf(Field field) {
        Column column = field.getAnnotation(Column.class);
        return column != null && !column.name().isEmpty() ? column.name() : snake(field.getName());
    }

    private static String snake(String camel) {
        return camel.replaceAll("([a-z0-9])([A-Z])", "$1_$2").toLowerCase();
    }
}

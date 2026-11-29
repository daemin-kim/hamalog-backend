package com.Hamalog.domain.medication;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

/**
 * 그룹 색 컬럼 변환. 키(BLUE…)로 저장하고, 읽을 때 예전 자유 hex(#RRGGBB)는 가장 가까운 키로 읽는다.
 *
 * <p>운영 DB 는 Flyway 를 끄고 ddl-auto 로 돌아가므로 V17 의 데이터 변환이 실행되지 않을 수 있다.
 * 변환기가 hex 를 읽어도 깨지지 않게 하고, 다음 저장 때 키로 바뀐다. 값이 없으면 BLUE.
 */
@Converter
public class MedicationGroupColorConverter implements AttributeConverter<MedicationGroupColor, String> {

    @Override
    public String convertToDatabaseColumn(MedicationGroupColor color) {
        return color == null ? null : color.name();
    }

    @Override
    public MedicationGroupColor convertToEntityAttribute(String value) {
        return MedicationGroupColor.fromStoredValue(value).orElse(MedicationGroupColor.BLUE);
    }
}

package com.Hamalog.domain.medication;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

@DisplayName("복약 그룹 색 팔레트 키 (G-I8)")
class MedicationGroupColorTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final MedicationGroupColorConverter converter = new MedicationGroupColorConverter();

    @Test
    @DisplayName("JSON 은 디자인 토큰 키와 같은 소문자, 요청은 대소문자 무시")
    void jsonUsesLowercaseTokenKeys() throws Exception {
        assertThat(objectMapper.writeValueAsString(MedicationGroupColor.TEAL)).isEqualTo("\"teal\"");
        assertThat(objectMapper.readValue("\"blue\"", MedicationGroupColor.class)).isEqualTo(MedicationGroupColor.BLUE);
        assertThat(objectMapper.readValue("\"PINK\"", MedicationGroupColor.class)).isEqualTo(MedicationGroupColor.PINK);
        assertThatThrownBy(() -> objectMapper.readValue("\"#FF0000\"", MedicationGroupColor.class))
                .isInstanceOf(Exception.class);
    }

    @ParameterizedTest(name = "{0} → {1}")
    @CsvSource({
        "#FF0000, RED",
        "#ED4A49, RED",
        "#FFA500, ORANGE",
        "#00FF00, GREEN",
        "#20B2AA, TEAL",
        "#0000FF, BLUE",
        "#189EFF, BLUE",
        "#9370DB, PURPLE",
        "#FF69B4, PINK",
        "#FFD700, YELLOW",
    })
    @DisplayName("예전 자유 hex 는 가장 가까운 팔레트 키로 읽는다")
    void legacyHexMapsToNearest(String hex, MedicationGroupColor expected) {
        assertThat(converter.convertToEntityAttribute(hex)).isEqualTo(expected);
    }

    @Test
    @DisplayName("DB 에는 enum 이름으로 쓰고, 비었거나 모르는 값은 BLUE 로 읽는다")
    void storage() {
        assertThat(converter.convertToDatabaseColumn(MedicationGroupColor.GREEN)).isEqualTo("GREEN");
        assertThat(converter.convertToDatabaseColumn(null)).isNull();
        assertThat(converter.convertToEntityAttribute("GREEN")).isEqualTo(MedicationGroupColor.GREEN);
        assertThat(converter.convertToEntityAttribute("green")).isEqualTo(MedicationGroupColor.GREEN);
        assertThat(converter.convertToEntityAttribute(null)).isEqualTo(MedicationGroupColor.BLUE);
        assertThat(converter.convertToEntityAttribute("rainbow")).isEqualTo(MedicationGroupColor.BLUE);
    }
}

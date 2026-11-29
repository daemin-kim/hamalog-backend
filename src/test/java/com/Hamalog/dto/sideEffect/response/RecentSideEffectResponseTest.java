package com.Hamalog.dto.sideEffect.response;

import static org.assertj.core.api.Assertions.assertThat;

import com.Hamalog.domain.member.Member;
import com.Hamalog.domain.sideEffect.SideEffect;
import com.Hamalog.domain.sideEffect.SideEffectCategory;
import com.Hamalog.domain.sideEffect.SystemSideEffect;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

@DisplayName("증상 응답 DTO 테스트")
class RecentSideEffectResponseTest {

    private final ObjectMapper objectMapper = new ObjectMapper()
            .findAndRegisterModules()
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

    private static SideEffect systemSideEffect(SystemSideEffect definition, long id) {
        SideEffect sideEffect = SideEffect.system(definition);
        ReflectionTestUtils.setField(sideEffect, "sideEffectId", id);
        return sideEffect;
    }

    private static SideEffect customSideEffect(String name, long id) {
        Member owner = Member.builder()
                .loginId("owner@hamalog.com").password("pw").name("소유자").nickName("소유")
                .phoneNumber("01012345678").birth(LocalDate.of(1990, 1, 1)).createdAt(LocalDateTime.now())
                .build();
        ReflectionTestUtils.setField(owner, "memberId", 1L);
        SideEffect sideEffect = SideEffect.custom(owner, name);
        ReflectionTestUtils.setField(sideEffect, "sideEffectId", id);
        return sideEffect;
    }

    @Nested
    @DisplayName("최근 증상 항목")
    class Recent {

        @Test
        @DisplayName("성공: isCustom 필드 이름이 그대로 JSON 에 나간다")
        void success_serializesIsCustom() throws Exception {
            // given
            LocalDateTime lastUsedAt = LocalDateTime.of(2026, 11, 29, 9, 10);
            RecentSideEffectResponse response = RecentSideEffectResponse.of(customSideEffect("충동 조절 안됨", 41L), lastUsedAt);

            // when
            JsonNode json = objectMapper.readTree(objectMapper.writeValueAsString(response));

            // then
            assertThat(json.get("sideEffectId").asLong()).isEqualTo(41L);
            assertThat(json.get("code").isNull()).isTrue();
            assertThat(json.get("name").asText()).isEqualTo("충동 조절 안됨");
            assertThat(json.get("category").isNull()).isTrue();
            assertThat(json.get("isCustom").asBoolean()).isTrue();
            assertThat(json.has("custom")).isFalse();
            assertThat(json.get("lastUsedAt").asText()).isEqualTo("2026-11-29T09:10:00");
        }

        @Test
        @DisplayName("성공: 시스템 증상은 code·category 를 포함한다")
        void success_systemSideEffect() {
            // when
            RecentSideEffectResponse response = RecentSideEffectResponse.of(
                    systemSideEffect(SystemSideEffect.HEADACHE, 9L), LocalDateTime.now());

            // then
            assertThat(response.code()).isEqualTo("HEADACHE");
            assertThat(response.category()).isEqualTo(SideEffectCategory.PHYSICAL);
            assertThat(response.isCustom()).isFalse();
        }
    }

    @Nested
    @DisplayName("증상 카탈로그")
    class Catalog {

        @Test
        @DisplayName("성공: 4개 그룹이 화면 순서대로, 그룹마다 라벨 두 개와 증상이 들어간다")
        void success_groupsInOrder() throws Exception {
            // given
            List<SideEffect> system = List.of(
                    systemSideEffect(SystemSideEffect.DEPRESSED, 1L),
                    systemSideEffect(SystemSideEffect.NAUSEA, 7L),
                    systemSideEffect(SystemSideEffect.HEARTBURN, 8L),
                    systemSideEffect(SystemSideEffect.CONCENTRATION, 19L));
            List<SideEffect> custom = List.of(customSideEffect("충동 조절 안됨", 41L));

            // when
            SideEffectCatalogResponse response = SideEffectCatalogResponse.of(system, custom);
            JsonNode json = objectMapper.readTree(objectMapper.writeValueAsString(response));

            // then
            assertThat(response.groups()).extracting(SideEffectCatalogResponse.SideEffectGroupResponse::group)
                    .containsExactly(SideEffectCategory.EMOTION, SideEffectCategory.PHYSICAL,
                            SideEffectCategory.PHYSIOLOGICAL, SideEffectCategory.COGNITIVE);
            JsonNode physical = json.get("groups").get(1);
            assertThat(physical.get("tabLabel").asText()).isEqualTo("신체");
            assertThat(physical.get("sectionTitle").asText()).isEqualTo("신체 증상");
            assertThat(physical.get("items")).hasSize(2);
            assertThat(physical.get("items").get(0).get("code").asText()).isEqualTo("NAUSEA");
            assertThat(physical.get("items").get(1).get("name").asText()).isEqualTo("속쓰림");
            assertThat(physical.get("items").get(1).get("isCustom").asBoolean()).isFalse();
            assertThat(json.get("groups").get(2).get("items")).isEmpty();
            assertThat(json.get("customItems").get(0).get("isCustom").asBoolean()).isTrue();
        }
    }

    @Nested
    @DisplayName("직접 입력 증상 결과")
    class Custom {

        @Test
        @DisplayName("성공: created 플래그와 isCustom 을 포함한다")
        void success_serializesCreatedFlag() throws Exception {
            // when
            String body = objectMapper.writeValueAsString(
                    CustomSideEffectResponse.of(customSideEffect("충동 조절 안됨", 41L), true));
            JsonNode json = objectMapper.readTree(body);

            // then
            assertThat(json.get("created").asBoolean()).isTrue();
            assertThat(json.get("isCustom").asBoolean()).isTrue();
            assertThat(json.get("sortOrder").asInt()).isZero();
        }
    }
}

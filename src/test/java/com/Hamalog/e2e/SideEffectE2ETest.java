package com.Hamalog.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.Hamalog.config.TestClockConfig;
import com.Hamalog.domain.member.Member;
import com.Hamalog.domain.sideEffect.SystemSideEffect;
import com.Hamalog.dto.sideEffect.request.CustomSideEffectCreateRequest;
import com.Hamalog.dto.sideEffect.request.SideEffectRecordRequest;
import com.Hamalog.dto.sleep.request.SleepRecordCreateRequest;
import com.Hamalog.repository.sideEffect.SideEffectRecentHideRepository;
import com.Hamalog.repository.sideEffect.SideEffectRepository;
import com.Hamalog.repository.sleep.SleepRecordRepository;
import com.Hamalog.service.auth.MemberDeletionSchedulerService;
import com.Hamalog.service.sideEffect.RecentSideEffectService;
import com.Hamalog.service.sideEffect.SideEffectCatalogService;
import com.Hamalog.service.sideEffect.SideEffectMasterDataService;
import com.Hamalog.service.sideEffect.SideEffectService;
import com.Hamalog.service.sleep.SleepRecordService;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 증상(부작용) 마스터·직접 입력·최근 증상·기록 E2E 테스트 (G12)
 */
@DisplayName("E2E: 증상 기록 시나리오")
class SideEffectE2ETest extends BaseE2ETest {

    @Autowired
    private org.springframework.jdbc.core.JdbcTemplate jdbcTemplate;

    @Autowired
    private SideEffectMasterDataService sideEffectMasterDataService;

    @Autowired
    private SideEffectRepository sideEffectRepository;

    @Autowired
    private SideEffectRecentHideRepository sideEffectRecentHideRepository;

    @Autowired
    private SleepRecordRepository sleepRecordRepository;

    @Autowired
    private MemberDeletionSchedulerService memberDeletionSchedulerService;

    @Autowired
    private SideEffectCatalogService sideEffectCatalogService;

    @Autowired
    private SideEffectService sideEffectService;

    @Autowired
    private RecentSideEffectService recentSideEffectService;

    @Autowired
    private SleepRecordService sleepRecordService;

    @PersistenceContext
    private EntityManager entityManager;

    // ========== 도우미 ==========

    private JsonNode getJson(String url) throws Exception {
        String body = mockMvc.perform(get(url).header("Authorization", bearerToken()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body);
    }

    private long systemSideEffectId(String code) throws Exception {
        for (JsonNode group : getJson("/side-effect/catalog").get("groups")) {
            for (JsonNode item : group.get("items")) {
                if (code.equals(item.get("code").asText())) {
                    return item.get("sideEffectId").asLong();
                }
            }
        }
        throw new AssertionError("catalog 에 없음: " + code);
    }

    private long createCustom(String name, int expectedStatus) throws Exception {
        String body = mockMvc.perform(post("/side-effect/custom")
                        .header("Authorization", bearerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(java.util.Map.of("name", name))))
                .andExpect(status().is(expectedStatus))
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).get("sideEffectId").asLong();
    }

    private String recordJson(long[][] items) {
        StringBuilder sb = new StringBuilder("{\"sideEffects\":[");
        for (int i = 0; i < items.length; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append("{\"sideEffectId\":").append(items[i][0]).append(",\"degree\":").append(items[i][1]).append('}');
        }
        return sb.append("]}").toString();
    }

    private long createRecord(long[][] items) throws Exception {
        String body = mockMvc.perform(post("/side-effect/record")
                        .header("Authorization", bearerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(recordJson(items)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).get("sideEffectRecordId").asLong();
    }

    private List<Long> recentIds() throws Exception {
        List<Long> ids = new ArrayList<>();
        getJson("/side-effect/recent").forEach(item -> ids.add(item.get("sideEffectId").asLong()));
        return ids;
    }

    private String loginAsNewMember(String prefix) throws Exception {
        String loginId = prefix + UUID.randomUUID().toString().substring(0, 8) + "@hamalog.com";
        createTestMember(loginId, TEST_PASSWORD, "다른유저");
        login(loginId, TEST_PASSWORD);
        return loginId;
    }

    // ========== 시나리오 ==========

    @Nested
    @DisplayName("직접 입력 증상 이름 비교 (DB 비교 규칙)")
    class CustomNameCollation {

        @Test
        @Transactional(propagation = Propagation.NOT_SUPPORTED)
        @DisplayName("Cafe 뒤에 Café 를 만들어도 409 가 아니다 - MySQL(ai_ci, 유니크 제약과 같은 기준)이면 같은 증상(200), H2 면 다른 증상(201)")
        void accentVariantIsNotConflict() throws Exception {
            loginAsTestMember();
            long cafe = createCustom("Cafe", 201);
            boolean mysql = Boolean.TRUE.equals(jdbcTemplate.execute(
                    (org.springframework.jdbc.core.ConnectionCallback<Boolean>) connection ->
                            connection.getMetaData().getDatabaseProductName().toLowerCase().contains("mysql")));

            if (mysql) {
                assertThat(createCustom("Café", 200)).isEqualTo(cafe);
            } else {
                assertThat(createCustom("Café", 201)).isNotEqualTo(cafe);
            }
        }
    }

    @Nested
    @DisplayName("시나리오 1: 증상 목록(카탈로그)")
    class Catalog {

        @Test
        @DisplayName("시작 시 시드된 19개가 그룹 순서·화면 순서대로 내려온다")
        void catalogHasSeededSymptoms() throws Exception {
            loginAsTestMember();

            mockMvc.perform(get("/side-effect/catalog").header("Authorization", bearerToken()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.groups", hasSize(4)))
                    .andExpect(jsonPath("$.groups[0].group").value("EMOTION"))
                    .andExpect(jsonPath("$.groups[0].tabLabel").value("감정 변화"))
                    .andExpect(jsonPath("$.groups[0].sectionTitle").value("감정 관련 증상"))
                    .andExpect(jsonPath("$.groups[0].items", hasSize(6)))
                    .andExpect(jsonPath("$.groups[1].group").value("PHYSICAL"))
                    .andExpect(jsonPath("$.groups[1].items", hasSize(7)))
                    .andExpect(jsonPath("$.groups[1].items[0].code").value("NAUSEA"))
                    .andExpect(jsonPath("$.groups[1].items[1].code").value("HEARTBURN"))
                    .andExpect(jsonPath("$.groups[1].items[1].name").value("속쓰림"))
                    .andExpect(jsonPath("$.groups[2].items", hasSize(3)))
                    .andExpect(jsonPath("$.groups[3].group").value("COGNITIVE"))
                    .andExpect(jsonPath("$.groups[3].items[0].name").value("주의력 저하(멍함)"))
                    .andExpect(jsonPath("$.groups[3].items[0].isCustom").value(false))
                    .andExpect(jsonPath("$.customItems", hasSize(0)));
        }

        @Test
        @DisplayName("시더를 다시 돌려도 중복 생성되지 않는다")
        void seederIsIdempotent() {
            SideEffectMasterDataService.SyncResult result = sideEffectMasterDataService.syncSystemSideEffects();

            assertThat(result.inserted()).isZero();
            assertThat(sideEffectRepository.findSystemSideEffects()).hasSize(SystemSideEffect.values().length);
        }
    }

    @Nested
    @DisplayName("시나리오 2: 직접 입력 → 기록 → 최근 & MY → 숨기기")
    class RecentFlow {

        @Test
        @DisplayName("직접 입력 증상은 바로 최근에 보이고, 숨긴 증상은 다시 기록하면 돌아온다")
        void fullFlow() throws Exception {
            loginAsTestMember();
            long headacheId = systemSideEffectId("HEADACHE");

            // 1. 직접 입력 → 201, 같은 이름(공백 무시) 다시 → 200 같은 ID
            long customId = createCustom("충동 조절 안됨", 201);
            assertThat(createCustom("충동조절 안됨", 200)).isEqualTo(customId);
            // 시스템 증상과 같은 이름이면 시스템 증상을 돌려준다
            assertThat(createCustom("두통", 200)).isEqualTo(headacheId);

            // 2. 추가 직후 최근 & MY 맨 앞, 카탈로그 customItems 에도 있음
            assertThat(recentIds()).containsExactly(customId);
            mockMvc.perform(get("/side-effect/catalog").header("Authorization", bearerToken()))
                    .andExpect(jsonPath("$.customItems[0].sideEffectId").value(customId))
                    .andExpect(jsonPath("$.customItems[0].isCustom").value(true));

            // 3. 기록 (심각함 3 + 불편함 2) → 201 + 본문
            mockMvc.perform(post("/side-effect/record")
                            .header("Authorization", bearerToken())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(recordJson(new long[][]{{headacheId, 3}, {customId, 2}})))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.memberId").value(testMember.getMemberId()))
                    .andExpect(jsonPath("$.createdAt").exists())
                    .andExpect(jsonPath("$.sideEffects", hasSize(2)))
                    .andExpect(jsonPath("$.sideEffects[0].code").value("HEADACHE"))
                    .andExpect(jsonPath("$.sideEffects[0].degree").value(3))
                    .andExpect(jsonPath("$.sideEffects[1].isCustom").value(true));
            assertThat(recentIds()).containsExactlyInAnyOrder(headacheId, customId);

            // 4. 두통 숨기기 → 최근에서만 빠짐
            mockMvc.perform(delete("/side-effect/recent/{id}", headacheId).header("Authorization", bearerToken()))
                    .andExpect(status().isNoContent());
            assertThat(recentIds()).containsExactly(customId);

            // 5. 다시 기록하면 다시 보임. 앱 Clock 이 고정(TestClockConfig.NOW)이라 숨긴 시각과 기록 시각이 같아지므로
            //    숨긴 것을 1분 전으로 돌려 '숨긴 뒤 시간이 흘러 다시 기록' 한 상황을 만든다.
            //    (모든 사용 시각이 NOW 로 같아 순서는 여기서 보지 않는다 - 최신순은 RecentSideEffectServiceTest)
            sideEffectRecentHideRepository.updateHiddenAt(
                    testMember.getMemberId(), headacheId, TestClockConfig.NOW.minusMinutes(1));
            createRecord(new long[][]{{headacheId, 1}});
            assertThat(recentIds()).containsExactlyInAnyOrder(headacheId, customId);
        }
    }

    @Nested
    @DisplayName("시나리오 3: 기록 검증")
    class RecordValidation {

        @Test
        @DisplayName("심각도 4 → 400, 같은 증상 두 번 → 400, 없는 증상 → 404")
        void invalidRecords() throws Exception {
            loginAsTestMember();
            long nauseaId = systemSideEffectId("NAUSEA");

            mockMvc.perform(post("/side-effect/record")
                            .header("Authorization", bearerToken())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(recordJson(new long[][]{{nauseaId, 4}})))
                    .andExpect(status().isBadRequest());

            mockMvc.perform(post("/side-effect/record")
                            .header("Authorization", bearerToken())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(recordJson(new long[][]{{nauseaId, 1}, {nauseaId, 2}})))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("DUPLICATE_SIDE_EFFECT_IN_RECORD"));

            mockMvc.perform(post("/side-effect/record")
                            .header("Authorization", bearerToken())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(recordJson(new long[][]{{999_999L, 1}})))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("SIDE_EFFECT_NOT_FOUND"));
        }

        @Test
        @DisplayName("예전 형식(memberId·createdAt 포함)도 받아서 무시한다")
        void legacyBodyAccepted() throws Exception {
            loginAsTestMember();
            long nauseaId = systemSideEffectId("NAUSEA");

            mockMvc.perform(post("/side-effect/record")
                            .header("Authorization", bearerToken())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(String.format(
                                    "{\"memberId\":%d,\"createdAt\":\"2020-01-01T00:00:00\",\"sideEffects\":[{\"sideEffectId\":%d,\"degree\":2}]}",
                                    testMember.getMemberId() + 999, nauseaId)))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.memberId").value(testMember.getMemberId()))
                    .andExpect(jsonPath("$.createdAt").value(org.hamcrest.Matchers.startsWith(
                            String.valueOf(java.time.LocalDate.now().getYear()))));
        }
    }

    @Nested
    @DisplayName("시나리오 4: 다른 회원의 my 증상 (실제 요청처럼 트랜잭션 없이)")
    class OwnershipWithoutTestTransaction {

        // BaseE2ETest 는 테스트 전체를 트랜잭션으로 감싸 지연 로딩이 항상 성공한다.
        // 운영(open-in-view=false)과 같게 소유권 검증이 지연 로딩 없이 동작하는지 트랜잭션을 꺼서 확인한다.

        @Test
        @Transactional(propagation = Propagation.NOT_SUPPORTED)
        @DisplayName("본인 my 증상은 기록·숨기기 가능, 다른 회원은 기록·숨기기 404 이고 목록에도 안 보인다")
        void customSideEffectIsPrivate() throws Exception {
            // given: 회원 A 가 my 증상을 만들고 기록
            loginAsTestMember();
            long customId = createCustom("A의 증상" + UUID.randomUUID().toString().substring(0, 4), 201);
            long recordId = createRecord(new long[][]{{customId, 2}});
            mockMvc.perform(get("/side-effect/{id}", recordId).header("Authorization", bearerToken()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.sideEffects[0].isCustom").value(true));

            // when: 회원 B
            loginAsNewMember("other");

            // then
            mockMvc.perform(post("/side-effect/record")
                            .header("Authorization", bearerToken())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(recordJson(new long[][]{{customId, 1}})))
                    .andExpect(status().isNotFound());
            mockMvc.perform(delete("/side-effect/recent/{id}", customId).header("Authorization", bearerToken()))
                    .andExpect(status().isNotFound());
            mockMvc.perform(get("/side-effect/{id}", recordId).header("Authorization", bearerToken()))
                    .andExpect(status().isNotFound());
            mockMvc.perform(get("/side-effect/catalog").header("Authorization", bearerToken()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.customItems", hasSize(0)));
            assertThat(recentIds()).doesNotContain(customId);

            // 회원 A 는 자기 증상을 숨길 수 있다
            login(testLoginId, TEST_PASSWORD);
            mockMvc.perform(delete("/side-effect/recent/{id}", customId).header("Authorization", bearerToken()))
                    .andExpect(status().isNoContent());
            assertThat(recentIds()).doesNotContain(customId);
        }
    }

    @Nested
    @DisplayName("시나리오 5: 회원 영구 삭제")
    class MemberPurge {

        @Test
        @DisplayName("my 증상·숨김·기록·수면 기록이 있어도 FK 순서대로 모두 지워진다")
        void purgeDeletesSymptomAndSleepData() {
            // given: 로그인한 적 없는 회원 (로그인 이력·리프레시 토큰 정리는 이 테스트 범위 밖)
            Member member = createTestMember(
                    "purge" + UUID.randomUUID().toString().substring(0, 8) + "@hamalog.com", TEST_PASSWORD, "탈퇴유저");
            Long memberId = member.getMemberId();
            long headacheId = sideEffectRepository.findByCodeIn(List.of("HEADACHE")).get(0).getSideEffectId();
            long customId = sideEffectCatalogService.createCustomSideEffect(
                    memberId, new CustomSideEffectCreateRequest("탈퇴 전 증상")).sideEffectId();
            sideEffectService.createSideEffectRecord(memberId, new SideEffectRecordRequest(null, List.of(
                    new SideEffectRecordRequest.SideEffectItem(headacheId, 1),
                    new SideEffectRecordRequest.SideEffectItem(customId, 3))));
            recentSideEffectService.hideFromRecent(memberId, headacheId);
            recentSideEffectService.hideFromRecent(memberId, customId);
            // 탈퇴 예정일 비교는 앱 Clock(TestClockConfig.NOW) 기준
            LocalDateTime now = TestClockConfig.NOW;
            sleepRecordService.createSleepRecord(memberId, new SleepRecordCreateRequest(
                    now.minusHours(8), now.minusMinutes(5), true));
            member.scheduleDeletion(now.minusDays(31), 30);
            memberRepository.saveAndFlush(member);
            // 운영 스케줄러처럼 빈 영속성 컨텍스트에서 돌린다 (위에서 만든 엔티티가 남아 있으면 삭제가 꼬임)
            entityManager.clear();

            // when
            memberDeletionSchedulerService.purgeScheduledMembers();
            entityManager.flush();
            entityManager.clear();

            // then
            assertThat(memberRepository.findById(memberId)).isEmpty();
            assertThat(sideEffectRepository.findByMember_MemberIdOrderByCreatedAtDesc(memberId)).isEmpty();
            assertThat(sideEffectRecentHideRepository.findByMember_MemberId(memberId)).isEmpty();
            assertThat(sleepRecordRepository.findByMember_MemberIdAndRecordDateBetweenOrderByRecordDateAsc(
                    memberId, now.toLocalDate().minusDays(1), now.toLocalDate())).isEmpty();
            assertThat(sideEffectRepository.findSystemSideEffects()).hasSize(SystemSideEffect.values().length);
        }
    }

    @Nested
    @DisplayName("시나리오 6: 인증 필요")
    class AuthRequired {

        @Test
        @DisplayName("토큰 없이 카탈로그·최근·기록 → 401")
        void unauthorized() throws Exception {
            mockMvc.perform(get("/side-effect/catalog")).andExpect(status().isUnauthorized());
            mockMvc.perform(get("/side-effect/recent")).andExpect(status().isUnauthorized());
            mockMvc.perform(post("/side-effect/custom")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"name\":\"x\"}"))
                    .andExpect(status().isUnauthorized());
        }
    }
}

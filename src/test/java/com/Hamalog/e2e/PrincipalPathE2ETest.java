package com.Hamalog.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.Hamalog.config.TestClockConfig;
import com.Hamalog.domain.activity.LogicalDateRange;
import com.Hamalog.domain.member.Member;
import com.Hamalog.repository.sideEffect.SideEffectRepository;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.ResultActions;

/**
 * 회원 ID 를 경로·쿼리·본문에 넣지 않는 토큰 회원 기준 경로.
 *
 * <p>회원 A(기본 테스트 회원)와 B 가 같은 종류의 기록을 하나씩 가진다. 늘 내 것만 보인다.
 * 회원 ID 를 넣던 옛 경로 별칭은 2026-11-30 에 없앴다 — 이제 404 이고, 본문의 옛 {@code memberId}·쿼리의 옛
 * {@code userId} 는 모르는 값이라 무시된다 (누구의 데이터인지는 토큰이 정한다).
 */
@DisplayName("E2E: 토큰 회원 기준 경로 (옛 회원 ID 경로는 404)")
class PrincipalPathE2ETest extends BaseE2ETest {

    private static final LocalDate TODAY = TestClockConfig.NOW.toLocalDate();

    @Autowired
    private SideEffectRepository sideEffectRepository;

    private long memberA;
    private long memberB;
    private String tokenA;
    private String tokenB;

    @BeforeEach
    void setUpTwoMembers() throws Exception {
        String loginB = "other" + UUID.randomUUID().toString().substring(0, 8) + "@hamalog.com";
        Member other = createTestMember(loginB, TEST_PASSWORD, "다른회원");
        memberA = testMember.getMemberId();
        memberB = other.getMemberId();
        login(loginB, TEST_PASSWORD);
        tokenB = bearerToken();
        loginAsTestMember();
        tokenA = bearerToken();
    }

    private ResultActions getAs(String token, String url, Object... params) throws Exception {
        return mockMvc.perform(get(url, params).header("Authorization", token));
    }

    private JsonNode okJson(String token, String url, Object... params) throws Exception {
        String body = getAs(token, url, params).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body);
    }

    private ResultActions createSchedule(String token, String dataJson) throws Exception {
        MockMultipartFile part = new MockMultipartFile("data", "", MediaType.APPLICATION_JSON_VALUE, dataJson.getBytes());
        return mockMvc.perform(multipart("/medication-schedule").file(part).header("Authorization", token));
    }

    private static String scheduleJson(String name) {
        return String.format("""
                {"name": "%s", "startOfAd": "%s", "prescriptionDays": 7, "perDay": 1, "alarmType": "SOUND"}
                """, name, TODAY);
    }

    private ResultActions createDiary(String token, String json) throws Exception {
        return mockMvc.perform(post("/mood-diary")
                .header("Authorization", token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json));
    }

    private static String diaryJson(LocalDate date) {
        return String.format("{\"diaryDate\": \"%s\", \"moodType\": \"HAPPY\", \"diaryType\": \"MOOD_ONLY\"}", date);
    }

    private void recordSymptom(String token, String code) throws Exception {
        long sideEffectId = sideEffectRepository.findByCodeIn(List.of(code)).get(0).getSideEffectId();
        mockMvc.perform(post("/side-effect/record")
                        .header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sideEffects\":[{\"sideEffectId\":" + sideEffectId + ",\"degree\":2}]}"))
                .andExpect(status().isCreated());
    }

    @Nested
    @DisplayName("복약 스케줄 (/medication-schedule)")
    class Schedules {

        @BeforeEach
        void setUpSchedules() throws Exception {
            createSchedule(tokenA, scheduleJson("에이약")).andExpect(status().isCreated())
                    .andExpect(jsonPath("$.memberId").value(memberA));
            createSchedule(tokenB, scheduleJson("비약")).andExpect(status().isCreated())
                    .andExpect(jsonPath("$.memberId").value(memberB));
        }

        @Test
        @DisplayName("GET /medication-schedule: 내 스케줄만 (active 필터 포함)")
        void listIsMine() throws Exception {
            JsonNode mine = okJson(tokenA, "/medication-schedule");
            assertThat(mine.get("totalCount").asLong()).isEqualTo(1);
            assertThat(mine.get("schedules").get(0).get("name").asText()).isEqualTo("에이약");
            assertThat(mine.get("schedules").get(0).get("memberId").asLong()).isEqualTo(memberA);

            assertThat(okJson(tokenA, "/medication-schedule?active=true").get("totalCount").asLong()).isEqualTo(1);
            assertThat(okJson(tokenA, "/medication-schedule?active=false").get("totalCount").asLong()).isZero();
            assertThat(okJson(tokenB, "/medication-schedule").get("schedules").get(0).get("name").asText())
                    .isEqualTo("비약");
        }

        @Test
        @DisplayName("GET /medication-schedule/search: 남의 같은 이름 약은 안 나온다")
        void searchIsMine() throws Exception {
            JsonNode found = okJson(tokenA, "/medication-schedule/search?keyword=약");
            assertThat(found.get("totalCount").asLong()).isEqualTo(1);
            assertThat(found.get("schedules").get(0).get("name").asText()).isEqualTo("에이약");
            getAs(tokenA, "/medication-schedule/search").andExpect(status().isBadRequest());
        }

        @Test
        @DisplayName("등록: data 에 옛 앱의 memberId(남의 ID)가 남아 있어도 무시하고 토큰 회원의 스케줄로 만든다")
        void createIgnoresLegacyMemberId() throws Exception {
            String legacy = String.format("""
                    {"memberId": %d, "name": "옛앱약", "startOfAd": "%s", "prescriptionDays": 7, "perDay": 1,
                     "alarmType": "SOUND"}
                    """, memberB, TODAY);

            createSchedule(tokenA, legacy).andExpect(status().isCreated())
                    .andExpect(jsonPath("$.memberId").value(memberA));

            assertThat(okJson(tokenA, "/medication-schedule").get("totalCount").asLong()).isEqualTo(2);
            assertThat(okJson(tokenB, "/medication-schedule").get("totalCount").asLong()).isEqualTo(1);
        }
    }

    @Nested
    @DisplayName("마음 일기 (/mood-diary)")
    class MoodDiaries {

        private long diaryA;
        private long diaryB;

        @BeforeEach
        void setUpDiaries() throws Exception {
            diaryA = objectMapper.readTree(createDiary(tokenA, diaryJson(TODAY)).andExpect(status().isCreated())
                    .andReturn().getResponse().getContentAsString()).get("moodDiaryId").asLong();
            diaryB = objectMapper.readTree(createDiary(tokenB, diaryJson(TODAY)).andExpect(status().isCreated())
                    .andReturn().getResponse().getContentAsString()).get("moodDiaryId").asLong();
        }

        @Test
        @DisplayName("GET /mood-diary · /date/{date} · /stats · /calendar: 같은 날 쓴 남의 일기는 보이지 않는다")
        void principalPathsAreMine() throws Exception {
            JsonNode list = okJson(tokenA, "/mood-diary");
            assertThat(list.get("totalCount").asLong()).isEqualTo(1);
            assertThat(list.get("diaries").get(0).get("moodDiaryId").asLong()).isEqualTo(diaryA);

            assertThat(okJson(tokenA, "/mood-diary/date/{d}", TODAY).get("moodDiaryId").asLong()).isEqualTo(diaryA);
            assertThat(okJson(tokenB, "/mood-diary/date/{d}", TODAY).get("moodDiaryId").asLong()).isEqualTo(diaryB);
            getAs(tokenA, "/mood-diary/date/{d}", TODAY.minusDays(1)).andExpect(status().isNotFound());

            JsonNode stats = okJson(tokenA, "/mood-diary/stats?startDate={s}&endDate={e}", TODAY.minusDays(6), TODAY);
            assertThat(stats.get("totalWrittenDays").asInt()).isEqualTo(1);

            JsonNode calendar = okJson(tokenA, "/mood-diary/calendar?year={y}&month={m}",
                    TODAY.getYear(), TODAY.getMonthValue());
            assertThat(calendar.get("writtenDays").asInt()).isEqualTo(1);
            assertThat(calendar.toString()).contains("\"moodDiaryId\":" + diaryA).doesNotContain("\"moodDiaryId\":" + diaryB);
        }

        @Test
        @DisplayName("생성: 본문에 옛 앱의 memberId(남의 ID)가 남아 있어도 무시하고 토큰 회원의 일기로 만든다")
        void createIgnoresLegacyMemberId() throws Exception {
            LocalDate yesterday = TODAY.minusDays(1);
            String legacy = String.format(
                    "{\"memberId\": %d, \"diaryDate\": \"%s\", \"moodType\": \"HAPPY\", \"diaryType\": \"MOOD_ONLY\"}",
                    memberB, yesterday);

            createDiary(tokenA, legacy).andExpect(status().isCreated())
                    .andExpect(jsonPath("$.memberId").value(memberA));

            getAs(tokenA, "/mood-diary/date/{d}", yesterday).andExpect(status().isOk());
            getAs(tokenB, "/mood-diary/date/{d}", yesterday).andExpect(status().isNotFound());
            assertThat(okJson(tokenB, "/mood-diary").get("totalCount").asLong()).isEqualTo(1);
        }
    }

    @Nested
    @DisplayName("복약 통계 (/medication-stats)")
    class MedicationStats {

        @BeforeEach
        void setUpSchedules() throws Exception {
            createSchedule(tokenA, scheduleJson("에이약")).andExpect(status().isCreated());
            createSchedule(tokenB, scheduleJson("비약")).andExpect(status().isCreated());
        }

        @Test
        @DisplayName("GET /medication-stats/summary · /adherence: 내 스케줄만 센다")
        void principalPathsAreMine() throws Exception {
            JsonNode summary = okJson(tokenA, "/medication-stats/summary");
            assertThat(summary.get("totalActiveSchedules").asInt()).isEqualTo(1);
            assertThat(summary.toString()).contains("에이약").doesNotContain("비약");

            okJson(tokenA, "/medication-stats/adherence?startDate={s}&endDate={e}", TODAY.minusDays(6), TODAY);
        }
    }

    @Nested
    @DisplayName("증상 기록 (/side-effect)")
    class SideEffects {

        @BeforeEach
        void setUpRecords() throws Exception {
            recordSymptom(tokenA, "HEADACHE");
            recordSymptom(tokenB, "NAUSEA");
        }

        @Test
        @DisplayName("GET /side-effect/record: 내 기록만, date 필터는 04:00 기준 하루")
        void listIsMine() throws Exception {
            JsonNode mine = okJson(tokenA, "/side-effect/record");
            assertThat(mine.get("totalElements").asLong()).isEqualTo(1);
            assertThat(mine.get("records").get(0).get("memberId").asLong()).isEqualTo(memberA);
            assertThat(mine.toString()).contains("HEADACHE").doesNotContain("NAUSEA");

            // 기록 시각은 서버 저장 시각(실제 시계)이라 고정 시계의 TODAY 가 아니라 저장된 시각의 04:00 기준 날짜로 거른다
            LocalDate recordDay = LogicalDateRange.logicalDateOf(
                    LocalDateTime.parse(mine.get("records").get(0).get("createdAt").asText()));
            assertThat(okJson(tokenA, "/side-effect/record?date={d}", recordDay).get("totalElements").asLong())
                    .isEqualTo(1);
            assertThat(okJson(tokenA, "/side-effect/record?date={d}", recordDay.minusDays(1)).get("totalElements").asLong())
                    .isZero();
            getAs(tokenA, "/side-effect/record?from={f}", TODAY).andExpect(status().isBadRequest());
        }

        @Test
        @DisplayName("GET /side-effect/recent: 내 최근 증상만, 옛 userId 쿼리(남의 ID 포함)는 무시한다")
        void recentIsMineAndIgnoresLegacyUserId() throws Exception {
            JsonNode recent = okJson(tokenA, "/side-effect/recent");
            assertThat(recent.toString()).contains("HEADACHE").doesNotContain("NAUSEA");
            assertThat(okJson(tokenA, "/side-effect/recent?userId={id}", memberB)).isEqualTo(recent);
        }
    }

    @Test
    @DisplayName("없앤 옛 경로(회원 ID 를 경로에 넣던 별칭)는 내 ID 로 불러도 404 RESOURCE_NOT_FOUND")
    void removedMemberIdPathsAreNotFound() throws Exception {
        List<String> removedPaths = List.of(
                "/medication-schedule/list/{id}",
                "/medication-schedule/filter/{id}?active=true",
                "/medication-schedule/search/{id}?keyword=약",
                "/mood-diary/list/{id}",
                "/mood-diary/date/{id}?diaryDate=" + TODAY,
                "/mood-diary/stats/{id}?startDate=" + TODAY.minusDays(6) + "&endDate=" + TODAY,
                "/mood-diary/calendar/{id}?year=2026&month=11",
                "/medication-stats/{id}/summary",
                "/medication-stats/{id}/adherence?startDate=" + TODAY.minusDays(6) + "&endDate=" + TODAY,
                "/side-effect/list/{id}");

        for (String path : removedPaths) {
            getAs(tokenA, path, memberA)
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
        }
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {
            "/medication-schedule", "/medication-schedule/search?keyword=a", "/mood-diary", "/mood-diary/date/2026-11-29",
            "/mood-diary/stats?startDate=2026-11-01&endDate=2026-11-29", "/mood-diary/calendar?year=2026&month=11",
            "/medication-stats/summary", "/medication-stats/adherence?startDate=2026-11-01&endDate=2026-11-29",
            "/side-effect/record"
    })
    @DisplayName("토큰 회원 기준 경로는 토큰 없이 401")
    void principalPathsRequireAuthentication(String url) throws Exception {
        mockMvc.perform(get(url)).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("OpenAPI: 회원 ID 를 받는 경로·인자·본문 필드가 없다 (옛 별칭·userId·본문 memberId 모두 문서에서 빠짐)")
    void openApiHasNoMemberIdInputs() throws Exception {
        JsonNode apiDocs = objectMapper.readTree(mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        JsonNode paths = apiDocs.get("paths");

        for (String path : List.of("/medication-schedule", "/medication-schedule/search", "/mood-diary",
                "/mood-diary/date/{diary-date}", "/mood-diary/stats", "/mood-diary/calendar",
                "/medication-stats/summary", "/medication-stats/adherence", "/side-effect/record")) {
            JsonNode operation = paths.path(path).path("get");
            assertThat(operation.isMissingNode()).as(path).isFalse();
            assertThat(operation.path("deprecated").asBoolean(false)).as(path).isFalse();
            assertThat(operation.path("parameters").toString()).as(path)
                    .doesNotContain("\"memberId\"").doesNotContain("member-id");
        }
        paths.fieldNames().forEachRemaining(path -> assertThat(path).doesNotContain("member-id"));

        JsonNode schemas = apiDocs.path("components").path("schemas");
        for (String schema : List.of("MoodDiaryCreateRequest", "MedicationScheduleCreateRequest")) {
            assertThat(schemas.path(schema).isMissingNode()).as(schema).isFalse();
            assertThat(schemas.path(schema).path("properties").has("memberId")).as(schema).isFalse();
        }
        JsonNode recentParams = paths.path("/side-effect/recent").path("get").path("parameters");
        assertThat(recentParams.toString()).doesNotContain("\"userId\"");
    }
}

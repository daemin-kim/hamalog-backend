package com.Hamalog.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.Hamalog.config.TestClockConfig;
import com.Hamalog.domain.member.Member;
import com.Hamalog.repository.sideEffect.SideEffectRepository;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.LocalDate;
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
 * 회원 ID 를 경로·쿼리에 넣지 않는 새 경로(토큰 회원 기준)와, 앱이 옮길 때까지 남기는 옛 경로 별칭.
 *
 * <p>회원 A(기본 테스트 회원)와 B 가 같은 종류의 기록을 하나씩 가진다. 새 경로는 늘 내 것만 보이고,
 * 옛 경로는 내 ID 면 같은 결과·남의 ID 면 403 이다.
 */
@DisplayName("E2E: 토큰 회원 기준 경로와 옛 경로 별칭")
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

    private static String scheduleJson(Long memberIdOrNull, String name) {
        String memberField = memberIdOrNull == null ? "" : "\"memberId\": " + memberIdOrNull + ", ";
        return String.format("""
                {%s"name": "%s", "startOfAd": "%s", "prescriptionDays": 7, "perDay": 1, "alarmType": "SOUND"}
                """, memberField, name, TODAY);
    }

    private ResultActions createDiary(String token, Long memberIdOrNull, LocalDate date) throws Exception {
        String memberField = memberIdOrNull == null ? "" : "\"memberId\": " + memberIdOrNull + ", ";
        return mockMvc.perform(post("/mood-diary")
                .header("Authorization", token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(String.format("{%s\"diaryDate\": \"%s\", \"moodType\": \"HAPPY\", \"diaryType\": \"MOOD_ONLY\"}",
                        memberField, date)));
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
            // A 는 새 앱(memberId 없이), B 는 옛 앱(자기 memberId 를 보냄)
            createSchedule(tokenA, scheduleJson(null, "에이약")).andExpect(status().isCreated())
                    .andExpect(jsonPath("$.memberId").value(memberA));
            createSchedule(tokenB, scheduleJson(memberB, "비약")).andExpect(status().isCreated())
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
        @DisplayName("옛 경로 /list·/search·/filter/{member-id}: 내 ID 면 새 경로와 같은 결과, 남의 ID 면 403")
        void legacyAliases() throws Exception {
            JsonNode viaNew = okJson(tokenA, "/medication-schedule");
            assertThat(okJson(tokenA, "/medication-schedule/list/{id}", memberA)).isEqualTo(viaNew);
            assertThat(okJson(tokenA, "/medication-schedule/filter/{id}", memberA)).isEqualTo(viaNew);
            assertThat(okJson(tokenA, "/medication-schedule/search/{id}?keyword=약", memberA))
                    .isEqualTo(okJson(tokenA, "/medication-schedule/search?keyword=약"));

            getAs(tokenA, "/medication-schedule/list/{id}", memberB).andExpect(status().isForbidden());
            getAs(tokenA, "/medication-schedule/filter/{id}", memberB).andExpect(status().isForbidden());
            getAs(tokenA, "/medication-schedule/search/{id}?keyword=약", memberB).andExpect(status().isForbidden());
        }

        @Test
        @DisplayName("등록: memberId 를 보내지 않으면 토큰 회원, 남의 memberId 면 403 이고 아무것도 만들지 않는다")
        void createUsesPrincipal() throws Exception {
            createSchedule(tokenA, scheduleJson(memberB, "남의이름으로")).andExpect(status().isForbidden());

            assertThat(okJson(tokenB, "/medication-schedule").get("totalCount").asLong()).isEqualTo(1);
            assertThat(okJson(tokenA, "/medication-schedule").get("totalCount").asLong()).isEqualTo(1);
            // 옛 앱처럼 자기 memberId 를 보내면 그대로 된다
            createSchedule(tokenA, scheduleJson(memberA, "옛앱약")).andExpect(status().isCreated());
            assertThat(okJson(tokenA, "/medication-schedule").get("totalCount").asLong()).isEqualTo(2);
        }
    }

    @Nested
    @DisplayName("마음 일기 (/mood-diary)")
    class MoodDiaries {

        private long diaryA;
        private long diaryB;

        @BeforeEach
        void setUpDiaries() throws Exception {
            diaryA = objectMapper.readTree(createDiary(tokenA, null, TODAY).andExpect(status().isCreated())
                    .andReturn().getResponse().getContentAsString()).get("moodDiaryId").asLong();
            diaryB = objectMapper.readTree(createDiary(tokenB, memberB, TODAY).andExpect(status().isCreated())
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
        @DisplayName("옛 경로 /list·/date·/stats·/calendar/{member-id}: 내 ID 면 같은 결과, 남의 ID 면 403")
        void legacyAliases() throws Exception {
            assertThat(okJson(tokenA, "/mood-diary/list/{id}", memberA)).isEqualTo(okJson(tokenA, "/mood-diary"));
            assertThat(okJson(tokenA, "/mood-diary/date/{id}?diaryDate={d}", memberA, TODAY))
                    .isEqualTo(okJson(tokenA, "/mood-diary/date/{d}", TODAY));
            assertThat(okJson(tokenA, "/mood-diary/stats/{id}?startDate={s}&endDate={e}", memberA, TODAY.minusDays(6), TODAY))
                    .isEqualTo(okJson(tokenA, "/mood-diary/stats?startDate={s}&endDate={e}", TODAY.minusDays(6), TODAY));
            assertThat(okJson(tokenA, "/mood-diary/calendar/{id}?year=2026&month=11", memberA))
                    .isEqualTo(okJson(tokenA, "/mood-diary/calendar?year=2026&month=11"));

            getAs(tokenA, "/mood-diary/list/{id}", memberB).andExpect(status().isForbidden());
            getAs(tokenA, "/mood-diary/date/{id}?diaryDate={d}", memberB, TODAY).andExpect(status().isForbidden());
            getAs(tokenA, "/mood-diary/stats/{id}?startDate={s}&endDate={e}", memberB, TODAY.minusDays(6), TODAY)
                    .andExpect(status().isForbidden());
            getAs(tokenA, "/mood-diary/calendar/{id}?year=2026&month=11", memberB).andExpect(status().isForbidden());
        }

        @Test
        @DisplayName("생성: 남의 memberId 면 403 이고 남에게 일기가 생기지 않는다")
        void createWithOtherMemberIdIsForbidden() throws Exception {
            createDiary(tokenA, memberB, TODAY.minusDays(1)).andExpect(status().isForbidden());

            assertThat(okJson(tokenB, "/mood-diary").get("totalCount").asLong()).isEqualTo(1);
            getAs(tokenB, "/mood-diary/date/{d}", TODAY.minusDays(1)).andExpect(status().isNotFound());
            getAs(tokenA, "/mood-diary/date/{d}", TODAY.minusDays(1)).andExpect(status().isNotFound());
        }
    }

    @Nested
    @DisplayName("복약 통계 (/medication-stats)")
    class MedicationStats {

        @BeforeEach
        void setUpSchedules() throws Exception {
            createSchedule(tokenA, scheduleJson(null, "에이약")).andExpect(status().isCreated());
            createSchedule(tokenB, scheduleJson(null, "비약")).andExpect(status().isCreated());
        }

        @Test
        @DisplayName("GET /medication-stats/summary · /adherence: 내 스케줄만 센다")
        void principalPathsAreMine() throws Exception {
            JsonNode summary = okJson(tokenA, "/medication-stats/summary");
            assertThat(summary.get("totalActiveSchedules").asInt()).isEqualTo(1);
            assertThat(summary.toString()).contains("에이약").doesNotContain("비약");

            okJson(tokenA, "/medication-stats/adherence?startDate={s}&endDate={e}", TODAY.minusDays(6), TODAY);
        }

        @Test
        @DisplayName("옛 경로 /{member-id}/summary · /adherence: 내 ID 면 같은 결과, 남의 ID 면 403")
        void legacyAliases() throws Exception {
            assertThat(okJson(tokenA, "/medication-stats/{id}/summary", memberA))
                    .isEqualTo(okJson(tokenA, "/medication-stats/summary"));
            assertThat(okJson(tokenA, "/medication-stats/{id}/adherence?startDate={s}&endDate={e}",
                    memberA, TODAY.minusDays(6), TODAY))
                    .isEqualTo(okJson(tokenA, "/medication-stats/adherence?startDate={s}&endDate={e}",
                            TODAY.minusDays(6), TODAY));

            getAs(tokenA, "/medication-stats/{id}/summary", memberB).andExpect(status().isForbidden());
            getAs(tokenA, "/medication-stats/{id}/adherence?startDate={s}&endDate={e}", memberB, TODAY, TODAY)
                    .andExpect(status().isForbidden());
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

            assertThat(okJson(tokenA, "/side-effect/record?date={d}", TODAY).get("totalElements").asLong()).isEqualTo(1);
            assertThat(okJson(tokenA, "/side-effect/record?date={d}", TODAY.minusDays(1)).get("totalElements").asLong())
                    .isZero();
            getAs(tokenA, "/side-effect/record?from={f}", TODAY).andExpect(status().isBadRequest());
        }

        @Test
        @DisplayName("옛 경로 /list/{member-id}: 내 ID 면 같은 결과, 남의 ID 면 403")
        void legacyListAlias() throws Exception {
            assertThat(okJson(tokenA, "/side-effect/list/{id}?date={d}", memberA, TODAY))
                    .isEqualTo(okJson(tokenA, "/side-effect/record?date={d}", TODAY));
            getAs(tokenA, "/side-effect/list/{id}", memberB).andExpect(status().isForbidden());
        }

        @Test
        @DisplayName("GET /side-effect/recent: 내 최근 증상만, 옛 userId 는 내 것이면 통과·남의 것이면 403")
        void recentIsMine() throws Exception {
            JsonNode recent = okJson(tokenA, "/side-effect/recent");
            assertThat(recent.toString()).contains("HEADACHE").doesNotContain("NAUSEA");
            assertThat(okJson(tokenA, "/side-effect/recent?userId={id}", memberA)).isEqualTo(recent);
            getAs(tokenA, "/side-effect/recent?userId={id}", memberB).andExpect(status().isForbidden());
        }
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {
            "/medication-schedule", "/medication-schedule/search?keyword=a", "/mood-diary", "/mood-diary/date/2026-11-29",
            "/mood-diary/stats?startDate=2026-11-01&endDate=2026-11-29", "/mood-diary/calendar?year=2026&month=11",
            "/medication-stats/summary", "/medication-stats/adherence?startDate=2026-11-01&endDate=2026-11-29",
            "/side-effect/record"
    })
    @DisplayName("새 경로는 토큰 없이 401")
    void newPathsRequireAuthentication(String url) throws Exception {
        mockMvc.perform(get(url)).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("OpenAPI: 새 경로에는 회원 ID 인자가 없고, 옛 경로·옛 userId 는 deprecated")
    void openApiDocumentsNewPathsAndDeprecatedAliases() throws Exception {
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
        for (String path : List.of("/medication-schedule/list/{member-id}", "/medication-schedule/search/{member-id}",
                "/medication-schedule/filter/{member-id}", "/mood-diary/list/{member-id}", "/mood-diary/date/{member-id}",
                "/mood-diary/stats/{member-id}", "/mood-diary/calendar/{member-id}",
                "/medication-stats/{member-id}/summary", "/medication-stats/{member-id}/adherence",
                "/side-effect/list/{member-id}")) {
            assertThat(paths.path(path).path("get").path("deprecated").asBoolean(false)).as(path).isTrue();
        }
        // 등록 본문의 memberId 도 문서에서 deprecated·필수 아님
        JsonNode schemas = apiDocs.path("components").path("schemas");
        for (String schema : List.of("MoodDiaryCreateRequest", "MedicationScheduleCreateRequest")) {
            assertThat(schemas.path(schema).path("properties").path("memberId").path("deprecated").asBoolean(false))
                    .as(schema).isTrue();
            assertThat(schemas.path(schema).path("required").toString()).as(schema).doesNotContain("memberId");
        }
        JsonNode recentParams = paths.path("/side-effect/recent").path("get").path("parameters");
        assertThat(recentParams.toString()).contains("\"userId\"").contains("\"deprecated\":true");
    }
}

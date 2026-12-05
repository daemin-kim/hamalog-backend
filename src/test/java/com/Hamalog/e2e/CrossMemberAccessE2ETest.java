package com.Hamalog.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.Hamalog.config.TestClockConfig;
import com.Hamalog.repository.sideEffect.SideEffectRepository;
import java.time.LocalDate;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.LongFunction;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

/**
 * 리소스 ID 를 받는 모든 API 의 다른 회원 접근 (정책 2026-11-30: 남의 ID 는 없는 ID 와 같은 404 {@code *_NOT_FOUND}, 403 아님).
 *
 * <p>회원 A(기본 테스트 회원)가 만든 리소스의 ID 로 회원 B 가 부르면 없는 ID({@link #MISSING_ID})로 부른 것과 같은 상태·code·message 가
 * 오고, A 의 데이터는 그대로다. 운영(open-in-view=false)처럼 테스트 트랜잭션 없이 실제 커밋으로 확인한다.
 * 소유권 확인 순서도 고정한다 — 남의 ID 에 잘못된 본문을 보내도 400 이 아니라 404 (ID 가 있는지 드러내지 않게).
 */
@DisplayName("E2E: 다른 회원의 리소스 ID 는 없는 ID 와 같은 404 (데이터는 그대로)")
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class CrossMemberAccessE2ETest extends BaseE2ETest {

    private static final LocalDate TODAY = TestClockConfig.NOW.toLocalDate();
    private static final long MISSING_ID = 987_654_321L;
    private static final byte[] PNG = Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNkYPhfDwAChwGA60e6kgAAAABJRU5ErkJggg==");

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private SideEffectRepository sideEffectRepository;

    /** 리소스 주인 */
    private String tokenA;
    /** 남의 ID 를 부르는 회원 */
    private String tokenB;

    @BeforeEach
    void setUpTwoMembers() throws Exception {
        String loginB = "other" + UUID.randomUUID().toString().substring(0, 8) + "@hamalog.com";
        createTestMember(loginB, TEST_PASSWORD, "다른회원");
        login(loginB, TEST_PASSWORD);
        tokenB = bearerToken();
        loginAsTestMember();
        tokenA = bearerToken();
    }

    // ========== 공통 ==========

    // multipart 빌더는 Spring 7 부터 MockHttpServletRequestBuilder 의 하위 타입이 아니다 (공통 부모를 받는다)
    private ResultActions as(String token, AbstractMockHttpServletRequestBuilder<?> request) throws Exception {
        return mockMvc.perform(request.header("Authorization", token));
    }

    private JsonNode json(ResultActions actions) throws Exception {
        return objectMapper.readTree(actions.andReturn().getResponse().getContentAsString());
    }

    private JsonNode okJson(String token, AbstractMockHttpServletRequestBuilder<?> request) throws Exception {
        return json(as(token, request).andExpect(status().isOk()));
    }

    /**
     * B 가 A 의 리소스 ID 로 부른 응답과 없는 ID 로 부른 응답이 같은 404 code·message 인지
     */
    private void assertNotFoundLikeMissing(
            String code, LongFunction<AbstractMockHttpServletRequestBuilder<?>> request, long ownersId) throws Exception {
        JsonNode others = json(as(tokenB, request.apply(ownersId))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(code)));
        JsonNode missing = json(as(tokenB, request.apply(MISSING_ID))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(code)));
        assertThat(others.get("message")).isEqualTo(missing.get("message"));
    }

    private static MockHttpServletRequestBuilder withJson(MockHttpServletRequestBuilder request, String body) {
        return request.contentType(MediaType.APPLICATION_JSON).content(body);
    }

    // ========== 데이터 만들기 ==========

    private long createSchedule(String token, String name, boolean withImage) throws Exception {
        String data = String.format("""
                {"name": "%s", "startOfAd": "%s", "prescriptionDays": 7, "perDay": 1, "alarmType": "SOUND"}
                """, name, TODAY.minusDays(3));
        var request = multipart("/medication-schedule")
                .file(new MockMultipartFile("data", "", MediaType.APPLICATION_JSON_VALUE, data.getBytes()));
        if (withImage) {
            request.file(new MockMultipartFile("image", "pill.png", "image/png", PNG));
        }
        long scheduleId = json(as(token, request).andExpect(status().isCreated())).get("medicationScheduleId").asLong();
        return scheduleId;
    }

    private long addTime(String token, long scheduleId, String takeTime) throws Exception {
        long timeId = json(as(token, withJson(post("/medication-schedule/{id}/times", scheduleId),
                "{\"takeTime\": \"" + takeTime + "\"}")).andExpect(status().isCreated()))
                .get("medicationTimeId").asLong();
        // 시작 전에 등록해 둔 스케줄 (D44: 지금 등록하면 그 전 회차는 BEFORE_REGISTRATION)
        registerScheduleAt(scheduleId, TODAY.minusDays(4).atStartOfDay());
        return timeId;
    }

    private static String recordBody(long scheduleId, Long timeId, LocalDate date) {
        return String.format("""
                {"medicationScheduleId": %d, "medicationTimeId": %s, "isTakeMedication": true,
                 "realTakeTime": "%sT08:05:00", "scheduledDate": "%s"}
                """, scheduleId, timeId, date, date);
    }

    private long createRecord(String token, long scheduleId, long timeId, LocalDate date) throws Exception {
        return json(as(token, withJson(post("/medication-record"), recordBody(scheduleId, timeId, date)))
                .andExpect(status().isCreated())).get("medicationRecordId").asLong();
    }

    private JsonNode schedule(long scheduleId) throws Exception {
        return okJson(tokenA, get("/medication-schedule/{id}", scheduleId));
    }

    private JsonNode times(String token, long scheduleId) throws Exception {
        return okJson(token, get("/medication-schedule/{id}/times", scheduleId));
    }

    private JsonNode records(String token, long scheduleId) throws Exception {
        return okJson(token, get("/medication-record/list/{id}", scheduleId));
    }

    /** A 의 오늘 회차 중 그 시각의 회차 */
    private JsonNode todayDoseOf(long timeId) throws Exception {
        JsonNode daily = okJson(tokenA, get("/medication-doses").param("date", TODAY.toString()));
        for (JsonNode slot : daily.get("slots")) {
            for (JsonNode dose : slot.get("doses")) {
                if (dose.get("timeId").asLong() == timeId) {
                    return dose;
                }
            }
        }
        throw new AssertionError("오늘 회차 없음: timeId=" + timeId);
    }

    // ========== 복약 스케줄 ==========

    @Nested
    @DisplayName("복약 스케줄 /medication-schedule/{id}")
    class Schedule {

        private long scheduleA;

        @BeforeEach
        void setUp() throws Exception {
            scheduleA = createSchedule(tokenA, "A의약", true);
        }

        @Test
        @DisplayName("GET 상세 → SCHEDULE_NOT_FOUND")
        void read() throws Exception {
            assertNotFoundLikeMissing("SCHEDULE_NOT_FOUND", id -> get("/medication-schedule/{id}", id), scheduleA);
        }

        @Test
        @DisplayName("PUT 수정 → SCHEDULE_NOT_FOUND (본문이 잘못돼도 400 이 아니라 404), A 의 스케줄은 그대로")
        void update() throws Exception {
            String valid = String.format("""
                    {"name": "B가바꿈", "startOfAd": "%s", "prescriptionDays": 7, "perDay": 1, "alarmType": "SOUND"}
                    """, TODAY.minusDays(3));
            // 시작일이 처방일보다 앞 → 본인 것이면 400 INVALID_DATE_RANGE (서비스 검증)
            String invalidRange = String.format("""
                    {"name": "B가바꿈", "prescriptionDate": "%s", "startOfAd": "%s", "prescriptionDays": 7, "perDay": 1,
                     "alarmType": "SOUND"}
                    """, TODAY, TODAY.minusDays(3));

            assertNotFoundLikeMissing("SCHEDULE_NOT_FOUND",
                    id -> withJson(put("/medication-schedule/{id}", id), valid), scheduleA);
            assertNotFoundLikeMissing("SCHEDULE_NOT_FOUND",
                    id -> withJson(put("/medication-schedule/{id}", id), invalidRange), scheduleA);

            assertThat(schedule(scheduleA).get("name").asString()).isEqualTo("A의약");
            as(tokenA, withJson(put("/medication-schedule/{id}", scheduleA), invalidRange))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_DATE_RANGE"));
        }

        @Test
        @DisplayName("PATCH 복용 끝내기 → SCHEDULE_NOT_FOUND, A 의 스케줄은 복용 중 그대로")
        void changeActive() throws Exception {
            assertNotFoundLikeMissing("SCHEDULE_NOT_FOUND",
                    id -> withJson(patch("/medication-schedule/{id}/active", id), "{\"active\": false}"), scheduleA);

            assertThat(schedule(scheduleA).get("isActive").asBoolean()).isTrue();
        }

        @Test
        @DisplayName("DELETE 삭제 → SCHEDULE_NOT_FOUND, A 의 스케줄은 남아 있다")
        void deleteSchedule() throws Exception {
            assertNotFoundLikeMissing("SCHEDULE_NOT_FOUND", id -> delete("/medication-schedule/{id}", id), scheduleA);

            schedule(scheduleA);
        }

        @Test
        @DisplayName("PUT 그룹 지정 (B 의 그룹에 A 의 약) → SCHEDULE_NOT_FOUND, A 의 약은 그룹 없음 그대로")
        void assignGroup() throws Exception {
            long groupB = json(as(tokenB, withJson(post("/medication-group"), "{\"name\": \"B그룹\"}"))
                    .andExpect(status().isCreated())).get("groupId").asLong();

            assertNotFoundLikeMissing("SCHEDULE_NOT_FOUND",
                    id -> withJson(put("/medication-schedule/{id}/group", id), "{\"groupId\": " + groupB + "}"),
                    scheduleA);

            assertThat(schedule(scheduleA).get("groupId").isNull()).isTrue();
            assertThat(okJson(tokenB, get("/medication-group/{id}", groupB)).get("scheduleCount").asLong()).isZero();
        }

        @Test
        @DisplayName("GET 사진 → SCHEDULE_NOT_FOUND")
        void readImage() throws Exception {
            assertNotFoundLikeMissing("SCHEDULE_NOT_FOUND", id -> get("/medication-schedule/{id}/image", id), scheduleA);
        }

        @Test
        @DisplayName("PUT 사진 교체 → SCHEDULE_NOT_FOUND, A 의 사진은 그대로")
        void replaceImage() throws Exception {
            String version = schedule(scheduleA).get("imageVersion").asString();

            assertNotFoundLikeMissing("SCHEDULE_NOT_FOUND",
                    id -> multipart(HttpMethod.PUT, "/medication-schedule/{id}/image", id)
                            .file(new MockMultipartFile("image", "new.png", "image/png", PNG)),
                    scheduleA);

            assertThat(schedule(scheduleA).get("imageVersion").asString()).isEqualTo(version);
            as(tokenA, get("/medication-schedule/{id}/image", scheduleA)).andExpect(status().isOk());
        }

        @Test
        @DisplayName("DELETE 사진 → SCHEDULE_NOT_FOUND, A 의 사진은 그대로")
        void deleteImage() throws Exception {
            assertNotFoundLikeMissing("SCHEDULE_NOT_FOUND", id -> delete("/medication-schedule/{id}/image", id), scheduleA);

            assertThat(schedule(scheduleA).get("hasImage").asBoolean()).isTrue();
            as(tokenA, get("/medication-schedule/{id}/image", scheduleA)).andExpect(status().isOk());
        }

        @Test
        @DisplayName("POST 등록의 copyImageFromScheduleId (A 의 약 사진 가져오기) → SCHEDULE_NOT_FOUND, B 의 약은 생기지 않는다")
        void copyImage() throws Exception {
            assertNotFoundLikeMissing("SCHEDULE_NOT_FOUND", id -> {
                String data = String.format("""
                        {"name": "가져온약", "startOfAd": "%s", "prescriptionDays": 7, "perDay": 1,
                         "alarmType": "SOUND", "copyImageFromScheduleId": %d}
                        """, TODAY, id);
                return multipart("/medication-schedule")
                        .file(new MockMultipartFile("data", "", MediaType.APPLICATION_JSON_VALUE, data.getBytes()));
            }, scheduleA);

            as(tokenB, get("/medication-schedule"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalCount").value(0));
        }
    }

    // ========== 복용 시각 ==========

    @Nested
    @DisplayName("복용 시각 /medication-schedule/{id}/times · /medication-time/{id}")
    class Time {

        private long scheduleA;
        private long timeA;

        @BeforeEach
        void setUp() throws Exception {
            scheduleA = createSchedule(tokenA, "A의약", false);
            timeA = addTime(tokenA, scheduleA, "08:00");
        }

        private void assertTimesUnchanged() throws Exception {
            JsonNode times = times(tokenA, scheduleA);
            assertThat(times).hasSize(1);
            assertThat(times.get(0).get("medicationTimeId").asLong()).isEqualTo(timeA);
            assertThat(times.get(0).get("takeTime").asString()).startsWith("08:00");
        }

        @Test
        @DisplayName("GET 스케줄의 시각 목록 → SCHEDULE_NOT_FOUND")
        void list() throws Exception {
            assertNotFoundLikeMissing("SCHEDULE_NOT_FOUND",
                    id -> get("/medication-schedule/{id}/times", id), scheduleA);
        }

        @Test
        @DisplayName("POST 시각 추가 → SCHEDULE_NOT_FOUND, A 의 시각은 그대로")
        void add() throws Exception {
            assertNotFoundLikeMissing("SCHEDULE_NOT_FOUND",
                    id -> withJson(post("/medication-schedule/{id}/times", id), "{\"takeTime\": \"21:00\"}"), scheduleA);

            assertTimesUnchanged();
        }

        @Test
        @DisplayName("PUT 시각 수정 → TIME_NOT_FOUND, A 의 시각은 그대로 (새 ID 로 바뀌지 않음)")
        void update() throws Exception {
            assertNotFoundLikeMissing("TIME_NOT_FOUND",
                    id -> withJson(put("/medication-time/{id}", id), "{\"takeTime\": \"09:00\"}"), timeA);

            assertTimesUnchanged();
        }

        @Test
        @DisplayName("DELETE 시각 삭제 → TIME_NOT_FOUND, A 의 시각은 남아 있다")
        void deleteTime() throws Exception {
            assertNotFoundLikeMissing("TIME_NOT_FOUND", id -> delete("/medication-time/{id}", id), timeA);

            assertTimesUnchanged();
        }
    }

    // ========== 복약 기록 (예전 API) ==========

    @Nested
    @DisplayName("복약 기록 /medication-record")
    class Record {

        private long scheduleA;
        private long timeA;
        private long recordA;

        @BeforeEach
        void setUp() throws Exception {
            scheduleA = createSchedule(tokenA, "A의약", false);
            timeA = addTime(tokenA, scheduleA, "08:00");
            recordA = createRecord(tokenA, scheduleA, timeA, TODAY.minusDays(1));
        }

        private void assertRecordUnchanged() throws Exception {
            JsonNode records = records(tokenA, scheduleA);
            assertThat(records).hasSize(1);
            assertThat(records.get(0).get("medicationRecordId").asLong()).isEqualTo(recordA);
            assertThat(records.get(0).get("isTakeMedication").asBoolean()).isTrue();
        }

        @Test
        @DisplayName("GET 스케줄의 기록 목록 → SCHEDULE_NOT_FOUND")
        void list() throws Exception {
            assertNotFoundLikeMissing("SCHEDULE_NOT_FOUND", id -> get("/medication-record/list/{id}", id), scheduleA);
        }

        @Test
        @DisplayName("GET 기록 상세 → RECORD_NOT_FOUND")
        void read() throws Exception {
            assertNotFoundLikeMissing("RECORD_NOT_FOUND", id -> get("/medication-record/{id}", id), recordA);
        }

        @Test
        @DisplayName("POST 기록 생성 (A 의 스케줄) → SCHEDULE_NOT_FOUND (시각 ID 가 없어도 400 이 아니라 404), 기록은 생기지 않는다")
        void create() throws Exception {
            assertNotFoundLikeMissing("SCHEDULE_NOT_FOUND",
                    id -> withJson(post("/medication-record"), recordBody(id, timeA, TODAY)), scheduleA);
            assertNotFoundLikeMissing("SCHEDULE_NOT_FOUND",
                    id -> withJson(post("/medication-record"), recordBody(id, null, TODAY)), scheduleA);

            assertRecordUnchanged();
        }

        @Test
        @DisplayName("POST 기록 생성의 스케줄 ID 가 비면 400 BAD_REQUEST")
        void createWithoutScheduleId() throws Exception {
            as(tokenA, withJson(post("/medication-record"),
                    "{\"medicationTimeId\": " + timeA + ", \"isTakeMedication\": true}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("BAD_REQUEST"));
        }

        @Test
        @DisplayName("PUT 기록 수정 → RECORD_NOT_FOUND (isTakeMedication 이 없어도 400 이 아니라 404), A 의 기록은 그대로")
        void update() throws Exception {
            assertNotFoundLikeMissing("RECORD_NOT_FOUND",
                    id -> withJson(put("/medication-record/{id}", id), "{\"isTakeMedication\": false}"), recordA);
            assertNotFoundLikeMissing("RECORD_NOT_FOUND",
                    id -> withJson(put("/medication-record/{id}", id), "{}"), recordA);

            assertRecordUnchanged();
            as(tokenA, withJson(put("/medication-record/{id}", recordA), "{}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("MISSING_REQUIRED_FIELD"));
        }

        @Test
        @DisplayName("DELETE 기록 삭제 → RECORD_NOT_FOUND, A 의 기록은 남아 있다")
        void deleteRecord() throws Exception {
            assertNotFoundLikeMissing("RECORD_NOT_FOUND", id -> delete("/medication-record/{id}", id), recordA);

            assertRecordUnchanged();
        }

        @Test
        @DisplayName("POST 일괄 생성에 A 의 스케줄이 하나라도 있으면 SCHEDULE_NOT_FOUND, B 의 것도 만들어지지 않는다")
        void batchCreate() throws Exception {
            long scheduleB = createSchedule(tokenB, "B의약", false);
            long timeB = addTime(tokenB, scheduleB, "08:00");

            assertNotFoundLikeMissing("SCHEDULE_NOT_FOUND", id -> withJson(post("/medication-record/batch"),
                    "{\"records\": [" + recordBody(scheduleB, timeB, TODAY) + ", " + recordBody(id, timeA, TODAY) + "]}"),
                    scheduleA);

            assertThat(records(tokenB, scheduleB)).isEmpty();
            assertRecordUnchanged();
        }

        @Test
        @DisplayName("PUT 일괄 수정에 A 의 기록이 하나라도 있으면 RECORD_NOT_FOUND, B 의 것도 바뀌지 않는다")
        void batchUpdate() throws Exception {
            long scheduleB = createSchedule(tokenB, "B의약", false);
            long timeB = addTime(tokenB, scheduleB, "08:00");
            long recordB = createRecord(tokenB, scheduleB, timeB, TODAY.minusDays(1));

            assertNotFoundLikeMissing("RECORD_NOT_FOUND", id -> withJson(put("/medication-record/batch"),
                    "{\"records\": [{\"medicationRecordId\": " + recordB + ", \"isTakeMedication\": false}, "
                            + "{\"medicationRecordId\": " + id + ", \"isTakeMedication\": false}]}"),
                    recordA);

            assertThat(records(tokenB, scheduleB).get(0).get("isTakeMedication").asBoolean()).isTrue();
            assertRecordUnchanged();
        }
    }

    // ========== 복용 회차 ==========

    @Nested
    @DisplayName("복용 회차 /medication-doses")
    class Dose {

        private long scheduleA;
        private long timeA;

        @BeforeEach
        void setUp() throws Exception {
            scheduleA = createSchedule(tokenA, "A의약", false);
            timeA = addTime(tokenA, scheduleA, "08:00");
            as(tokenA, withJson(put("/medication-doses/{s}/{t}/{d}", scheduleA, timeA, TODAY), "{\"status\": \"SKIPPED\"}"))
                    .andExpect(status().isOk());
        }

        private void assertDoseUnchanged() throws Exception {
            assertThat(todayDoseOf(timeA).get("status").asString()).isEqualTo("SKIPPED");
        }

        @Test
        @DisplayName("PUT 회차 기록 → SCHEDULE_NOT_FOUND, A 의 회차는 그대로")
        void record() throws Exception {
            assertNotFoundLikeMissing("SCHEDULE_NOT_FOUND",
                    id -> withJson(put("/medication-doses/{s}/{t}/{d}", id, timeA, TODAY), "{\"status\": \"TAKEN\"}"),
                    scheduleA);

            assertDoseUnchanged();
        }

        @Test
        @DisplayName("DELETE 회차 기록 취소 → SCHEDULE_NOT_FOUND, A 의 기록은 남아 있다")
        void cancel() throws Exception {
            assertNotFoundLikeMissing("SCHEDULE_NOT_FOUND",
                    id -> delete("/medication-doses/{s}/{t}/{d}", id, timeA, TODAY), scheduleA);

            assertDoseUnchanged();
        }

        @Test
        @DisplayName("POST 일괄 기록 → SCHEDULE_NOT_FOUND, A 의 회차는 그대로")
        void batch() throws Exception {
            assertNotFoundLikeMissing("SCHEDULE_NOT_FOUND", id -> withJson(post("/medication-doses/batch"),
                    "{\"date\": \"" + TODAY + "\", \"doses\": [{\"scheduleId\": " + id + ", \"timeId\": " + timeA + "}]}"),
                    scheduleA);

            assertDoseUnchanged();
        }

        @Test
        @DisplayName("B 의 스케줄 + A 의 시각 ID → 없는 시각과 같은 TIME_NOT_FOUND")
        void othersTimeOnOwnSchedule() throws Exception {
            long scheduleB = createSchedule(tokenB, "B의약", false);
            addTime(tokenB, scheduleB, "08:00");

            assertNotFoundLikeMissing("TIME_NOT_FOUND",
                    id -> withJson(put("/medication-doses/{s}/{t}/{d}", scheduleB, id, TODAY), "{\"status\": \"TAKEN\"}"),
                    timeA);
            assertDoseUnchanged();
        }
    }

    // ========== 마음 일기 ==========

    @Nested
    @DisplayName("마음 일기 /mood-diary/{id}")
    class Diary {

        private long diaryA;

        @BeforeEach
        void setUp() throws Exception {
            String body = objectMapper.writeValueAsString(Map.of(
                    "diaryDate", TODAY.toString(), "moodType", "PEACEFUL", "diaryType", "FREE_FORM",
                    "freeContent", "A의 일기"));
            diaryA = json(as(tokenA, withJson(post("/mood-diary"), body)).andExpect(status().isCreated()))
                    .get("moodDiaryId").asLong();
        }

        private void assertDiaryUnchanged() throws Exception {
            JsonNode diary = okJson(tokenA, get("/mood-diary/{id}", diaryA));
            assertThat(diary.get("moodType").asString()).isEqualTo("PEACEFUL");
            assertThat(diary.get("freeContent").asString()).isEqualTo("A의 일기");
        }

        @Test
        @DisplayName("GET 상세 → MOOD_DIARY_NOT_FOUND")
        void read() throws Exception {
            assertNotFoundLikeMissing("MOOD_DIARY_NOT_FOUND", id -> get("/mood-diary/{id}", id), diaryA);
        }

        @Test
        @DisplayName("PUT 수정 → MOOD_DIARY_NOT_FOUND (형식이 안 맞아도 400 이 아니라 404), A 의 일기는 그대로")
        void update() throws Exception {
            assertNotFoundLikeMissing("MOOD_DIARY_NOT_FOUND", id -> withJson(put("/mood-diary/{id}", id),
                    "{\"moodType\": \"SAD\", \"diaryType\": \"FREE_FORM\", \"freeContent\": \"B가 씀\"}"), diaryA);
            assertNotFoundLikeMissing("MOOD_DIARY_NOT_FOUND", id -> withJson(put("/mood-diary/{id}", id),
                    "{\"moodType\": \"SAD\", \"diaryType\": \"TEMPLATE\"}"), diaryA);

            assertDiaryUnchanged();
        }

        @Test
        @DisplayName("DELETE 삭제 → MOOD_DIARY_NOT_FOUND, A 의 일기는 남아 있다")
        void deleteDiary() throws Exception {
            assertNotFoundLikeMissing("MOOD_DIARY_NOT_FOUND", id -> delete("/mood-diary/{id}", id), diaryA);

            assertDiaryUnchanged();
        }
    }

    // ========== 증상 ==========

    @Nested
    @DisplayName("증상 /side-effect")
    class Symptom {

        private long headacheId;
        private long customA;
        private long recordA;

        @BeforeEach
        void setUp() throws Exception {
            headacheId = sideEffectRepository.findByCodeIn(List.of("HEADACHE")).get(0).getSideEffectId();
            customA = json(as(tokenA, withJson(post("/side-effect/custom"),
                    objectMapper.writeValueAsString(Map.of("name", "A증상" + UUID.randomUUID().toString().substring(0, 4))))))
                    .get("sideEffectId").asLong();
            recordA = json(as(tokenA, withJson(post("/side-effect/record"),
                    "{\"sideEffects\": [{\"sideEffectId\": " + customA + ", \"degree\": 2}]}"))
                    .andExpect(status().isCreated())).get("sideEffectRecordId").asLong();
        }

        @Test
        @DisplayName("GET 기록 상세 → SIDE_EFFECT_NOT_FOUND")
        void read() throws Exception {
            assertNotFoundLikeMissing("SIDE_EFFECT_NOT_FOUND", id -> get("/side-effect/{id}", id), recordA);
        }

        @Test
        @DisplayName("DELETE 기록 삭제 → SIDE_EFFECT_NOT_FOUND, A 의 기록은 남아 있다")
        void deleteRecord() throws Exception {
            assertNotFoundLikeMissing("SIDE_EFFECT_NOT_FOUND", id -> delete("/side-effect/{id}", id), recordA);

            okJson(tokenA, get("/side-effect/{id}", recordA));
        }

        @Test
        @DisplayName("DELETE 최근 목록에서 A 의 my 증상 숨기기 → SIDE_EFFECT_NOT_FOUND")
        void hideRecent() throws Exception {
            assertNotFoundLikeMissing("SIDE_EFFECT_NOT_FOUND", id -> delete("/side-effect/recent/{id}", id), customA);
        }

        @Test
        @DisplayName("POST 기록에 A 의 my 증상 → SIDE_EFFECT_NOT_FOUND, B 의 기록은 생기지 않는다")
        void recordOthersCustom() throws Exception {
            assertNotFoundLikeMissing("SIDE_EFFECT_NOT_FOUND", id -> withJson(post("/side-effect/record"),
                    "{\"sideEffects\": [{\"sideEffectId\": " + id + ", \"degree\": 1}]}"), customA);

            as(tokenB, get("/side-effect/record"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.records", hasSize(0)));
        }

        @Test
        @DisplayName("POST 기록의 linkedMedicationScheduleId 가 A 의 약이면 없는 약과 같게 연결 없이 저장 (201)")
        void linkOthersSchedule() throws Exception {
            long scheduleA = createSchedule(tokenA, "A의약", false);

            for (long linked : new long[]{scheduleA, MISSING_ID}) {
                long recordB = json(as(tokenB, withJson(post("/side-effect/record"),
                        "{\"linkedMedicationScheduleId\": " + linked + ", "
                                + "\"sideEffects\": [{\"sideEffectId\": " + headacheId + ", \"degree\": 1}]}"))
                        .andExpect(status().isCreated())).get("sideEffectRecordId").asLong();
                assertThat(jdbcTemplate.queryForObject(
                        "SELECT linked_medication_schedule_id FROM side_effect_record WHERE side_effect_record_id = ?",
                        Long.class, recordB)).isNull();
            }
        }
    }

    // ========== 수면 ==========

    @Nested
    @DisplayName("수면 기록 /sleep-record/{id}")
    class Sleep {

        private static final String SLEEP_BODY =
                "{\"sleepAt\": \"2026-10-01T23:00\", \"wakeAt\": \"2026-10-02T07:00\", \"refreshed\": true}";

        private long sleepA;

        @BeforeEach
        void setUp() throws Exception {
            sleepA = json(as(tokenA, withJson(post("/sleep-record"), SLEEP_BODY)).andExpect(status().isCreated()))
                    .get("sleepRecordId").asLong();
        }

        private void assertSleepUnchanged() throws Exception {
            JsonNode sleep = okJson(tokenA, get("/sleep-record/date/{date}", "2026-10-02"));
            assertThat(sleep.get("sleepRecordId").asLong()).isEqualTo(sleepA);
            assertThat(sleep.get("durationMinutes").asInt()).isEqualTo(480);
        }

        @Test
        @DisplayName("PUT 수정 → SLEEP_RECORD_NOT_FOUND (기간이 잘못돼도 400 이 아니라 404), A 의 기록은 그대로")
        void update() throws Exception {
            assertNotFoundLikeMissing("SLEEP_RECORD_NOT_FOUND", id -> withJson(put("/sleep-record/{id}", id),
                    "{\"sleepAt\": \"2026-10-01T22:00\", \"wakeAt\": \"2026-10-02T07:00\", \"refreshed\": false}"), sleepA);
            assertNotFoundLikeMissing("SLEEP_RECORD_NOT_FOUND", id -> withJson(put("/sleep-record/{id}", id),
                    "{\"sleepAt\": \"2026-10-02T07:00\", \"wakeAt\": \"2026-10-01T22:00\", \"refreshed\": false}"), sleepA);

            assertSleepUnchanged();
        }

        @Test
        @DisplayName("DELETE 삭제 → SLEEP_RECORD_NOT_FOUND, A 의 기록은 남아 있다")
        void deleteSleep() throws Exception {
            assertNotFoundLikeMissing("SLEEP_RECORD_NOT_FOUND", id -> delete("/sleep-record/{id}", id), sleepA);

            assertSleepUnchanged();
        }
    }

    // ========== 복약 그룹 ==========

    @Nested
    @DisplayName("복약 그룹 /medication-group")
    class Group {

        private long scheduleA;
        private long groupA;

        @BeforeEach
        void setUp() throws Exception {
            scheduleA = createSchedule(tokenA, "A의약", false);
            groupA = json(as(tokenA, withJson(post("/medication-group"),
                    "{\"name\": \"A그룹\", \"scheduleIds\": [" + scheduleA + "]}"))
                    .andExpect(status().isCreated())).get("groupId").asLong();
        }

        private void assertGroupUnchanged() throws Exception {
            JsonNode group = okJson(tokenA, get("/medication-group/{id}", groupA));
            assertThat(group.get("name").asString()).isEqualTo("A그룹");
            assertThat(group.get("scheduleCount").asLong()).isEqualTo(1);
            assertThat(schedule(scheduleA).get("groupId").asLong()).isEqualTo(groupA);
        }

        @Test
        @DisplayName("GET 상세 → MEDICATION_GROUP_NOT_FOUND")
        void read() throws Exception {
            assertNotFoundLikeMissing("MEDICATION_GROUP_NOT_FOUND", id -> get("/medication-group/{id}", id), groupA);
        }

        @Test
        @DisplayName("PUT 수정 → MEDICATION_GROUP_NOT_FOUND, A 의 그룹은 그대로")
        void update() throws Exception {
            assertNotFoundLikeMissing("MEDICATION_GROUP_NOT_FOUND", id -> withJson(put("/medication-group/{id}", id),
                    "{\"name\": \"B가바꿈\", \"scheduleIds\": []}"), groupA);

            assertGroupUnchanged();
        }

        @Test
        @DisplayName("DELETE 삭제 → MEDICATION_GROUP_NOT_FOUND, A 의 그룹은 남아 있다")
        void deleteGroup() throws Exception {
            assertNotFoundLikeMissing("MEDICATION_GROUP_NOT_FOUND", id -> delete("/medication-group/{id}", id), groupA);

            assertGroupUnchanged();
        }

        @Test
        @DisplayName("POST 그룹 만들기의 scheduleIds 에 A 의 약 → SCHEDULE_NOT_FOUND, B 의 그룹은 생기지 않는다")
        void createWithOthersSchedule() throws Exception {
            assertNotFoundLikeMissing("SCHEDULE_NOT_FOUND", id -> withJson(post("/medication-group"),
                    "{\"name\": \"B그룹" + id + "\", \"scheduleIds\": [" + id + "]}"), scheduleA);

            as(tokenB, get("/medication-group")).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(0)));
            assertGroupUnchanged();
        }

        @Test
        @DisplayName("PUT B 의 그룹 scheduleIds 에 A 의 약 → SCHEDULE_NOT_FOUND, 두 그룹 모두 그대로")
        void updateWithOthersSchedule() throws Exception {
            long groupB = json(as(tokenB, withJson(post("/medication-group"), "{\"name\": \"B그룹\"}"))
                    .andExpect(status().isCreated())).get("groupId").asLong();

            assertNotFoundLikeMissing("SCHEDULE_NOT_FOUND", id -> withJson(put("/medication-group/{id}", groupB),
                    "{\"scheduleIds\": [" + id + "]}"), scheduleA);

            assertThat(okJson(tokenB, get("/medication-group/{id}", groupB)).get("scheduleCount").asLong()).isZero();
            assertGroupUnchanged();
        }

        @Test
        @DisplayName("PUT A 의 약을 B 의 그룹에 지정 (A 가 요청) → MEDICATION_GROUP_NOT_FOUND, A 의 약은 원래 그룹 그대로")
        void assignToOthersGroup() throws Exception {
            long groupB = json(as(tokenB, withJson(post("/medication-group"), "{\"name\": \"B그룹\"}"))
                    .andExpect(status().isCreated())).get("groupId").asLong();

            // 이 경우만 A 가 B 의 그룹 ID 를 부른다 (assertNotFoundLikeMissing 은 B 가 부름)
            for (long id : new long[]{groupB, MISSING_ID}) {
                as(tokenA, withJson(put("/medication-schedule/{id}/group", scheduleA), "{\"groupId\": " + id + "}"))
                        .andExpect(status().isNotFound())
                        .andExpect(jsonPath("$.code").value("MEDICATION_GROUP_NOT_FOUND"));
            }

            assertGroupUnchanged();
        }
    }

    // ========== 로그인 세션 ==========

    @Test
    @DisplayName("DELETE /auth/sessions/{id} A 의 세션 → SESSION_NOT_FOUND, A 는 그대로 로그인돼 있다")
    void endOthersSession() throws Exception {
        String sessionA = okJson(tokenA, get("/auth/sessions")).get("sessions").get(0).get("sessionId").asString();

        for (String id : new String[]{sessionA, "missing-" + UUID.randomUUID()}) {
            as(tokenB, delete("/auth/sessions/{id}", id))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("SESSION_NOT_FOUND"));
        }

        as(tokenA, get("/member/profile")).andExpect(status().isOk());
    }
}

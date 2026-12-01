package com.Hamalog.e2e;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.Hamalog.config.TestClockConfig;
import com.Hamalog.repository.hama.MissionDefinitionRepository;
import jakarta.persistence.EntityManager;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

/**
 * 하마씨 꾸미기 · 코인 · 미션 E2E (고정 시각 2026-11-29 12:00)
 *
 * 미션: 출석 5 · 오늘 약 기록 10 · 기분 기록 5, 하루 상한 20, 오늘 기간만 지급, 회수·재지급 없음.
 * 상점: 기본 아이템은 모두 보유, 보유 아이템만 착용, 구매는 Idempotency-Key 로 1번만 차감.
 */
@DisplayName("E2E: 하마씨 꾸미기 · 코인 · 미션")
class HamaE2ETest extends BaseE2ETest {

    private static final LocalDate TODAY = TestClockConfig.NOW.toLocalDate();
    private static final LocalDate YESTERDAY = TODAY.minusDays(1);

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private MissionDefinitionRepository missionDefinitionRepository;

    // ========== 요청 헬퍼 ==========

    private ResultActions getHama() throws Exception {
        return mockMvc.perform(get("/hama").header("Authorization", bearerToken()));
    }

    private ResultActions attend() throws Exception {
        return mockMvc.perform(post("/hama/attendance").header("Authorization", bearerToken()));
    }

    private ResultActions createDiary(LocalDate date) throws Exception {
        return mockMvc.perform(post("/mood-diary")
                .header("Authorization", bearerToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(String.format("""
                    {"diaryDate": "%s", "moodType": "PEACEFUL", "diaryType": "MOOD_ONLY"}
                    """, date)));
    }

    private ResultActions purchase(String idempotencyKey, String body) throws Exception {
        var request = post("/hama/purchase")
                .header("Authorization", bearerToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);
        if (idempotencyKey != null) {
            request.header("Idempotency-Key", idempotencyKey);
        }
        return mockMvc.perform(request);
    }

    private ResultActions updateAvatar(String body) throws Exception {
        return mockMvc.perform(put("/hama/avatar")
                .header("Authorization", bearerToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    /** 아이템 code → ID */
    private Map<String, Long> itemIds() throws Exception {
        String body = mockMvc.perform(get("/hama/items").header("Authorization", bearerToken()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        Map<String, Long> ids = new HashMap<>();
        for (JsonNode item : objectMapper.readTree(body)) {
            ids.put(item.get("code").asString(), item.get("itemId").asLong());
        }
        return ids;
    }

    /**
     * 3일 전 시작 7일 처방, 08:00 / 13:00 / 20:00 복용 스케줄
     */
    private DoseSchedule createSchedule(boolean clearContext) throws Exception {
        LocalDate start = TODAY.minusDays(3);
        String data = String.format("""
            {"name": "혈압약", "startOfAd": "%s", "prescriptionDays": 7, "perDay": 3,
             "alarmType": "SOUND"}
            """, start);
        MockMultipartFile part = new MockMultipartFile("data", "", MediaType.APPLICATION_JSON_VALUE, data.getBytes());
        String body = mockMvc.perform(multipart("/medication-schedule").file(part)
                        .header("Authorization", bearerToken()))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long scheduleId = objectMapper.readTree(body).get("medicationScheduleId").asLong();
        DoseSchedule schedule = new DoseSchedule(scheduleId,
                addTime(scheduleId, "08:00"), addTime(scheduleId, "13:00"), addTime(scheduleId, "20:00"));
        if (clearContext) {
            // 테스트 트랜잭션 안에서는 스케줄의 복용 시각 컬렉션이 다시 로드되도록 비운다 (운영은 요청마다 새로 읽음)
            flushAndClearIfInTransaction();
        }
        return schedule;
    }

    private long addTime(long scheduleId, String takeTime) throws Exception {
        String body = mockMvc.perform(post("/medication-schedule/{id}/times", scheduleId)
                        .header("Authorization", bearerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"takeTime\": \"" + takeTime + "\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).get("medicationTimeId").asLong();
    }

    private ResultActions putDose(DoseSchedule schedule, long timeId, LocalDate date, String status) throws Exception {
        return mockMvc.perform(put("/medication-doses/{s}/{t}/{d}", schedule.id(), timeId, date)
                .header("Authorization", bearerToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"" + status + "\"}"));
    }

    private ResultActions batch(DoseSchedule schedule, LocalDate date) throws Exception {
        return mockMvc.perform(post("/medication-doses/batch")
                .header("Authorization", bearerToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(String.format("""
                    {"date":"%s","doses":[{"scheduleId":%d,"timeId":%d},{"scheduleId":%d,"timeId":%d},
                     {"scheduleId":%d,"timeId":%d}]}
                    """, date, schedule.id(), schedule.morning(), schedule.id(), schedule.lunch(),
                        schedule.id(), schedule.evening())));
    }

    private record DoseSchedule(long id, long morning, long lunch, long evening) {
    }

    // ========== 시나리오 ==========

    @Nested
    @DisplayName("시나리오 1: 오늘의 미션")
    class Missions {

        @Test
        @DisplayName("처음엔 잔액 0·기본 착용, 출석은 하루 1번(멱등), 보상 후 점 배지 → seen 으로 끔")
        void attendanceIsIdempotent() throws Exception {
            loginAsTestMember();

            getHama()
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.today").value(TODAY.toString()))
                    .andExpect(jsonPath("$.balance").value(0))
                    .andExpect(jsonPath("$.dailyCap").value(20))
                    .andExpect(jsonPath("$.hasUnseenReward").value(false))
                    .andExpect(jsonPath("$.avatar.CLOTHES.code").value("clothes_tshirt"))
                    .andExpect(jsonPath("$.avatar.ACCESSORY.code").value("acc_sprout"))
                    .andExpect(jsonPath("$.avatar.FACE.code").value("face_basic"))
                    .andExpect(jsonPath("$.avatar.BACKGROUND.assetKey").value("background/bg-sky.svg"))
                    // 오늘 예정 복약이 없으면 약 미션은 숨김
                    .andExpect(jsonPath("$.missions[*].code", contains("ATTENDANCE", "MOOD_RECORDED")))
                    .andExpect(jsonPath("$.missions[*].status", contains("TODO", "TODO")))
                    .andExpect(jsonPath("$.missions[1].target").value("MOOD_DIARY"));

            attend()
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.awarded").value(true))
                    .andExpect(jsonPath("$.reward").value(5))
                    .andExpect(jsonPath("$.balance").value(5))
                    .andExpect(jsonPath("$.rewards", hasSize(1)))
                    .andExpect(jsonPath("$.rewards[0].missionCode").value("ATTENDANCE"))
                    .andExpect(jsonPath("$.rewards[0].title").value("출석"))
                    .andExpect(jsonPath("$.rewards[0].amount").value(5))
                    .andExpect(jsonPath("$.rewards[0].balanceAfter").value(5));
            attend()
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.awarded").value(false))
                    .andExpect(jsonPath("$.reward").value(0))
                    .andExpect(jsonPath("$.balance").value(5))
                    .andExpect(jsonPath("$.rewards", hasSize(0)));

            getHama()
                    .andExpect(jsonPath("$.balance").value(5))
                    .andExpect(jsonPath("$.earnedToday").value(5))
                    .andExpect(jsonPath("$.missions[0].status").value("DONE"))
                    .andExpect(jsonPath("$.hasUnseenReward").value(true))
                    .andExpect(jsonPath("$.unseenRewards", hasSize(1)))
                    .andExpect(jsonPath("$.unseenRewards[0].title").value("출석"))
                    .andExpect(jsonPath("$.unseenRewards[0].amount").value(5))
                    .andExpect(jsonPath("$.unseenRewards[0].date").value(TODAY.toString()));
            mockMvc.perform(post("/hama/seen").header("Authorization", bearerToken()))
                    .andExpect(status().isNoContent());
            getHama()
                    .andExpect(jsonPath("$.hasUnseenReward").value(false))
                    .andExpect(jsonPath("$.unseenRewards", hasSize(0)));
        }

        @Test
        @DisplayName("보상 연출: 하마씨 화면을 본 적 없으면 오늘 지급된 보상만 (예전엔 가장 오래된 보상 20개가 '+n' 으로 한꺼번에)")
        void neverSeenShowsOnlyTodaysRewards() throws Exception {
            loginAsTestMember();
            inTransaction(() -> {
                entityManager.persist(com.Hamalog.domain.hama.CoinLedger.mission(testMember.getMemberId(), 5, "출석", 99L,
                        "MISSION:ATTENDANCE:2026-08-01", 5, LocalDate.of(2026, 8, 1).atTime(9, 0)));
                entityManager.persist(com.Hamalog.domain.hama.CoinLedger.mission(testMember.getMemberId(), 5, "출석", 98L,
                        "MISSION:ATTENDANCE:" + YESTERDAY, 10, YESTERDAY.atTime(23, 0)));
            });
            attend().andExpect(status().isOk());

            getHama()
                    .andExpect(jsonPath("$.hasUnseenReward").value(true))
                    .andExpect(jsonPath("$.unseenRewards", hasSize(1)))
                    .andExpect(jsonPath("$.unseenRewards[0].date").value(TODAY.toString()));
        }

        @Test
        @DisplayName("보상 연출: seen 에 upToLedgerId 를 보내면 그 뒤에 지급된 보상은 다음 GET 에 남는다 (연출 사이 경합)")
        void seenUpToLedgerId() throws Exception {
            loginAsTestMember();
            attend().andExpect(status().isOk());
            long attendanceLedgerId = objectMapper.readTree(getHama().andReturn().getResponse().getContentAsString())
                    .at("/unseenRewards/0/id").asLong();

            // 앱이 출석 보상을 연출하는 사이에 일기 보상이 들어옴
            createDiary(TODAY).andExpect(status().isCreated());
            mockMvc.perform(post("/hama/seen").header("Authorization", bearerToken())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"upToLedgerId\":" + attendanceLedgerId + "}"))
                    .andExpect(status().isNoContent());

            getHama()
                    .andExpect(jsonPath("$.hasUnseenReward").value(true))
                    .andExpect(jsonPath("$.unseenRewards", hasSize(1)))
                    .andExpect(jsonPath("$.unseenRewards[0].amount").value(5))
                    .andExpect(jsonPath("$.unseenRewards[0].id").value(org.hamcrest.Matchers.greaterThan((int) attendanceLedgerId)));

            // 늦게 도착한 옛 seen 요청은 봤음 표시를 되돌리지 않는다
            mockMvc.perform(post("/hama/seen").header("Authorization", bearerToken()))
                    .andExpect(status().isNoContent());
            mockMvc.perform(post("/hama/seen").header("Authorization", bearerToken())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"upToLedgerId\":" + attendanceLedgerId + "}"))
                    .andExpect(status().isNoContent());
            getHama().andExpect(jsonPath("$.unseenRewards", hasSize(0)));
        }

        @Test
        @DisplayName("기분 기록: 오늘 일기만 5코인, 지난 날짜 일기는 rewards 빈 배열")
        void moodTodayOnly() throws Exception {
            loginAsTestMember();

            createDiary(YESTERDAY)
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.rewards", hasSize(0)));
            createDiary(TODAY)
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.moodDiaryId").exists())
                    .andExpect(jsonPath("$.rewards[0].missionCode").value("MOOD_RECORDED"))
                    .andExpect(jsonPath("$.rewards[0].title").value("기분 기록"))
                    .andExpect(jsonPath("$.rewards[0].amount").value(5))
                    .andExpect(jsonPath("$.rewards[0].balanceAfter").value(5));

            // 조회 응답에는 rewards 가 없다
            mockMvc.perform(get("/mood-diary/date/{diary-date}", TODAY)
                            .header("Authorization", bearerToken()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.rewards").doesNotExist());
        }

        @Test
        @DisplayName("오늘 약 기록: 안 먹었어요(SKIPPED)도 기록으로 쳐서 마지막 회차에 10코인, 취소 후 다시 기록해도 재지급·회수 없음")
        void doseAllRecordedIncludingSkipped() throws Exception {
            loginAsTestMember();
            DoseSchedule schedule = createSchedule(true);

            getHama().andExpect(jsonPath("$.missions[*].code",
                    contains("ATTENDANCE", "DOSE_ALL_RECORDED", "MOOD_RECORDED")));

            putDose(schedule, schedule.morning(), TODAY, "TAKEN")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("TAKEN_LATE")) // 08:00 회차를 12:00 에 기록
                    .andExpect(jsonPath("$.rewards", hasSize(0)));
            putDose(schedule, schedule.lunch(), TODAY, "SKIPPED")
                    .andExpect(jsonPath("$.rewards", hasSize(0)));
            putDose(schedule, schedule.evening(), TODAY, "SKIPPED")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("SKIPPED"))
                    .andExpect(jsonPath("$.rewards", hasSize(1)))
                    .andExpect(jsonPath("$.rewards[0].missionCode").value("DOSE_ALL_RECORDED"))
                    .andExpect(jsonPath("$.rewards[0].title").value("오늘 약 기록"))
                    .andExpect(jsonPath("$.rewards[0].amount").value(10))
                    .andExpect(jsonPath("$.rewards[0].balanceAfter").value(10));

            // 되돌리기 → 다시 기록: 회수도 재지급도 없다
            mockMvc.perform(delete("/medication-doses/{s}/{t}/{d}", schedule.id(), schedule.evening(), TODAY)
                            .header("Authorization", bearerToken()))
                    .andExpect(status().isNoContent());
            getHama().andExpect(jsonPath("$.balance").value(10))
                    .andExpect(jsonPath("$.missions[1].status").value("DONE"));
            putDose(schedule, schedule.evening(), TODAY, "TAKEN")
                    .andExpect(jsonPath("$.rewards", hasSize(0)));

            // 하루 목록 조회에는 rewards 가 없다
            mockMvc.perform(get("/medication-doses").param("date", TODAY.toString())
                            .header("Authorization", bearerToken()))
                    .andExpect(jsonPath("$.rewards").doesNotExist())
                    .andExpect(jsonPath("$.slots[0].doses[0].rewards").doesNotExist());

            mockMvc.perform(get("/hama/coins").header("Authorization", bearerToken()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.balance").value(10))
                    .andExpect(jsonPath("$.items", hasSize(1)))
                    .andExpect(jsonPath("$.items[0].type").value("MISSION"))
                    .andExpect(jsonPath("$.items[0].title").value("오늘 약 기록"))
                    .andExpect(jsonPath("$.items[0].amount").value(10))
                    .andExpect(jsonPath("$.hasNext").value(false));
        }

        @Test
        @DisplayName("지난 날짜를 소급 기록해도 지급 없음, 오늘 일괄 기록은 10코인")
        void pastDayGivesNothing() throws Exception {
            loginAsTestMember();
            DoseSchedule schedule = createSchedule(true);

            batch(schedule, YESTERDAY)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.summary.taken").value(3))
                    .andExpect(jsonPath("$.rewards", hasSize(0)));
            putDose(schedule, schedule.morning(), YESTERDAY, "SKIPPED")
                    .andExpect(jsonPath("$.rewards", hasSize(0)));
            getHama().andExpect(jsonPath("$.balance").value(0));

            batch(schedule, TODAY)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.date").value(TODAY.toString()))
                    .andExpect(jsonPath("$.rewards[0].missionCode").value("DOSE_ALL_RECORDED"))
                    .andExpect(jsonPath("$.rewards[0].amount").value(10));
            batch(schedule, TODAY).andExpect(jsonPath("$.rewards", hasSize(0)));
        }

        @Test
        @DisplayName("하루 상한 20: 정의 보상 합이 20을 넘으면 마지막 미션은 남은 만큼만")
        void dailyCap() throws Exception {
            // given: 기분 기록 보상을 15 로 올림 (5 + 10 + 15 = 30 > 20) - 공용 카탈로그라 끝나면 되돌린다
            int original = missionDefinitionRepository.findById("MOOD_RECORDED").orElseThrow().getReward();
            setMissionReward("MOOD_RECORDED", 15);
            try {
                assertDailyCap();
            } finally {
                setMissionReward("MOOD_RECORDED", original);
            }
        }

        private void setMissionReward(String code, int reward) {
            inTransaction(() -> missionDefinitionRepository.findById(code).orElseThrow().changeReward(reward));
        }

        private void assertDailyCap() throws Exception {
            loginAsTestMember();
            DoseSchedule schedule = createSchedule(true);

            attend().andExpect(jsonPath("$.reward").value(5));
            batch(schedule, TODAY).andExpect(jsonPath("$.rewards[0].amount").value(10));
            createDiary(TODAY)
                    .andExpect(jsonPath("$.rewards[0].missionCode").value("MOOD_RECORDED"))
                    .andExpect(jsonPath("$.rewards[0].amount").value(5))
                    .andExpect(jsonPath("$.rewards[0].balanceAfter").value(20));

            getHama()
                    .andExpect(jsonPath("$.balance").value(20))
                    .andExpect(jsonPath("$.earnedToday").value(20))
                    .andExpect(jsonPath("$.missions[*].status", contains("DONE", "DONE", "DONE")))
                    .andExpect(jsonPath("$.missions[2].reward").value(15));
        }
    }

    @Nested
    @DisplayName("시나리오 2: 상점 · 꾸미기")
    class Shop {

        /** 오늘 미션 3개로 20코인 모으기 */
        private void earnTwenty() throws Exception {
            DoseSchedule schedule = createSchedule(true);
            attend().andExpect(status().isOk());
            createDiary(TODAY).andExpect(status().isCreated());
            batch(schedule, TODAY).andExpect(jsonPath("$.rewards[0].balanceAfter").value(20));
        }

        @Test
        @DisplayName("Idempotency-Key 는 대소문자를 구분한다 (Key-A 와 key-a 는 다른 요청, MySQL 은 V36 utf8mb4_bin - 예전 ai_ci 는 같은 키로 봤다)")
        void idempotencyKeyIsCaseSensitive() throws Exception {
            loginAsTestMember();
            earnTwenty();
            Map<String, Long> ids = itemIds();
            String body = "{\"itemIds\": [" + ids.get("face_smile") + "]}";

            purchase("Key-A", body)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.purchasedItemIds", hasSize(1)))
                    .andExpect(jsonPath("$.balance").value(10));
            // 다른 키라 첫 구매를 되돌려 주지 않고 새로 처리한다 (이미 보유 → 결제 없음)
            purchase("key-a", body)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.purchasedItemIds", hasSize(0)))
                    .andExpect(jsonPath("$.totalPrice").value(0))
                    .andExpect(jsonPath("$.balance").value(10));
            // 같은 키는 그대로 첫 결과
            purchase("Key-A", body)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.purchasedItemIds", hasSize(1)));
        }

        @Test
        @DisplayName("카탈로그 24개 · 기본은 보유·착용, 미보유 착용 409, 코인 부족 409 + shortfall, 구매는 멱등")
        void shopFlow() throws Exception {
            loginAsTestMember();
            earnTwenty();

            mockMvc.perform(get("/hama/items").header("Authorization", bearerToken()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$", hasSize(24)))
                    // 슬롯 탭 순서: 옷 → 액세서리 → 얼굴 → 배경
                    .andExpect(jsonPath("$[0].code").value("clothes_tshirt"))
                    .andExpect(jsonPath("$[0].slotName").value("옷"))
                    .andExpect(jsonPath("$[0].isDefault").value(true))
                    .andExpect(jsonPath("$[0].owned").value(true))
                    .andExpect(jsonPath("$[0].equipped").value(true))
                    .andExpect(jsonPath("$[1].code").value("clothes_pajama"))
                    .andExpect(jsonPath("$[1].price").value(20))
                    .andExpect(jsonPath("$[1].owned").value(false));
            mockMvc.perform(get("/hama/items").param("slot", "FACE").header("Authorization", bearerToken()))
                    .andExpect(jsonPath("$", hasSize(6)))
                    .andExpect(jsonPath("$[1].code").value("face_smile"))
                    .andExpect(jsonPath("$[1].price").value(10));
            Map<String, Long> ids = itemIds();

            // 미보유 착용 → 409
            updateAvatar("{\"equip\": {\"FACE\": " + ids.get("face_smile") + "}}")
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("ITEM_NOT_OWNED"));

            // 코인 부족 (배경 30 > 20) → 409 + shortfall, 잔액 그대로
            purchase("bg-key", "{\"itemIds\": [" + ids.get("bg_room") + "]}")
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("INSUFFICIENT_COINS"))
                    .andExpect(jsonPath("$.details.shortfall").value(10))
                    .andExpect(jsonPath("$.details.balance").value(20))
                    .andExpect(jsonPath("$.details.required").value(30))
                    .andExpect(jsonPath("$.path").value("/hama/purchase"));

            // 멱등 키 없음 → 400
            purchase(null, "{\"itemIds\": [" + ids.get("face_smile") + "]}")
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REQUIRED"));

            // 구매 + 착용
            String purchaseBody = "{\"itemIds\": [" + ids.get("face_smile") + "], \"equip\": {\"FACE\": "
                    + ids.get("face_smile") + "}}";
            String first = purchase("key-1", purchaseBody)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.purchasedItemIds[0]").value(ids.get("face_smile")))
                    .andExpect(jsonPath("$.totalPrice").value(10))
                    .andExpect(jsonPath("$.balance").value(10))
                    .andExpect(jsonPath("$.avatar.FACE.code").value("face_smile"))
                    .andExpect(jsonPath("$.avatar.CLOTHES.code").value("clothes_tshirt"))
                    .andReturn().getResponse().getContentAsString();

            // 같은 키 재요청 → 같은 결과, 한 번만 차감
            String replay = purchase("key-1", purchaseBody)
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();
            org.assertj.core.api.Assertions.assertThat(objectMapper.readTree(replay))
                    .isEqualTo(objectMapper.readTree(first));
            getHama()
                    .andExpect(jsonPath("$.balance").value(10))
                    .andExpect(jsonPath("$.avatar.FACE.code").value("face_smile"));

            // 이미 보유한 아이템을 다른 키로 → 결제 없음
            purchase("key-2", "{\"itemIds\": [" + ids.get("face_smile") + "]}")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.purchasedItemIds", hasSize(0)))
                    .andExpect(jsonPath("$.totalPrice").value(0))
                    .andExpect(jsonPath("$.balance").value(10));

            // 착용: 기본으로 되돌리기 OK, 다른 슬롯 아이템 400, 없는 아이템 404
            updateAvatar("{\"equip\": {\"FACE\": " + ids.get("face_basic") + "}}")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.avatar.FACE.code").value("face_basic"));
            updateAvatar("{\"equip\": {\"FACE\": " + ids.get("clothes_tshirt") + "}}")
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("ITEM_SLOT_MISMATCH"));
            updateAvatar("{\"equip\": {\"FACE\": 999999}}")
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("AVATAR_ITEM_NOT_FOUND"));
            updateAvatar("{\"equip\": {\"OUTFIT\": 1}}").andExpect(status().isBadRequest());

            mockMvc.perform(get("/hama/items").param("slot", "FACE").header("Authorization", bearerToken()))
                    .andExpect(jsonPath("$[1].owned").value(true))
                    .andExpect(jsonPath("$[0].equipped").value(true));

            // 코인 내역: 최신순 (구매 -10 → 미션 3개)
            mockMvc.perform(get("/hama/coins").param("size", "2").header("Authorization", bearerToken()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.balance").value(10))
                    .andExpect(jsonPath("$.items", hasSize(2)))
                    .andExpect(jsonPath("$.items[0].type").value("PURCHASE"))
                    .andExpect(jsonPath("$.items[0].amount").value(-10))
                    .andExpect(jsonPath("$.items[0].title").value("웃는 얼굴 구매"))
                    .andExpect(jsonPath("$.items[0].balanceAfter").value(10))
                    .andExpect(jsonPath("$.hasNext").value(true));
        }

        @Test
        @DisplayName("코인 내역 커서: nextCursor 로 다음 페이지, 마지막 페이지는 nextCursor=null")
        void coinCursor() throws Exception {
            loginAsTestMember();
            earnTwenty();

            String page1 = mockMvc.perform(get("/hama/coins").param("size", "2").header("Authorization", bearerToken()))
                    .andExpect(jsonPath("$.items[*].title", contains("오늘 약 기록", "기분 기록")))
                    .andExpect(jsonPath("$.hasNext").value(true))
                    .andReturn().getResponse().getContentAsString();
            long cursor = objectMapper.readTree(page1).get("nextCursor").asLong();

            mockMvc.perform(get("/hama/coins").param("cursor", String.valueOf(cursor)).param("size", "2")
                            .header("Authorization", bearerToken()))
                    .andExpect(jsonPath("$.items[*].title", contains("출석")))
                    .andExpect(jsonPath("$.hasNext").value(false))
                    .andExpect(jsonPath("$.nextCursor").doesNotExist());
        }

        @Test
        @DisplayName("인증 없으면 401")
        void unauthorized() throws Exception {
            mockMvc.perform(get("/hama")).andExpect(status().isUnauthorized());
            mockMvc.perform(post("/hama/attendance")).andExpect(status().isUnauthorized());
        }
    }

    @Nested
    @DisplayName("시나리오 3: 실제 요청처럼 테스트 트랜잭션 없이 (지연 로딩·커밋 확인)")
    class WithoutTestTransaction {

        // BaseE2ETest 는 테스트 전체를 트랜잭션으로 감싸 지연 로딩이 항상 성공한다.
        // 운영(open-in-view=false)처럼 요청마다 트랜잭션이 끝나는 상태로 미션 지급·상점을 끝까지 확인한다.

        @Test
        @Transactional(propagation = Propagation.NOT_SUPPORTED)
        @DisplayName("미션: 복약 기록 · 일기 · 출석 응답에 보상이 담기고 커밋된다")
        void missionsWithoutTransaction() throws Exception {
            loginAsTestMember();
            DoseSchedule schedule = createSchedule(false);

            putDose(schedule, schedule.morning(), TODAY, "TAKEN").andExpect(jsonPath("$.rewards", hasSize(0)));
            putDose(schedule, schedule.lunch(), TODAY, "SKIPPED").andExpect(jsonPath("$.rewards", hasSize(0)));
            putDose(schedule, schedule.evening(), TODAY, "TAKEN")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.name").value("혈압약"))
                    .andExpect(jsonPath("$.rewards[0].missionCode").value("DOSE_ALL_RECORDED"));
            createDiary(TODAY)
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.rewards[0].balanceAfter").value(15));
            attend().andExpect(jsonPath("$.balance").value(20));

            getHama()
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.balance").value(20))
                    .andExpect(jsonPath("$.earnedToday").value(20))
                    .andExpect(jsonPath("$.missions[*].status", contains("DONE", "DONE", "DONE")));
        }

        @Test
        @Transactional(propagation = Propagation.NOT_SUPPORTED)
        @DisplayName("상점: 목록 · 구매(+착용) · 재요청 · 착용 저장 · 내역이 트랜잭션 밖에서도 동작한다")
        void shopWithoutTransaction() throws Exception {
            loginAsTestMember();
            attend().andExpect(jsonPath("$.balance").value(5));
            createDiary(TODAY).andExpect(jsonPath("$.rewards[0].balanceAfter").value(10));
            Map<String, Long> ids = itemIds();

            String body = "{\"itemIds\": [" + ids.get("face_wink") + "], \"equip\": {\"FACE\": "
                    + ids.get("face_wink") + "}}";
            purchase("tx-free-1", body)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.balance").value(0))
                    .andExpect(jsonPath("$.avatar.FACE.code").value("face_wink"));
            purchase("tx-free-1", body)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.balance").value(0));
            purchase("tx-free-2", "{\"itemIds\": [" + ids.get("acc_crown") + "]}")
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.details.shortfall").value(15));

            updateAvatar("{\"equip\": {\"FACE\": " + ids.get("face_basic") + ", \"BACKGROUND\": "
                    + ids.get("bg_sky") + "}}")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.avatar.FACE.code").value("face_basic"));
            updateAvatar("{\"equip\": {\"ACCESSORY\": " + ids.get("acc_crown") + "}}")
                    .andExpect(status().isConflict());

            getHama().andExpect(jsonPath("$.avatar.FACE.code").value("face_basic"))
                    .andExpect(jsonPath("$.balance").value(0));
            mockMvc.perform(get("/hama/coins").header("Authorization", bearerToken()))
                    .andExpect(jsonPath("$.items[*].amount", contains(-10, 5, 5)));
        }
    }
}

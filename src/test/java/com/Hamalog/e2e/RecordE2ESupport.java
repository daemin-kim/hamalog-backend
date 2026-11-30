package com.Hamalog.e2e;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.Hamalog.config.TestClockConfig;
import com.Hamalog.domain.sideEffect.SideEffect;
import com.Hamalog.domain.sideEffect.SideEffectRecord;
import com.Hamalog.domain.sideEffect.SideEffectSideEffectRecord;
import com.Hamalog.repository.sideEffect.SideEffectRecordRepository;
import com.Hamalog.repository.sideEffect.SideEffectRepository;
import com.Hamalog.repository.sideEffect.SideEffectSideEffectRecordRepository;
import com.fasterxml.jackson.databind.JsonNode;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.ResultHandler;
import org.springframework.test.web.servlet.ResultMatcher;

/**
 * 복약·수면·증상·마음 일기 기록을 만드는 E2E 도우미 (홈·리포트 집계 E2E 공용)
 *
 * 현재 시각은 TestClockConfig.NOW (2026-11-29 12:00) 로 고정.
 */
abstract class RecordE2ESupport extends BaseE2ETest {

    protected static final LocalDate TODAY = TestClockConfig.NOW.toLocalDate();

    @Autowired
    private SideEffectRepository sideEffectRepository;

    @Autowired
    private SideEffectRecordRepository sideEffectRecordRepository;

    @Autowired
    private SideEffectSideEffectRecordRepository sideEffectSideEffectRecordRepository;

    protected JsonNode getJson(String url, Object... params) throws Exception {
        String body = completed(mockMvc.perform(get(url, params).header("Authorization", bearerToken())).andReturn())
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        return objectMapper.readTree(body);
    }

    /** 진료용 복약 CSV 본문 (스트리밍 응답이라 비동기 처리가 끝난 뒤의 본문, BOM 포함) */
    protected String exportCsv(LocalDate startDate, LocalDate endDate) throws Exception {
        return completed(mockMvc.perform(get("/export/medication-records")
                        .param("startDate", startDate.toString())
                        .param("endDate", endDate.toString())
                        .header("Authorization", bearerToken())).andReturn())
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    /** 비동기(스트리밍 - 내보내기) 응답이면 끝까지 기다린 결과, 아니면 그 결과 그대로 */
    protected ResultActions completed(MvcResult result) throws Exception {
        if (result.getRequest().isAsyncStarted()) {
            return mockMvc.perform(asyncDispatch(result));
        }
        return new ResultActions() {
            @Override
            public ResultActions andExpect(ResultMatcher matcher) throws Exception {
                matcher.match(result);
                return this;
            }

            @Override
            public ResultActions andDo(ResultHandler handler) throws Exception {
                handler.handle(result);
                return this;
            }

            @Override
            public MvcResult andReturn() {
                return result;
            }
        };
    }

    /**
     * 스케줄 등록 - 시작 전날 00:00 에 등록한 것으로 둔다 (복용 시각도 addTime 때 같은 시각으로).
     * 등록 시각이 지금(12:00)이면 그 전 회차는 BEFORE_REGISTRATION(D44) 이라 놓침·이행률 집계를 볼 수 없다.
     */
    protected long createSchedule(LocalDate startOfAd, int days, String name) throws Exception {
        long scheduleId = createScheduleRegisteredNow(startOfAd, days, name);
        registeredAt.put(scheduleId, startOfAd.minusDays(1).atStartOfDay());
        registerScheduleAt(scheduleId, registeredAt.get(scheduleId));
        return scheduleId;
    }

    /** 스케줄 등록 시각 (createSchedule 로 되돌린 것) */
    private final Map<Long, LocalDateTime> registeredAt = new java.util.HashMap<>();

    /**
     * 지금(고정 시각) 등록 - D44 등록 전 회차를 보는 테스트용
     */
    protected long createScheduleRegisteredNow(LocalDate startOfAd, int days, String name) throws Exception {
        String data = String.format("""
                {"name": "%s", "startOfAd": "%s",
                 "prescriptionDays": %d, "perDay": 3, "alarmType": "SOUND"}
                """, name, startOfAd, days);
        MockMultipartFile part = new MockMultipartFile("data", "", MediaType.APPLICATION_JSON_VALUE, data.getBytes());
        String body = mockMvc.perform(multipart("/medication-schedule").file(part)
                        .header("Authorization", bearerToken()))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).get("medicationScheduleId").asLong();
    }

    protected long addTime(long scheduleId, String takeTime) throws Exception {
        String body = mockMvc.perform(post("/medication-schedule/{id}/times", scheduleId)
                        .header("Authorization", bearerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"takeTime\": \"" + takeTime + "\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long timeId = objectMapper.readTree(body).get("medicationTimeId").asLong();
        if (registeredAt.containsKey(scheduleId)) {
            registerScheduleAt(scheduleId, registeredAt.get(scheduleId));
        }
        return timeId;
    }

    /**
     * 회차 기록 (TAKEN 은 takenAt 생략 → 현재 시각으로 저장되며 지난 날짜면 TAKEN_LATE 가 될 수 있다)
     */
    protected void recordDose(long scheduleId, long timeId, LocalDate date, String status) throws Exception {
        mockMvc.perform(put("/medication-doses/{s}/{t}/{d}", scheduleId, timeId, date)
                        .header("Authorization", bearerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"" + status + "\"}"))
                .andExpect(status().isOk());
    }

    /**
     * 정해진 시각에 먹은 것으로 기록
     */
    protected void recordTakenAt(long scheduleId, long timeId, LocalDate date, LocalDateTime takenAt) throws Exception {
        mockMvc.perform(put("/medication-doses/{s}/{t}/{d}", scheduleId, timeId, date)
                        .header("Authorization", bearerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"TAKEN\",\"takenAt\":\"" + takenAt + "\"}"))
                .andExpect(status().isOk());
    }

    protected void createSleep(String sleepAt, String wakeAt) throws Exception {
        mockMvc.perform(post("/sleep-record")
                        .header("Authorization", bearerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(String.format("{\"sleepAt\":\"%s\",\"wakeAt\":\"%s\",\"refreshed\":true}",
                                sleepAt, wakeAt)))
                .andExpect(status().isCreated());
    }

    /**
     * 증상 기록을 원하는 기록 시각으로 저장 (API 는 서버 저장 시각을 쓰므로 저장소로 직접 넣는다)
     *
     * @param items "증상code:심각도" 목록 (예: "HEADACHE:3")
     */
    protected long createSymptom(LocalDateTime createdAt, String... items) {
        SideEffectRecord record = sideEffectRecordRepository.save(SideEffectRecord.builder()
                .member(testMember)
                .createdAt(createdAt)
                .build());
        for (String item : items) {
            String[] codeAndDegree = item.split(":");
            SideEffect sideEffect = sideEffectRepository.findByCodeIn(List.of(codeAndDegree[0])).get(0);
            sideEffectSideEffectRecordRepository.save(SideEffectSideEffectRecord.builder()
                    .sideEffectRecordId(record.getSideEffectRecordId())
                    .sideEffectId(sideEffect.getSideEffectId())
                    .sideEffectRecord(record)
                    .sideEffect(sideEffect)
                    .degree(Integer.parseInt(codeAndDegree[1]))
                    .build());
        }
        return record.getSideEffectRecordId();
    }

    /**
     * 마음 일기 작성 (content 가 null 이면 기분만 기록)
     */
    protected void createDiary(LocalDate date, String moodType, String content) throws Exception {
        String json = content == null
                ? String.format("{\"diaryDate\":\"%s\",\"moodType\":\"%s\",\"diaryType\":\"MOOD_ONLY\"}",
                        date, moodType)
                : objectMapper.writeValueAsString(Map.of(
                        "diaryDate", date.toString(), "moodType", moodType,
                        "diaryType", "FREE_FORM", "freeContent", content));
        mockMvc.perform(post("/mood-diary")
                        .header("Authorization", bearerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json))
                .andExpect(status().isCreated());
    }
}

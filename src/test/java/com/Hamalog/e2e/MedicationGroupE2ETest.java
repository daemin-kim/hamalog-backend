package com.Hamalog.e2e;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.Hamalog.config.TestClockConfig;
import java.time.LocalDate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 복약 그룹 E2E (gaps G-I5·G-I6·G-I8) — 실제 요청처럼 테스트 트랜잭션 없이
 */
@DisplayName("E2E: 복약 그룹 (약 ↔ 그룹 연결)")
class MedicationGroupE2ETest extends BaseE2ETest {

    private long createSchedule(String name) throws Exception {
        String data = String.format("""
            {"name": "%s", "startOfAd": "%s", "prescriptionDays": 30, "perDay": 1, "alarmType": "SOUND"}
            """, name, TestClockConfig.NOW.toLocalDate());
        String body = mockMvc.perform(multipart("/medication-schedule")
                        .file(new MockMultipartFile("data", "", MediaType.APPLICATION_JSON_VALUE, data.getBytes()))
                        .header("Authorization", bearerToken()))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).get("medicationScheduleId").asLong();
    }

    private long createGroup(String json) throws Exception {
        String body = mockMvc.perform(post("/medication-group")
                        .header("Authorization", bearerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).get("groupId").asLong();
    }

    private ResultActions assign(long scheduleId, Long groupId) throws Exception {
        return mockMvc.perform(put("/medication-schedule/{id}/group", scheduleId)
                .header("Authorization", bearerToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"groupId\": " + groupId + "}"));
    }

    @Nested
    @DisplayName("그룹 지정")
    class Assign {

        @Test
        @Transactional(propagation = Propagation.NOT_SUPPORTED)
        @DisplayName("약을 그룹에 넣으면 스케줄 응답에 groupId·groupName·groupColor, 그룹 응답에 scheduleCount")
        void assignShowsOnBothSides() throws Exception {
            loginAsTestMember();
            long vitamin = createSchedule("비타민");
            long omega = createSchedule("오메가3");
            long bp = createSchedule("혈압약");
            long supplements = createGroup("{\"name\":\"영양제\",\"color\":\"green\"}");

            assign(vitamin, supplements)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.medicationScheduleId").value(vitamin))
                    .andExpect(jsonPath("$.groupId").value(supplements))
                    .andExpect(jsonPath("$.groupName").value("영양제"))
                    .andExpect(jsonPath("$.groupColor").value("green"));
            assign(omega, supplements).andExpect(status().isOk());

            mockMvc.perform(get("/medication-schedule").header("Authorization", bearerToken()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.schedules[?(@.medicationScheduleId == %d)].groupName", vitamin).value("영양제"))
                    .andExpect(jsonPath("$.schedules[?(@.medicationScheduleId == %d)].groupColor", omega).value("green"))
                    .andExpect(jsonPath("$.schedules[?(@.medicationScheduleId == %d)].groupId", bp).value(contains(nullValue())));
            mockMvc.perform(get("/medication-schedule/{id}", vitamin).header("Authorization", bearerToken()))
                    .andExpect(jsonPath("$.groupId").value(supplements));

            mockMvc.perform(get("/medication-group").header("Authorization", bearerToken()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$[0].groupId").value(supplements))
                    .andExpect(jsonPath("$[0].color").value("green"))
                    .andExpect(jsonPath("$[0].scheduleCount").value(2))
                    .andExpect(jsonPath("$[0].activeScheduleCount").value(2));
        }

        @Test
        @Transactional(propagation = Propagation.NOT_SUPPORTED)
        @DisplayName("한 약은 그룹 0~1개: 다른 그룹에 넣으면 옮겨지고, null 이면 빠진다")
        void moveAndUnassign() throws Exception {
            loginAsTestMember();
            long medicine = createSchedule("감기약");
            long groupA = createGroup("{\"name\":\"감기약\",\"color\":\"BLUE\"}");
            long groupB = createGroup("{\"name\":\"병원 처방약\"}");

            assign(medicine, groupA).andExpect(status().isOk());
            assign(medicine, groupB).andExpect(status().isOk()).andExpect(jsonPath("$.groupId").value(groupB));

            mockMvc.perform(get("/medication-group/{id}", groupA).header("Authorization", bearerToken()))
                    .andExpect(jsonPath("$.scheduleCount").value(0));
            mockMvc.perform(get("/medication-group/{id}", groupB).header("Authorization", bearerToken()))
                    .andExpect(jsonPath("$.scheduleCount").value(1))
                    // 색을 생략하면 아직 안 쓴 첫 색 (BLUE 는 A 가 씀 → 팔레트 첫 색 RED)
                    .andExpect(jsonPath("$.color").value("red"));

            assign(medicine, null).andExpect(status().isOk()).andExpect(jsonPath("$.groupId").value(nullValue()));
            mockMvc.perform(get("/medication-group/{id}", groupB).header("Authorization", bearerToken()))
                    .andExpect(jsonPath("$.scheduleCount").value(0));
        }

        @Test
        @Transactional(propagation = Propagation.NOT_SUPPORTED)
        @DisplayName("그룹 저장의 scheduleIds 로 약 구성을 한 번에 정하고, 그룹을 지워도 약은 남는다")
        void scheduleIdsOnGroupSave() throws Exception {
            loginAsTestMember();
            long a = createSchedule("약A");
            long b = createSchedule("약B");
            long c = createSchedule("약C");
            long group = createGroup("{\"name\":\"정신과 약\",\"color\":\"PURPLE\",\"scheduleIds\":[" + a + "," + b + "]}");

            mockMvc.perform(put("/medication-group/{id}", group)
                            .header("Authorization", bearerToken())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"scheduleIds\":[" + b + "," + c + "]}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.scheduleCount").value(2));
            mockMvc.perform(get("/medication-schedule/{id}", a).header("Authorization", bearerToken()))
                    .andExpect(jsonPath("$.groupId").value(nullValue()));

            mockMvc.perform(delete("/medication-group/{id}", group).header("Authorization", bearerToken()))
                    .andExpect(status().isNoContent());
            mockMvc.perform(get("/medication-schedule/{id}", c).header("Authorization", bearerToken()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.groupId").value(nullValue()));
        }

        @Test
        @Transactional(propagation = Propagation.NOT_SUPPORTED)
        @DisplayName("팔레트 밖의 색·이름 중복은 거절")
        void invalidColorAndDuplicateName() throws Exception {
            loginAsTestMember();
            mockMvc.perform(post("/medication-group")
                            .header("Authorization", bearerToken())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"name\":\"영양제\",\"color\":\"#FF0000\"}"))
                    .andExpect(status().isBadRequest());
            createGroup("{\"name\":\"영양제\"}");
            mockMvc.perform(post("/medication-group")
                            .header("Authorization", bearerToken())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"name\":\"영양제\"}"))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("DUPLICATE_GROUP_NAME"));
        }

        @Test
        @Transactional(propagation = Propagation.NOT_SUPPORTED)
        @DisplayName("대소문자만 바꾸는 이름 바꾸기(vitamin → Vitamin)는 자기 자신과 겹치지 않는다 (MySQL ai_ci 에서 409 였음), 다른 그룹 이름은 409")
        void renameByCaseOnly() throws Exception {
            loginAsTestMember();
            long vitamin = createGroup("{\"name\":\"vitamin\"}");
            createGroup("{\"name\":\"omega\"}");

            mockMvc.perform(put("/medication-group/{id}", vitamin)
                            .header("Authorization", bearerToken())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"name\":\"Vitamin\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.name").value("Vitamin"));
            mockMvc.perform(put("/medication-group/{id}", vitamin)
                            .header("Authorization", bearerToken())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"name\":\"omega\"}"))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("DUPLICATE_GROUP_NAME"));
        }
    }

    @Nested
    @DisplayName("홈 회차의 그룹")
    class DoseGroup {

        @Test
        @Transactional(propagation = Propagation.NOT_SUPPORTED)
        @DisplayName("GET /medication-doses·PUT·batch 응답의 회차마다 group {groupId,name,color} (없으면 null)")
        void doseCarriesGroup() throws Exception {
            loginAsTestMember();
            LocalDate today = TestClockConfig.NOW.toLocalDate();
            long vitamin = createScheduleStartingOn("비타민", today);
            long bp = createScheduleStartingOn("혈압약", today);
            long vitaminTime = addTime(vitamin, "08:00");
            long bpTime = addTime(bp, "08:00");
            long supplements = createGroup("{\"name\":\"영양제\",\"color\":\"teal\"}");
            assign(vitamin, supplements).andExpect(status().isOk());

            mockMvc.perform(get("/medication-doses").param("date", today.toString()).header("Authorization", bearerToken()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.slots[0].doses[?(@.scheduleId == %d)].group.groupId", vitamin).value(contains((int) supplements)))
                    .andExpect(jsonPath("$.slots[0].doses[?(@.scheduleId == %d)].group.name", vitamin).value(contains("영양제")))
                    .andExpect(jsonPath("$.slots[0].doses[?(@.scheduleId == %d)].group.color", vitamin).value(contains("teal")))
                    .andExpect(jsonPath("$.slots[0].doses[?(@.scheduleId == %d)].group", bp).value(contains(nullValue())));

            mockMvc.perform(put("/medication-doses/{s}/{t}/{d}", vitamin, vitaminTime, today)
                            .header("Authorization", bearerToken())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"status\":\"TAKEN\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.group.name").value("영양제"))
                    .andExpect(jsonPath("$.group.color").value("teal"));

            mockMvc.perform(post("/medication-doses/batch")
                            .header("Authorization", bearerToken())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(String.format("{\"date\":\"%s\",\"doses\":[{\"scheduleId\":%d,\"timeId\":%d}]}",
                                    today, bp, bpTime)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.slots[0].doses[?(@.scheduleId == %d)].group.color", vitamin).value(contains("teal")))
                    .andExpect(jsonPath("$.slots[0].doses[?(@.scheduleId == %d)].group", bp).value(contains(nullValue())));
        }

        private long createScheduleStartingOn(String name, LocalDate startOfAd) throws Exception {
            String data = String.format("""
                {"name": "%s", "startOfAd": "%s", "prescriptionDays": 30, "perDay": 1, "alarmType": "SOUND"}
                """, name, startOfAd);
            String body = mockMvc.perform(multipart("/medication-schedule")
                            .file(new MockMultipartFile("data", "", MediaType.APPLICATION_JSON_VALUE, data.getBytes()))
                            .header("Authorization", bearerToken()))
                    .andExpect(status().isCreated())
                    .andReturn().getResponse().getContentAsString();
            return objectMapper.readTree(body).get("medicationScheduleId").asLong();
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
    }

    @Nested
    @DisplayName("소유권")
    class Ownership {

        @Test
        @Transactional(propagation = Propagation.NOT_SUPPORTED)
        @DisplayName("남의 약은 내 그룹에 못 넣고(404), 내 약을 남의 그룹에 못 넣는다(404)")
        void cannotLinkAcrossMembers() throws Exception {
            loginAsTestMember();
            long myMedicine = createSchedule("내 약");
            long myGroup = createGroup("{\"name\":\"내 그룹\"}");

            String otherLoginId = "other" + java.util.UUID.randomUUID().toString().substring(0, 8) + "@hamalog.com";
            createTestMember(otherLoginId, TEST_PASSWORD, "다른유저");
            login(otherLoginId, TEST_PASSWORD);
            long othersGroup = createGroup("{\"name\":\"남의 그룹\"}");

            // 남의 약 → 내(다른 회원) 그룹
            assign(myMedicine, othersGroup).andExpect(status().isNotFound());
            // 그룹 저장으로도 못 넣는다
            mockMvc.perform(put("/medication-group/{id}", othersGroup)
                            .header("Authorization", bearerToken())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"scheduleIds\":[" + myMedicine + "]}"))
                    .andExpect(status().isNotFound());

            // 원래 회원: 내 약 → 남의 그룹은 404 (그룹이 있는지도 알려주지 않음)
            loginAsTestMember();
            assign(myMedicine, othersGroup).andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("MEDICATION_GROUP_NOT_FOUND"));
            assign(myMedicine, myGroup).andExpect(status().isOk());
            mockMvc.perform(get("/medication-group/{id}", othersGroup).header("Authorization", bearerToken()))
                    .andExpect(status().isNotFound());
        }
    }
}

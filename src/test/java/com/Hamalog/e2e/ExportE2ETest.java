package com.Hamalog.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.Hamalog.config.TestClockConfig;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 내 기록 내보내기 파일 이름 (gaps G-I7): 회원 번호 없이 영문 파일명, attachment 로 내려준다
 */
@DisplayName("E2E: 내 기록 내보내기 파일 이름")
class ExportE2ETest extends BaseE2ETest {

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("전체 기록 JSON: hamalog-all-records_{오늘}.json")
    void allRecordsFilename() throws Exception {
        loginAsTestMember();

        String disposition = mockMvc.perform(get("/export/my-data/download").header("Authorization", bearerToken()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getHeader("Content-Disposition");

        assertThat(disposition)
                .isEqualTo("attachment; filename=\"hamalog-all-records_" + TestClockConfig.NOW.toLocalDate() + ".json\"")
                .doesNotContain(String.valueOf(testMember.getMemberId()) + "_");
    }

    @Test
    @DisplayName("진료용 복약 기록 CSV: hamalog-medication-records_{시작}_{끝}.csv")
    void medicationRecordsFilename() throws Exception {
        loginAsTestMember();

        mockMvc.perform(get("/export/medication-records")
                        .param("startDate", "2026-09-01")
                        .param("endDate", "2026-11-29")
                        .header("Authorization", bearerToken()))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition",
                        "attachment; filename=\"hamalog-medication-records_2026-09-01_2026-11-29.csv\""));
    }
}

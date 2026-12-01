package com.Hamalog.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.Hamalog.config.TestClockConfig;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;

/**
 * 회귀(QA R4-011): 약 사진 응답이 no-store 라 웹에서 시간대를 접었다 펴거나 탭을 옮길 때마다 다시 받았다.
 */
@DisplayName("E2E: 약 사진은 ?v=버전이 맞으면 오래 캐시(private, immutable), 아니면 no-cache + ETag·304")
class MedicationImageCacheE2ETest extends BaseE2ETest {

    private static final byte[] PNG = java.util.Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNkYPhfDwAChwGA60e6kgAAAABJRU5ErkJggg==");

    @Test
    @DisplayName("버전이 맞으면 immutable, 없으면 no-cache, If-None-Match 가 같으면 304, 남의 사진은 404")
    void versionedImageIsCacheable() throws Exception {
        loginAsTestMember();
        String data = String.format("""
                {"name": "사진약", "startOfAd": "%s", "prescriptionDays": 7, "perDay": 1, "alarmType": "SOUND"}
                """, TestClockConfig.NOW.toLocalDate());
        String body = mockMvc.perform(multipart("/medication-schedule")
                        .file(new MockMultipartFile("data", "", MediaType.APPLICATION_JSON_VALUE, data.getBytes()))
                        .file(new MockMultipartFile("image", "pill.png", "image/png", PNG))
                        .header("Authorization", bearerToken()))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long id = objectMapper.readTree(body).get("medicationScheduleId").asLong();
        String version = objectMapper.readTree(body).get("imageVersion").asString();

        var versioned = mockMvc.perform(get("/medication-schedule/{id}/image", id).param("v", version)
                        .header("Authorization", bearerToken()))
                .andExpect(status().isOk())
                .andReturn().getResponse();
        assertThat(versioned.getHeader(HttpHeaders.CACHE_CONTROL))
                .contains("private").contains("immutable").contains("max-age=31536000").doesNotContain("no-store");
        String etag = versioned.getHeader(HttpHeaders.ETAG);
        assertThat(etag).contains(version);

        var plain = mockMvc.perform(get("/medication-schedule/{id}/image", id).header("Authorization", bearerToken()))
                .andExpect(status().isOk())
                .andReturn().getResponse();
        assertThat(plain.getHeader(HttpHeaders.CACHE_CONTROL)).contains("no-cache").contains("private");

        var stale = mockMvc.perform(get("/medication-schedule/{id}/image", id).param("v", "old.png")
                        .header("Authorization", bearerToken()))
                .andExpect(status().isOk())
                .andReturn().getResponse();
        assertThat(stale.getHeader(HttpHeaders.CACHE_CONTROL)).contains("no-cache").doesNotContain("immutable");

        mockMvc.perform(get("/medication-schedule/{id}/image", id).header("Authorization", bearerToken())
                        .header(HttpHeaders.IF_NONE_MATCH, etag))
                .andExpect(status().isNotModified());

        // 남의 사진은 버전을 알아도 없는 것과 같게 404
        String other = "other" + java.util.UUID.randomUUID().toString().substring(0, 8) + "@hamalog.com";
        createTestMember(other, TEST_PASSWORD, "다른유저");
        login(other, TEST_PASSWORD);
        mockMvc.perform(get("/medication-schedule/{id}/image", id).param("v", version)
                        .header("Authorization", bearerToken()))
                .andExpect(status().isNotFound());
    }
}

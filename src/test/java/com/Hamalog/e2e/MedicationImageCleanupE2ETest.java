package com.Hamalog.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.Hamalog.config.TestClockConfig;
import com.Hamalog.domain.member.Member;
import com.Hamalog.repository.medication.MedicationScheduleRepository;
import com.Hamalog.service.auth.MemberDataPurgeService;
import com.Hamalog.service.medication.FileStorageService;
import java.time.LocalDate;
import java.util.Base64;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 약 사진 파일 정리 (실제 트랜잭션·실제 디스크)
 *
 * 회귀: 스케줄을 지우거나 회원을 최종 삭제해도 사진 파일이 디스크에 남았다 (개인 건강 정보).
 * 사진 교체는 이전 파일을 먼저 지우고 새 파일을 검증·저장해서, 새 파일이 거절되면 DB 가 지워진 파일을 가리켰다.
 */
@DisplayName("E2E: 약 사진 파일 정리 (삭제·교체·회원 최종 삭제)")
class MedicationImageCleanupE2ETest extends BaseE2ETest {

    private static final LocalDate TODAY = TestClockConfig.NOW.toLocalDate();
    private static final byte[] PNG = Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNkYPhfDwAChwGA60e6kgAAAABJRU5ErkJggg==");

    @Autowired
    private MedicationScheduleRepository medicationScheduleRepository;

    @Autowired
    private FileStorageService fileStorageService;

    @Autowired
    private MemberDataPurgeService memberDataPurgeService;

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("스케줄을 지우면 사진 파일도 지워진다")
    void deletingScheduleDeletesImage() throws Exception {
        loginAsTestMember();
        long scheduleId = createScheduleWithImage();
        String image = imageOf(scheduleId);
        assertThat(fileStorageService.exists(image)).isTrue();

        mockMvc.perform(delete("/medication-schedule/{id}", scheduleId).header("Authorization", bearerToken()))
                .andExpect(status().isNoContent());

        assertThat(fileStorageService.exists(image)).isFalse();
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("사진 교체: 새 파일로 바뀌고 이전 파일은 지워진다")
    void replacingImageDeletesOldFile() throws Exception {
        loginAsTestMember();
        long scheduleId = createScheduleWithImage();
        String oldImage = imageOf(scheduleId);

        mockMvc.perform(multipart(HttpMethod.PUT, "/medication-schedule/{id}/image", scheduleId)
                        .file(new MockMultipartFile("image", "new.png", "image/png", PNG))
                        .header("Authorization", bearerToken()))
                .andExpect(status().isOk());

        String newImage = imageOf(scheduleId);
        assertThat(newImage).isNotEqualTo(oldImage);
        assertThat(fileStorageService.exists(newImage)).isTrue();
        assertThat(fileStorageService.exists(oldImage)).isFalse();
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("사진 교체가 거절되면(이미지 아님) DB·이전 파일 모두 그대로")
    void rejectedReplacementKeepsOldImage() throws Exception {
        loginAsTestMember();
        long scheduleId = createScheduleWithImage();
        String oldImage = imageOf(scheduleId);

        mockMvc.perform(multipart(HttpMethod.PUT, "/medication-schedule/{id}/image", scheduleId)
                        .file(new MockMultipartFile("image", "fake.png", "image/png", "not an image".getBytes()))
                        .header("Authorization", bearerToken()))
                .andExpect(status().isBadRequest());

        assertThat(imageOf(scheduleId)).isEqualTo(oldImage);
        assertThat(fileStorageService.exists(oldImage)).isTrue();
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .get("/medication-schedule/{id}/image", scheduleId).header("Authorization", bearerToken()))
                .andExpect(status().isOk());
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("사진만 삭제하면 파일도 지워지고, 이후 조회는 404")
    void removingImageDeletesFile() throws Exception {
        loginAsTestMember();
        long scheduleId = createScheduleWithImage();
        String image = imageOf(scheduleId);

        mockMvc.perform(delete("/medication-schedule/{id}/image", scheduleId).header("Authorization", bearerToken()))
                .andExpect(status().isNoContent());

        assertThat(fileStorageService.exists(image)).isFalse();
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .get("/medication-schedule/{id}/image", scheduleId).header("Authorization", bearerToken()))
                .andExpect(status().isNotFound());
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("회원 최종 삭제는 그 회원의 사진 파일을 모두 지운다")
    void purgeDeletesAllImages() throws Exception {
        loginAsTestMember();
        String first = imageOf(createScheduleWithImage());
        String second = imageOf(createScheduleWithImage());
        Member member = testMember;

        assertThat(memberDataPurgeService.purge(member.getMemberId())).isTrue();

        assertThat(fileStorageService.exists(first)).isFalse();
        assertThat(fileStorageService.exists(second)).isFalse();
    }

    private long createScheduleWithImage() throws Exception {
        String data = String.format("""
                {"memberId": %d, "name": "비타민D", "startOfAd": "%s",
                 "prescriptionDays": 30, "perDay": 1, "alarmType": "SOUND"}
                """, testMember.getMemberId(), TODAY);
        String body = mockMvc.perform(multipart("/medication-schedule")
                        .file(new MockMultipartFile("data", "", MediaType.APPLICATION_JSON_VALUE, data.getBytes()))
                        .file(new MockMultipartFile("image", "pill.png", "image/png", PNG))
                        .header("Authorization", bearerToken()))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).get("medicationScheduleId").asLong();
    }

    private String imageOf(long scheduleId) {
        String image = medicationScheduleRepository.findById(scheduleId).orElseThrow().getImagePath();
        assertThat(image).isNotBlank();
        return image;
    }
}

package com.Hamalog.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.Hamalog.config.TestClockConfig;
import com.Hamalog.domain.medication.DoseStatus;
import com.Hamalog.dto.medication.request.DoseRecordRequest;
import com.Hamalog.repository.hama.MemberWalletRepository;
import com.Hamalog.repository.medication.MedicationRecordRepository;
import com.Hamalog.service.medication.MedicationDoseCommandService;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 같은 복용 회차 동시 기록 (실제 트랜잭션, 여러 스레드)
 *
 * 회귀: 두 기기(또는 앱 두 개)가 같은 회차를 거의 동시에 PUT 하면 한쪽이
 * ObjectOptimisticLockingFailureException → 409 OPTIMISTIC_LOCK_FAILED 로 실패했다.
 * 기록 행을 잠그고 덮어쓰므로 이제 차례로 처리되고 모두 성공한다.
 */
@DisplayName("동시성: 같은 복용 회차 기록")
class MedicationDoseConcurrencyTest extends BaseE2ETest {

    private static final int THREADS = 6;
    private static final LocalDate TODAY = TestClockConfig.NOW.toLocalDate();

    @Autowired
    private MedicationDoseCommandService medicationDoseCommandService;

    @Autowired
    private MedicationRecordRepository medicationRecordRepository;

    @Autowired
    private MemberWalletRepository memberWalletRepository;

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("기록이 있는 회차에 PUT 6건이 동시에 와도 낙관적 락 실패 없이 차례로 덮어쓰고 기록은 1건")
    void concurrentWritesOnSameDose() throws Exception {
        loginAsTestMember();
        Long memberId = testMember.getMemberId();
        String data = String.format("""
            {"memberId": %d, "name": "혈압약", "startOfAd": "%s", "prescriptionDays": 7, "perDay": 1,
             "alarmType": "SOUND"}
            """, memberId, TODAY.minusDays(1));
        String body = mockMvc.perform(multipart("/medication-schedule")
                        .file(new MockMultipartFile("data", "", MediaType.APPLICATION_JSON_VALUE, data.getBytes()))
                        .header("Authorization", bearerToken()))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long scheduleId = objectMapper.readTree(body).get("medicationScheduleId").asLong();
        String time = mockMvc.perform(post("/medication-schedule/{id}/times", scheduleId)
                        .header("Authorization", bearerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"takeTime\": \"08:00\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long timeId = objectMapper.readTree(time).get("medicationTimeId").asLong();
        medicationDoseCommandService.recordDose(memberId, scheduleId, timeId, TODAY,
                new DoseRecordRequest(DoseRecordRequest.Status.TAKEN, null));

        ExecutorService executor = Executors.newFixedThreadPool(THREADS);
        CountDownLatch start = new CountDownLatch(1);
        Queue<Object> results = new ConcurrentLinkedQueue<>();
        for (int i = 0; i < THREADS; i++) {
            DoseRecordRequest.Status recordStatus = i % 2 == 0
                    ? DoseRecordRequest.Status.SKIPPED
                    : DoseRecordRequest.Status.TAKEN;
            executor.submit(() -> {
                try {
                    start.await();
                    results.add(medicationDoseCommandService.recordDose(memberId, scheduleId, timeId, TODAY,
                            new DoseRecordRequest(recordStatus, null)));
                } catch (Throwable e) {
                    results.add(e);
                }
            });
        }
        start.countDown();
        executor.shutdown();
        assertThat(executor.awaitTermination(60, TimeUnit.SECONDS)).isTrue();

        List<Object> outcomes = new ArrayList<>(results);
        assertThat(outcomes).hasSize(THREADS).noneMatch(Throwable.class::isInstance);
        // 08:00 회차를 12:00 에 먹음 → TAKEN_LATE
        assertThat(outcomes).extracting("status").containsOnly(DoseStatus.SKIPPED, DoseStatus.TAKEN_LATE);
        assertThat(medicationRecordRepository.findByMemberIdAndScheduledDateBetween(memberId, TODAY, TODAY)).hasSize(1);
        // 오늘 회차 1개를 처음 기록할 때 '오늘 약 기록' 10코인 1번만 (동시 덮어쓰기로 재지급 없음)
        assertThat(memberWalletRepository.findById(memberId).orElseThrow().getBalance()).isEqualTo(10);
    }
}

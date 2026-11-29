package com.Hamalog.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.Hamalog.domain.medication.MedicationSchedule;
import com.Hamalog.domain.sideEffect.SideEffectRecord;
import com.Hamalog.repository.medication.MedicationRecordRepository;
import com.Hamalog.repository.medication.MedicationScheduleRepository;
import com.Hamalog.repository.sideEffect.SideEffectRecordRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 기록이 있는 약 삭제 (실제 트랜잭션)
 *
 * 회귀(QA 라운드 3): 복용 기록이 있는 약을 지우면 medication_time 삭제가 medication_record FK 에 걸려 500 DATABASE_ERROR.
 * 운영 MySQL 은 FK ON DELETE CASCADE 라 지워졌지만 Hibernate 가 만든 로컬·테스트 스키마에는 CASCADE 가 없었다.
 */
@DisplayName("E2E: 복용 기록·증상 연결이 있는 약도 지워진다 (기록은 함께 삭제, 증상 기록은 연결만 끊김)")
class ScheduleDeleteWithRecordsE2ETest extends RecordE2ESupport {

    @Autowired
    private MedicationRecordRepository medicationRecordRepository;

    @Autowired
    private MedicationScheduleRepository medicationScheduleRepository;

    @Autowired
    private SideEffectRecordRepository sideEffectRecordRepository;

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("기록 있는 약 DELETE → 204, 복용 기록 삭제, 연결된 증상 기록은 남고 연결만 null")
    void deleteScheduleWithRecordsAndLinkedSymptom() throws Exception {
        loginAsTestMember();
        long scheduleId = createSchedule(TODAY.minusDays(3), 14, "오메가3");
        long morning = addTime(scheduleId, "08:00");
        recordDose(scheduleId, morning, TODAY.minusDays(2), "TAKEN");
        recordDose(scheduleId, morning, TODAY.minusDays(1), "SKIPPED");
        long symptomId = createSymptom(TODAY.atTime(9, 0), "HEADACHE:2");
        MedicationSchedule schedule = medicationScheduleRepository.findById(scheduleId).orElseThrow();
        SideEffectRecord symptom = sideEffectRecordRepository.findById(symptomId).orElseThrow();
        symptom.linkToMedicationSchedule(schedule);
        sideEffectRecordRepository.save(symptom);

        mockMvc.perform(delete("/medication-schedule/{id}", scheduleId).header("Authorization", bearerToken()))
                .andExpect(status().isNoContent());

        assertThat(medicationScheduleRepository.findById(scheduleId)).isEmpty();
        assertThat(medicationRecordRepository.findAll())
                .noneMatch(record -> record.getMedicationSchedule().getMedicationScheduleId().equals(scheduleId));
        SideEffectRecord after = sideEffectRecordRepository.findById(symptomId).orElseThrow();
        assertThat(after.isLinkedToMedication()).as("증상 기록은 남고 약 연결만 끊긴다").isFalse();
    }
}

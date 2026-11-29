package com.Hamalog.config;

import com.Hamalog.domain.medication.DosePolicy;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 복용 회차 상태 판정 설정
 *
 * hamalog.medication.dose-grace-period: 예정 시각부터 복용으로 인정하는 시간 (기본 2h).
 * 이 시간이 지나도록 기록이 없으면 MISSED, 이 시간 이후 복용은 TAKEN_LATE.
 */
@Configuration
public class MedicationDoseConfig {

    @Bean
    public DosePolicy dosePolicy(@Value("${hamalog.medication.dose-grace-period:2h}") Duration gracePeriod) {
        return new DosePolicy(gracePeriod);
    }
}

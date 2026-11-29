package com.Hamalog.service.home;

import com.Hamalog.domain.medication.MedicationDose;
import java.util.List;

/**
 * 다른 패키지 테스트에서 HomeCalendarService 의 날짜별 복용률 계산을 확인하기 위한 접근자
 */
public final class HomeCalendarServiceTestAccess {

    private HomeCalendarServiceTestAccess() {
    }

    public static Double doseRate(List<MedicationDose> doses) {
        return HomeCalendarService.doseRate(doses);
    }
}

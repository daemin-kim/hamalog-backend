package com.Hamalog.service.medication;

import com.Hamalog.domain.medication.AlarmType;
import com.Hamalog.domain.medication.MedicationRecord;
import com.Hamalog.domain.medication.MedicationSchedule;
import com.Hamalog.domain.medication.MedicationTime;
import com.Hamalog.domain.member.Member;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * 복용 회차 단위 테스트용 엔티티·고정 Clock 생성 도우미
 */
final class MedicationDoseFixtures {

    static final ZoneId ZONE = ZoneId.of("Asia/Seoul");

    private MedicationDoseFixtures() {
    }

    static Clock clockAt(LocalDateTime now) {
        return Clock.fixed(now.atZone(ZONE).toInstant(), ZONE);
    }

    static Member member(Long memberId) {
        Member member = Member.builder()
                .loginId("member" + memberId + "@hamalog.com")
                .password("password")
                .name("테스트")
                .nickName("닉네임")
                .phoneNumber("01012345678")
                .birth(LocalDate.of(1990, 1, 1))
                .createdAt(LocalDateTime.of(2026, 1, 1, 0, 0))
                .build();
        ReflectionTestUtils.setField(member, "memberId", memberId);
        return member;
    }

    static MedicationSchedule schedule(Long scheduleId, Member member, String name, LocalDate startOfAd, int days) {
        MedicationSchedule schedule = new MedicationSchedule(
                member, name, "하마내과", startOfAd, null, startOfAd, days, 1, AlarmType.SOUND);
        ReflectionTestUtils.setField(schedule, "medicationScheduleId", scheduleId);
        return schedule;
    }

    static MedicationTime time(MedicationSchedule schedule, Long timeId, LocalTime takeTime) {
        MedicationTime time = schedule.addMedicationTime(takeTime);
        ReflectionTestUtils.setField(time, "medicationTimeId", timeId);
        return time;
    }

    static MedicationRecord record(
            Long recordId,
            MedicationSchedule schedule,
            MedicationTime time,
            LocalDate date,
            boolean taken,
            LocalDateTime takenAt
    ) {
        MedicationRecord record = new MedicationRecord(schedule, time, date, taken, takenAt);
        ReflectionTestUtils.setField(record, "medicationRecordId", recordId);
        return record;
    }
}

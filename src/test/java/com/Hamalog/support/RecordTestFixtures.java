package com.Hamalog.support;

import com.Hamalog.domain.diary.DiaryType;
import com.Hamalog.domain.diary.MoodDiary;
import com.Hamalog.domain.diary.MoodType;
import com.Hamalog.domain.medication.AlarmType;
import com.Hamalog.domain.medication.MedicationRecord;
import com.Hamalog.domain.medication.MedicationSchedule;
import com.Hamalog.domain.medication.MedicationTime;
import com.Hamalog.domain.member.Member;
import com.Hamalog.domain.sideEffect.SideEffect;
import com.Hamalog.domain.sideEffect.SideEffectRecord;
import com.Hamalog.domain.sideEffect.SideEffectSideEffectRecord;
import com.Hamalog.domain.sideEffect.SystemSideEffect;
import com.Hamalog.domain.sleep.SleepRecord;
import com.Hamalog.dto.diary.projection.MoodDiaryProjection;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * 홈·하루 로그·리포트 단위 테스트용 엔티티·고정 Clock 생성 도우미 (ID 를 직접 넣는다)
 */
public final class RecordTestFixtures {

    public static final ZoneId ZONE = ZoneId.of("Asia/Seoul");

    private RecordTestFixtures() {
    }

    public static Clock clockAt(LocalDateTime now) {
        return Clock.fixed(now.atZone(ZONE).toInstant(), ZONE);
    }

    public static Member member(Long memberId) {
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

    // ========== 복약 ==========

    public static MedicationSchedule schedule(Long scheduleId, Member member, String name, LocalDate startOfAd, int days) {
        MedicationSchedule schedule = new MedicationSchedule(
                member, name, "하마내과", startOfAd, null, startOfAd, days, 1, AlarmType.SOUND);
        ReflectionTestUtils.setField(schedule, "medicationScheduleId", scheduleId);
        return schedule;
    }

    public static MedicationTime time(MedicationSchedule schedule, Long timeId, LocalTime takeTime) {
        MedicationTime time = schedule.addMedicationTime(takeTime);
        ReflectionTestUtils.setField(time, "medicationTimeId", timeId);
        return time;
    }

    public static MedicationRecord taken(MedicationSchedule schedule, MedicationTime time, LocalDate date) {
        return new MedicationRecord(schedule, time, date, true, date.atTime(time.getTakeTime()));
    }

    public static MedicationRecord skipped(MedicationSchedule schedule, MedicationTime time, LocalDate date) {
        return new MedicationRecord(schedule, time, date, false, null);
    }

    // ========== 증상 ==========

    public static SideEffect system(SystemSideEffect definition, long sideEffectId) {
        SideEffect sideEffect = SideEffect.system(definition);
        ReflectionTestUtils.setField(sideEffect, "sideEffectId", sideEffectId);
        return sideEffect;
    }

    public static SideEffect custom(Member owner, String name, long sideEffectId) {
        SideEffect sideEffect = SideEffect.custom(owner, name);
        ReflectionTestUtils.setField(sideEffect, "sideEffectId", sideEffectId);
        return sideEffect;
    }

    public static SideEffectRecord symptomRecord(long recordId, Member member, LocalDateTime createdAt) {
        return SideEffectRecord.builder()
                .sideEffectRecordId(recordId)
                .member(member)
                .createdAt(createdAt)
                .build();
    }

    public static SideEffectSideEffectRecord symptomItem(SideEffectRecord record, SideEffect sideEffect, int degree) {
        return SideEffectSideEffectRecord.builder()
                .sideEffectRecordId(record.getSideEffectRecordId())
                .sideEffectId(sideEffect.getSideEffectId())
                .sideEffectRecord(record)
                .sideEffect(sideEffect)
                .degree(degree)
                .build();
    }

    // ========== 수면 ==========

    public static SleepRecord sleep(long sleepRecordId, Member member, LocalDateTime sleepAt, LocalDateTime wakeAt) {
        SleepRecord record = new SleepRecord(member, sleepAt, wakeAt, null);
        ReflectionTestUtils.setField(record, "sleepRecordId", sleepRecordId);
        return record;
    }

    // ========== 마음 일기 ==========

    public static MoodDiaryProjection mood(long moodDiaryId, Long memberId, LocalDate date, MoodType moodType) {
        return new MoodDiaryProjection(moodDiaryId, memberId, date, moodType, DiaryType.MOOD_ONLY, date.atTime(21, 0));
    }

    public static MoodDiary freeFormDiary(long moodDiaryId, Member member, LocalDate date, MoodType moodType,
                                          String content) {
        MoodDiary diary = MoodDiary.createFreeFormType(member, date, moodType, content);
        ReflectionTestUtils.setField(diary, "moodDiaryId", moodDiaryId);
        return diary;
    }

    public static MoodDiary templateDiary(long moodDiaryId, Member member, LocalDate date, MoodType moodType,
                                          String answer1, String answer2, String answer3, String answer4) {
        MoodDiary diary = MoodDiary.createTemplateType(member, date, moodType, answer1, answer2, answer3, answer4);
        ReflectionTestUtils.setField(diary, "moodDiaryId", moodDiaryId);
        return diary;
    }

    public static MoodDiary moodOnlyDiary(long moodDiaryId, Member member, LocalDate date, MoodType moodType) {
        MoodDiary diary = MoodDiary.createMoodOnlyType(member, date, moodType);
        ReflectionTestUtils.setField(diary, "moodDiaryId", moodDiaryId);
        return diary;
    }
}

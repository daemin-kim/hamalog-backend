package com.Hamalog.service.home;

import com.Hamalog.domain.activity.LogicalDateRange;
import com.Hamalog.domain.activity.RecordDates;
import com.Hamalog.repository.diary.MoodDiaryRepository;
import com.Hamalog.repository.medication.MedicationRecordRepository;
import com.Hamalog.repository.sideEffect.SideEffectRecordRepository;
import com.Hamalog.repository.sleep.SleepRecordRepository;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 기록한 날짜 조회기
 *
 * 복약 기록·증상·수면·마음 일기가 있는 날짜를 종류별로 모은다. 기록 내용은 읽지 않고 날짜만 읽으며,
 * 구간 하나에 종류별 1번씩, 4번의 조회로 끝난다 (날짜 수만큼 조회하지 않음).
 */
@Component
@RequiredArgsConstructor
public class RecordDateReader {

    private final MedicationRecordRepository medicationRecordRepository;
    private final SideEffectRecordRepository sideEffectRecordRepository;
    private final SleepRecordRepository sleepRecordRepository;
    private final MoodDiaryRepository moodDiaryRepository;

    /**
     * 구간 안의 종류별 기록 날짜
     */
    public RecordDates read(Long memberId, LogicalDateRange range) {
        Set<LocalDate> doseDates = new HashSet<>(
                medicationRecordRepository.findRecordedDatesByMemberId(memberId, range.from(), range.to()));
        Set<LocalDate> symptomDates = sideEffectRecordRepository
                .findCreatedAtsByMemberId(memberId, range.startAt(), range.endBefore()).stream()
                .map(LogicalDateRange::logicalDateOf)
                .collect(Collectors.toSet());
        Set<LocalDate> sleepDates = new HashSet<>(
                sleepRecordRepository.findRecordDatesByMemberId(memberId, range.from(), range.to()));
        Set<LocalDate> diaryDates = new HashSet<>(
                moodDiaryRepository.findDiaryDatesByMemberId(memberId, range.from(), range.to()));
        return new RecordDates(doseDates, symptomDates, sleepDates, diaryDates);
    }

    /**
     * 구간 안의 기록한 날 (종류 무관)
     */
    public Set<LocalDate> readAll(Long memberId, LogicalDateRange range) {
        return read(memberId, range).all();
    }

    /**
     * 날짜와 상관없이 기록이 하나라도 있는지
     */
    public boolean hasAnyRecord(Long memberId) {
        return medicationRecordRepository.existsByMedicationSchedule_Member_MemberId(memberId)
                || sideEffectRecordRepository.existsByMember_MemberId(memberId)
                || sleepRecordRepository.existsByMember_MemberId(memberId)
                || moodDiaryRepository.existsByMember_MemberId(memberId);
    }
}

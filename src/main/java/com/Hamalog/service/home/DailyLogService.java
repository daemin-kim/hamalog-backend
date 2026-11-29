package com.Hamalog.service.home;

import com.Hamalog.domain.activity.LogicalDateRange;
import com.Hamalog.domain.medication.DosePolicy;
import com.Hamalog.domain.sideEffect.SideEffectRecord;
import com.Hamalog.domain.sideEffect.SideEffectSideEffectRecord;
import com.Hamalog.dto.home.response.DailyLogResponse;
import com.Hamalog.dto.home.response.DailyLogResponse.DiaryLog;
import com.Hamalog.dto.home.response.DailyLogResponse.SymptomLog;
import com.Hamalog.dto.sideEffect.response.SideEffectRecordResponse.SideEffectDetailResponse;
import com.Hamalog.dto.sleep.response.SleepRecordResponse;
import com.Hamalog.repository.diary.MoodDiaryRepository;
import com.Hamalog.repository.sideEffect.SideEffectSideEffectRecordRepository;
import com.Hamalog.repository.sleep.SleepRecordRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 하루 로그 서비스 (G21)
 *
 * 홈 [하루 로그] 탭이 증상·수면·마음 일기 API 를 따로 부르지 않도록 그날 기록을 한 번에 모은다.
 * 조회 수: 증상(기록·항목·증상 fetch join) 1 + 수면 1 + 일기 1.
 */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
@Slf4j
public class DailyLogService {

    private static final Comparator<SideEffectSideEffectRecord> ITEM_ORDER = Comparator
            .comparing(SideEffectSideEffectRecord::getDegree, Comparator.reverseOrder())
            .thenComparing(SideEffectSideEffectRecord::getSideEffectId);

    private final SideEffectSideEffectRecordRepository sideEffectSideEffectRecordRepository;
    private final SleepRecordRepository sleepRecordRepository;
    private final MoodDiaryRepository moodDiaryRepository;
    private final Clock clock;

    /**
     * 하루 로그 조회
     *
     * @param memberId 인증된 회원 ID
     * @param date     논리적 날짜 (null 이면 오늘. 새벽 04:00 전에는 전날)
     */
    public DailyLogResponse getDailyLog(Long memberId, LocalDate date) {
        LocalDate targetDate = date != null ? date : DosePolicy.logicalDateOf(LocalDateTime.now(clock));
        LogicalDateRange day = LogicalDateRange.single(targetDate);
        log.debug("하루 로그 조회 - memberId: {}, date: {}", memberId, targetDate);

        List<SymptomLog> symptoms = groupByRecord(sideEffectSideEffectRecordRepository
                .findWithRecordByMemberIdAndCreatedAtRange(memberId, day.startAt(), day.endBefore()));
        SleepRecordResponse sleep = sleepRecordRepository.findByMember_MemberIdAndRecordDate(memberId, targetDate)
                .map(SleepRecordResponse::from)
                .orElse(null);
        DiaryLog diary = moodDiaryRepository.findByMember_MemberIdAndDiaryDate(memberId, targetDate)
                .map(DiaryLog::from)
                .orElse(null);

        return new DailyLogResponse(targetDate, symptoms, sleep, diary);
    }

    /**
     * 증상 항목을 기록별로 묶는다 (기록 시각 → 기록 ID 순, 항목은 심각도 높은 순 → 증상 ID 순)
     */
    static List<SymptomLog> groupByRecord(List<SideEffectSideEffectRecord> items) {
        Map<Long, List<SideEffectSideEffectRecord>> byRecordId = new LinkedHashMap<>();
        items.stream()
                .sorted(Comparator
                        .comparing((SideEffectSideEffectRecord item) -> item.getSideEffectRecord().getCreatedAt())
                        .thenComparing(SideEffectSideEffectRecord::getSideEffectRecordId))
                .forEach(item -> byRecordId.computeIfAbsent(item.getSideEffectRecordId(), id -> new ArrayList<>())
                        .add(item));

        return byRecordId.values().stream()
                .map(recordItems -> {
                    SideEffectRecord record = recordItems.get(0).getSideEffectRecord();
                    return new SymptomLog(
                            record.getSideEffectRecordId(),
                            record.getCreatedAt(),
                            recordItems.stream()
                                    .sorted(ITEM_ORDER)
                                    .map(SideEffectDetailResponse::from)
                                    .toList());
                })
                .toList();
    }
}

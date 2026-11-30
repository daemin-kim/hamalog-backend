package com.Hamalog.service.sleep;

import com.Hamalog.domain.medication.DosePolicy;
import com.Hamalog.domain.member.Member;
import com.Hamalog.domain.sleep.SleepRecord;
import com.Hamalog.dto.sleep.request.SleepRecordCreateRequest;
import com.Hamalog.dto.sleep.request.SleepRecordUpdateRequest;
import com.Hamalog.dto.sleep.response.SleepRecordResponse;
import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.DataIntegrityViolations;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.exception.member.MemberNotFoundException;
import com.Hamalog.exception.validation.InvalidInputException;
import com.Hamalog.repository.member.MemberRepository;
import com.Hamalog.repository.sleep.SleepRecordRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 수면 기록 서비스
 *
 * 회원·기상 날짜당 1건만 저장합니다 (UX 결정 D14). 같은 날짜가 이미 있으면 409 를 내고,
 * 앱은 "덮어쓸까요?" 확인 후 PUT 으로 수정합니다.
 *
 * @see SleepRecord
 * @see com.Hamalog.controller.sleep.SleepRecordController
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
@Slf4j
public class SleepRecordService {

    /** 기간 조회 최대 일수 */
    public static final int MAX_QUERY_DAYS = 366;

    private final SleepRecordRepository sleepRecordRepository;
    private final MemberRepository memberRepository;
    private final Clock clock;

    /**
     * 수면 기록 생성
     *
     * @throws CustomException INVALID_SLEEP_PERIOD(400), SLEEP_RECORD_ALREADY_EXISTS(409)
     */
    @Transactional(rollbackFor = {Exception.class})
    public SleepRecordResponse createSleepRecord(Long memberId, SleepRecordCreateRequest request) {
        validatePeriod(request.sleepAt(), request.wakeAt());
        validateNotFutureRecordDate(request.wakeAt());

        LocalDate recordDate = SleepRecord.recordDateOf(request.wakeAt());
        if (sleepRecordRepository.existsByMember_MemberIdAndRecordDate(memberId, recordDate)) {
            throw new CustomException(ErrorCode.SLEEP_RECORD_ALREADY_EXISTS);
        }

        Member member = memberRepository.findById(memberId)
                .orElseThrow(MemberNotFoundException::new);

        SleepRecord saved = saveAndFlush(new SleepRecord(member, request.sleepAt(), request.wakeAt(), request.refreshed()));
        log.info("수면 기록 생성 - memberId: {}, sleepRecordId: {}, recordDate: {}",
                memberId, saved.getSleepRecordId(), recordDate);
        return SleepRecordResponse.from(saved);
    }

    /**
     * 날짜별 수면 기록 조회
     *
     * @throws CustomException SLEEP_RECORD_NOT_FOUND(404) - 그 날 기록이 없음
     */
    public SleepRecordResponse getSleepRecordByDate(Long memberId, LocalDate recordDate) {
        return sleepRecordRepository.findByMember_MemberIdAndRecordDate(memberId, recordDate)
                .map(SleepRecordResponse::from)
                .orElseThrow(() -> new CustomException(ErrorCode.SLEEP_RECORD_NOT_FOUND));
    }

    /**
     * 기간별 수면 기록 조회 (기록 날짜 오름차순, 양 끝 포함)
     *
     * @throws CustomException INVALID_SLEEP_QUERY_RANGE(400) - from > to 이거나 366일 초과
     */
    public List<SleepRecordResponse> getSleepRecords(Long memberId, LocalDate from, LocalDate to) {
        if (from == null || to == null || from.isAfter(to)
                || ChronoUnit.DAYS.between(from, to) + 1 > MAX_QUERY_DAYS) {
            throw new CustomException(ErrorCode.INVALID_SLEEP_QUERY_RANGE);
        }
        return sleepRecordRepository.findByMember_MemberIdAndRecordDateBetweenOrderByRecordDateAsc(memberId, from, to)
                .stream()
                .map(SleepRecordResponse::from)
                .toList();
    }

    /**
     * 수면 기록 수정 (전체 교체)
     *
     * @throws CustomException SLEEP_RECORD_NOT_FOUND(404), FORBIDDEN(403), INVALID_SLEEP_PERIOD(400),
     *                         SLEEP_RECORD_ALREADY_EXISTS(409) - 바뀐 기상 날짜에 다른 기록이 있음
     */
    @Transactional(rollbackFor = {Exception.class})
    public SleepRecordResponse updateSleepRecord(Long memberId, Long sleepRecordId, SleepRecordUpdateRequest request) {
        SleepRecord sleepRecord = findOwnedSleepRecord(memberId, sleepRecordId);
        validatePeriod(request.sleepAt(), request.wakeAt());
        validateNotFutureRecordDate(request.wakeAt());

        LocalDate newRecordDate = SleepRecord.recordDateOf(request.wakeAt());
        if (!newRecordDate.equals(sleepRecord.getRecordDate())
                && sleepRecordRepository.existsByMember_MemberIdAndRecordDate(memberId, newRecordDate)) {
            throw new CustomException(ErrorCode.SLEEP_RECORD_ALREADY_EXISTS);
        }

        sleepRecord.update(request.sleepAt(), request.wakeAt(), request.refreshed());
        SleepRecord saved = saveAndFlush(sleepRecord);
        log.info("수면 기록 수정 - memberId: {}, sleepRecordId: {}", memberId, sleepRecordId);
        return SleepRecordResponse.from(saved);
    }

    /**
     * 수면 기록 삭제
     *
     * @throws CustomException SLEEP_RECORD_NOT_FOUND(404), FORBIDDEN(403)
     */
    @Transactional(rollbackFor = {Exception.class})
    public void deleteSleepRecord(Long memberId, Long sleepRecordId) {
        SleepRecord sleepRecord = findOwnedSleepRecord(memberId, sleepRecordId);
        sleepRecordRepository.delete(sleepRecord);
        log.info("수면 기록 삭제 - memberId: {}, sleepRecordId: {}", memberId, sleepRecordId);
    }

    // ========== Private Methods ==========

    private SleepRecord findOwnedSleepRecord(Long memberId, Long sleepRecordId) {
        SleepRecord sleepRecord = sleepRecordRepository.findById(sleepRecordId)
                .orElseThrow(() -> new CustomException(ErrorCode.SLEEP_RECORD_NOT_FOUND));
        if (!sleepRecord.isOwnedBy(memberId)) {
            log.warn("다른 회원의 수면 기록 접근 시도 - memberId: {}, sleepRecordId: {}", memberId, sleepRecordId);
            throw new CustomException(ErrorCode.SLEEP_RECORD_NOT_FOUND); // 없거나 남의 것 → 404
        }
        return sleepRecord;
    }

    /**
     * 기록 날짜(기상 시각의 04:00 기준 논리적 날짜)는 오늘까지 - 아직 오지 않은 날은 400 INVALID_INPUT + violations.wakeAt
     * (예전에는 미래 날짜 수면 기록도 저장됐다)
     */
    private void validateNotFutureRecordDate(LocalDateTime wakeAt) {
        LocalDate today = DosePolicy.logicalDateOf(LocalDateTime.now(clock));
        if (wakeAt != null && SleepRecord.recordDateOf(wakeAt).isAfter(today)) {
            throw new InvalidInputException(ErrorCode.INVALID_INPUT,
                    Map.of("wakeAt", "아직 오지 않은 날의 수면은 기록할 수 없어요."));
        }
    }

    private void validatePeriod(LocalDateTime sleepAt, LocalDateTime wakeAt) {
        if (!SleepRecord.isValidPeriod(sleepAt, wakeAt)) {
            throw new CustomException(ErrorCode.INVALID_SLEEP_PERIOD);
        }
    }

    /**
     * 저장 후 즉시 flush - 동시에 같은 날짜로 저장되면(연타·두 기기) 유니크 제약 위반을 SLEEP_RECORD_ALREADY_EXISTS 로 바꾼다.
     * sleep_record 의 유니크 제약은 (member_id, record_date) 하나뿐이다. 그 밖의 무결성 위반은 서버 오류로 그대로 둔다.
     */
    private SleepRecord saveAndFlush(SleepRecord sleepRecord) {
        try {
            return sleepRecordRepository.saveAndFlush(sleepRecord);
        } catch (DataIntegrityViolationException e) {
            if (DataIntegrityViolations.isUniqueViolation(e)) {
                throw new CustomException(ErrorCode.SLEEP_RECORD_ALREADY_EXISTS);
            }
            throw e;
        }
    }
}

package com.Hamalog.service.sideEffect;

import com.Hamalog.domain.activity.LogicalDateRange;
import com.Hamalog.domain.events.DomainEventPublisher;
import com.Hamalog.domain.events.sideEffect.SideEffectRecordCreated;
import com.Hamalog.domain.medication.MedicationSchedule;
import com.Hamalog.domain.member.Member;
import com.Hamalog.domain.sideEffect.SideEffect;
import com.Hamalog.domain.sideEffect.SideEffectRecord;
import com.Hamalog.domain.sideEffect.SideEffectSideEffectRecord;
import com.Hamalog.dto.sideEffect.request.SideEffectRecordRequest;
import com.Hamalog.dto.sideEffect.response.SideEffectRecordListResponse;
import com.Hamalog.dto.sideEffect.response.SideEffectRecordResponse;
import com.Hamalog.dto.sideEffect.response.SideEffectRecordResponse.SideEffectDetailResponse;
import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.exception.member.MemberNotFoundException;
import com.Hamalog.exception.sideEffect.SideEffectNotFoundException;
import com.Hamalog.exception.validation.InvalidInputException;
import com.Hamalog.repository.medication.MedicationScheduleRepository;
import com.Hamalog.repository.member.MemberRepository;
import com.Hamalog.repository.sideEffect.SideEffectRecordRepository;
import com.Hamalog.repository.sideEffect.SideEffectRepository;
import com.Hamalog.repository.sideEffect.SideEffectSideEffectRecordRepository;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 증상(부작용) 기록 서비스
 *
 * 기록 생성·조회·삭제를 담당합니다. 증상 목록은 {@link SideEffectCatalogService},
 * 최근 증상은 {@link RecentSideEffectService} 가 담당합니다.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
@Slf4j
public class SideEffectService {

    /** 한 번에 기록할 수 있는 증상 최대 개수 (DoS 방지) */
    private static final int MAX_ITEMS_PER_RECORD = 50;

    /** 목록 기간 조회 최대 일수 */
    public static final int MAX_LIST_RANGE_DAYS = 366;

    private final SideEffectRepository sideEffectRepository;
    private final SideEffectRecordRepository sideEffectRecordRepository;
    private final SideEffectSideEffectRecordRepository sideEffectSideEffectRecordRepository;
    private final MemberRepository memberRepository;
    private final MedicationScheduleRepository medicationScheduleRepository;
    private final DomainEventPublisher domainEventPublisher;

    /**
     * 증상 기록 생성
     *
     * 기록 시각은 서버 저장 시각입니다. 시스템 증상과 본인의 사용자 정의 증상만 기록할 수 있습니다.
     *
     * @param memberId 토큰의 회원 ID
     * @param request  증상·심각도 목록
     * @return 생성된 기록
     * @throws SideEffectNotFoundException 없는 증상이거나 다른 회원의 사용자 정의 증상인 경우
     * @throws InvalidInputException 목록이 비었거나, 같은 증상이 중복되거나, 심각도가 1-3 밖인 경우
     */
    @Transactional(rollbackFor = {Exception.class})
    public SideEffectRecordResponse createSideEffectRecord(Long memberId, SideEffectRecordRequest request) {
        validateSideEffectRecordRequest(request);

        Member member = memberRepository.findById(memberId)
                .orElseThrow(MemberNotFoundException::new);

        // 증상 일괄 조회 + 접근 가능 여부 검증 (다른 회원의 my 증상은 없는 것으로 취급)
        List<Long> sideEffectIds = request.sideEffects().stream()
                .map(SideEffectRecordRequest.SideEffectItem::sideEffectId)
                .toList();
        Map<Long, SideEffect> sideEffectMap = sideEffectRepository.findAllById(sideEffectIds).stream()
                .filter(sideEffect -> sideEffect.isAccessibleBy(memberId))
                .collect(Collectors.toMap(SideEffect::getSideEffectId, Function.identity()));
        if (sideEffectMap.size() != sideEffectIds.size()) {
            log.warn("기록할 수 없는 증상 ID 포함 - memberId: {}, requested: {}, found: {}",
                    memberId, sideEffectIds, sideEffectMap.keySet());
            throw new SideEffectNotFoundException();
        }

        LocalDateTime createdAt = LocalDateTime.now();
        MedicationSchedule linkedSchedule = findOwnedSchedule(request.linkedMedicationScheduleId(), memberId);

        SideEffectRecord savedRecord = sideEffectRecordRepository.save(SideEffectRecord.builder()
                .member(member)
                .linkedMedicationSchedule(linkedSchedule)
                .createdAt(createdAt)
                .build());

        List<SideEffectDetailResponse> details = new ArrayList<>();
        List<SideEffectRecordCreated.SideEffectItem> eventItems = new ArrayList<>();
        for (SideEffectRecordRequest.SideEffectItem item : request.sideEffects()) {
            SideEffect sideEffect = sideEffectMap.get(item.sideEffectId());
            sideEffectSideEffectRecordRepository.save(SideEffectSideEffectRecord.builder()
                    .sideEffectRecordId(savedRecord.getSideEffectRecordId())
                    .sideEffectId(sideEffect.getSideEffectId())
                    .sideEffectRecord(savedRecord)
                    .sideEffect(sideEffect)
                    .degree(item.degree())
                    .build());
            details.add(SideEffectDetailResponse.of(sideEffect, item.degree()));
            eventItems.add(new SideEffectRecordCreated.SideEffectItem(
                    sideEffect.getSideEffectId(), sideEffect.getName(), item.degree()));
        }

        domainEventPublisher.publish(new SideEffectRecordCreated(
                savedRecord.getSideEffectRecordId(),
                member.getMemberId(),
                member.getLoginId(),
                linkedSchedule != null ? linkedSchedule.getMedicationScheduleId() : null,
                createdAt,
                eventItems
        ));
        log.debug("Published SideEffectRecordCreated event for record ID: {}", savedRecord.getSideEffectRecordId());

        return SideEffectRecordResponse.of(savedRecord, details);
    }

    public boolean isOwner(Long memberId, String loginId) {
        if (memberId == null || loginId == null) {
            return false;
        }
        return memberRepository.findById(memberId)
                .map(member -> member.getLoginId().equals(loginId))
                .orElse(false);
    }

    /**
     * 부작용 기록 목록 조회 (페이징)
     */
    public SideEffectRecordListResponse getSideEffectRecords(Long memberId, int page, int size) {
        return getSideEffectRecords(memberId, page, size, null);
    }

    /**
     * 부작용 기록 목록 조회 (페이징, 최신순, 기간 선택)
     *
     * @param range 논리적 날짜 구간 (04:00 기준). null 이면 전체
     */
    public SideEffectRecordListResponse getSideEffectRecords(Long memberId, int page, int size, LogicalDateRange range) {
        log.info("부작용 기록 목록 조회 - memberId: {}, page: {}, size: {}, range: {}", memberId, page, size, range);

        if (!memberRepository.existsById(memberId)) {
            throw new MemberNotFoundException();
        }

        if (size > 100) {
            size = 100;
        }

        Pageable pageable = PageRequest.of(page, size);
        Page<SideEffectRecord> recordPage = range == null
                ? sideEffectRecordRepository.findByMember_MemberIdOrderByCreatedAtDesc(memberId, pageable)
                : sideEffectRecordRepository.findByMemberIdAndCreatedAtRange(
                        memberId, range.startAt(), range.endBefore(), pageable);

        // 페이지의 증상 항목을 한 번에 조회 (기록마다 조회하지 않음)
        Map<Long, List<SideEffectDetailResponse>> detailsByRecordId = findDetailsByRecordIds(
                recordPage.getContent().stream().map(SideEffectRecord::getSideEffectRecordId).toList());
        List<SideEffectRecordResponse> records = recordPage.getContent().stream()
                .map(record -> SideEffectRecordResponse.of(
                        record, detailsByRecordId.getOrDefault(record.getSideEffectRecordId(), List.of())))
                .collect(Collectors.toList());

        return new SideEffectRecordListResponse(
                records,
                recordPage.getTotalElements(),
                recordPage.getNumber(),
                recordPage.getSize(),
                recordPage.hasNext(),
                recordPage.hasPrevious()
        );
    }

    /**
     * 부작용 기록 상세 조회
     */
    public SideEffectRecordResponse getSideEffectRecord(Long recordId) {
        log.info("부작용 기록 상세 조회 - recordId: {}", recordId);

        SideEffectRecord record = sideEffectRecordRepository.findByIdWithMember(recordId)
                .orElseThrow(SideEffectNotFoundException::new);

        return toSideEffectRecordResponse(record);
    }

    /**
     * 부작용 기록 삭제
     */
    @Transactional(rollbackFor = {Exception.class})
    public void deleteSideEffectRecord(Long recordId, Long memberId) {
        log.info("부작용 기록 삭제 - recordId: {}, memberId: {}", recordId, memberId);

        if (!sideEffectRecordRepository.existsByIdAndMemberId(recordId, memberId)) {
            throw new SideEffectNotFoundException();
        }

        // 연관된 SideEffectSideEffectRecord 먼저 삭제
        sideEffectSideEffectRecordRepository.deleteBySideEffectRecordId(recordId);

        // SideEffectRecord 삭제
        sideEffectRecordRepository.deleteById(recordId);

        log.info("부작용 기록 삭제 완료 - recordId: {}", recordId);
    }

    /**
     * 목록 조회 기간 해석 - date(하루) 또는 from·to(기간, 최대 {@value #MAX_LIST_RANGE_DAYS}일), 아무것도 없으면 null(전체)
     *
     * @throws CustomException INVALID_QUERY_RANGE(400) - date 와 from·to 를 함께 보냄, from·to 중 하나만 보냄,
     *                         from > to, 최대 일수 초과
     */
    public static LogicalDateRange listRangeOf(LocalDate date, LocalDate from, LocalDate to) {
        if (date != null) {
            if (from != null || to != null) {
                throw new CustomException(ErrorCode.INVALID_QUERY_RANGE);
            }
            return LogicalDateRange.single(date);
        }
        if (from == null && to == null) {
            return null;
        }
        if (from == null || to == null || from.isAfter(to)
                || ChronoUnit.DAYS.between(from, to) + 1 > MAX_LIST_RANGE_DAYS) {
            throw new CustomException(ErrorCode.INVALID_QUERY_RANGE);
        }
        return LogicalDateRange.of(from, to);
    }

    private Map<Long, List<SideEffectDetailResponse>> findDetailsByRecordIds(List<Long> recordIds) {
        if (recordIds.isEmpty()) {
            return Map.of();
        }
        return sideEffectSideEffectRecordRepository.findByRecordIdsWithSideEffect(recordIds).stream()
                .collect(Collectors.groupingBy(
                        SideEffectSideEffectRecord::getSideEffectRecordId,
                        Collectors.mapping(SideEffectDetailResponse::from, Collectors.toList())));
    }

    private SideEffectRecordResponse toSideEffectRecordResponse(SideEffectRecord record) {
        List<SideEffectDetailResponse> details = sideEffectSideEffectRecordRepository
                .findBySideEffectRecordIdWithSideEffect(record.getSideEffectRecordId())
                .stream()
                .map(SideEffectDetailResponse::from)
                .collect(Collectors.toList());

        return SideEffectRecordResponse.of(record, details);
    }

    /**
     * 연계할 복약 스케줄 조회 (본인 스케줄이 아니면 연계하지 않음)
     */
    private MedicationSchedule findOwnedSchedule(Long scheduleId, Long memberId) {
        if (scheduleId == null) {
            return null;
        }
        MedicationSchedule schedule = medicationScheduleRepository.findById(scheduleId).orElse(null);
        if (schedule != null && !schedule.getMember().getMemberId().equals(memberId)) {
            log.warn("LinkedMedicationSchedule does not belong to member: scheduleId={}, memberId={}",
                    scheduleId, memberId);
            return null;
        }
        return schedule;
    }

    // ========== Private Validation Methods ==========

    /**
     * 증상 기록 요청 검증 (목록 크기·중복·심각도 범위)
     */
    private void validateSideEffectRecordRequest(SideEffectRecordRequest request) {
        if (request == null) {
            throw new InvalidInputException(ErrorCode.BAD_REQUEST);
        }

        if (request.sideEffects() == null || request.sideEffects().isEmpty()) {
            throw new InvalidInputException(ErrorCode.EMPTY_SIDE_EFFECT_LIST);
        }

        if (request.sideEffects().size() > MAX_ITEMS_PER_RECORD) {
            log.warn("Side effect list size {} exceeds maximum allowed ({})",
                    request.sideEffects().size(), MAX_ITEMS_PER_RECORD);
            throw new InvalidInputException(ErrorCode.INVALID_INPUT);
        }

        Set<Long> seenIds = new HashSet<>();
        for (SideEffectRecordRequest.SideEffectItem item : request.sideEffects()) {
            if (item == null || item.sideEffectId() == null) {
                throw new InvalidInputException(ErrorCode.INVALID_INPUT);
            }
            if (!SideEffectSideEffectRecord.isValidDegree(item.degree())) {
                log.warn("Invalid side effect degree: {}", item.degree());
                throw new InvalidInputException(ErrorCode.INVALID_SIDE_EFFECT_DEGREE);
            }
            if (!seenIds.add(item.sideEffectId())) {
                throw new InvalidInputException(ErrorCode.DUPLICATE_SIDE_EFFECT_IN_RECORD);
            }
        }
    }
}

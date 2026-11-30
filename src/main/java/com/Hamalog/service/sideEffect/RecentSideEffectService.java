package com.Hamalog.service.sideEffect;

import com.Hamalog.domain.medication.DosePolicy;
import com.Hamalog.domain.sideEffect.SideEffect;
import com.Hamalog.domain.sideEffect.SideEffectRecentHide;
import com.Hamalog.dto.sideEffect.projection.SideEffectUsageProjection;
import com.Hamalog.dto.sideEffect.response.RecentSideEffectResponse;
import com.Hamalog.exception.DataIntegrityViolations;
import com.Hamalog.exception.sideEffect.SideEffectNotFoundException;
import com.Hamalog.repository.member.MemberRepository;
import com.Hamalog.repository.sideEffect.SideEffectRecentHideRepository;
import com.Hamalog.repository.sideEffect.SideEffectRepository;
import com.Hamalog.repository.sideEffect.SideEffectSideEffectRecordRepository;
import com.Hamalog.service.common.TransactionRunner;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * "최근 & MY" 증상 서비스
 *
 * 최근 증상 = 오늘(04:00 기준 논리적 날짜) 포함 최근 14일 안에 기록한 증상 + 그 기간에 직접 추가한 사용자 정의 증상.
 * 사용자가 숨긴 증상은 숨긴 뒤 다시 기록하기 전까지 빠집니다 (기록 자체는 유지).
 *
 * 예전에는 Redis 리스트(이름 5개)로 캐시했지만, 14일 기준·숨김·회원별 증상까지 맞추려면
 * 무효화 지점이 많아져 제거했습니다. 회원 1명의 14일치 기록 집계라 DB 조회로 충분합니다.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
@Slf4j
public class RecentSideEffectService {

    /** 최근 목록 기간 (오늘 포함 일수) */
    public static final int RECENT_WINDOW_DAYS = 14;

    private final SideEffectRepository sideEffectRepository;
    private final SideEffectSideEffectRecordRepository sideEffectSideEffectRecordRepository;
    private final SideEffectRecentHideRepository sideEffectRecentHideRepository;
    private final MemberRepository memberRepository;
    private final TransactionRunner transactionRunner;
    private final Clock clock;

    /**
     * 최근 & MY 증상 목록 (마지막 사용 시각 최신순)
     *
     * @param memberId 토큰의 회원 ID
     */
    public List<RecentSideEffectResponse> getRecentSideEffects(Long memberId) {
        LocalDateTime since = recentWindowStart(DosePolicy.logicalDateOf(LocalDateTime.now(clock)));

        // 1. 증상별 마지막 사용 시각 = max(마지막 기록 시각, 사용자 정의 증상 추가 시각)
        Map<Long, LocalDateTime> lastUsedAtById = new HashMap<>();
        for (SideEffectUsageProjection usage : sideEffectSideEffectRecordRepository.findLastUsedSince(memberId, since)) {
            lastUsedAtById.merge(usage.sideEffectId(), usage.lastUsedAt(), RecentSideEffectService::later);
        }
        for (SideEffect custom : sideEffectRepository.findByMember_MemberIdAndCreatedAtGreaterThanEqual(memberId, since)) {
            lastUsedAtById.merge(custom.getSideEffectId(), custom.getCreatedAt(), RecentSideEffectService::later);
        }
        if (lastUsedAtById.isEmpty()) {
            return List.of();
        }

        // 2. 숨긴 뒤 다시 쓰지 않은 증상 제외
        for (SideEffectRecentHide hide : sideEffectRecentHideRepository.findByMember_MemberId(memberId)) {
            Long sideEffectId = hide.getSideEffect().getSideEffectId();
            LocalDateTime lastUsedAt = lastUsedAtById.get(sideEffectId);
            if (lastUsedAt != null && !hide.isUsedAfterHidden(lastUsedAt)) {
                lastUsedAtById.remove(sideEffectId);
            }
        }

        // 3. 증상 정보 조회 후 최신순 정렬
        Map<Long, SideEffect> sideEffectById = sideEffectRepository.findAllById(lastUsedAtById.keySet()).stream()
                .filter(sideEffect -> sideEffect.isAccessibleBy(memberId))
                .collect(Collectors.toMap(SideEffect::getSideEffectId, Function.identity()));

        return lastUsedAtById.entrySet().stream()
                .filter(entry -> sideEffectById.containsKey(entry.getKey()))
                .sorted(Map.Entry.<Long, LocalDateTime>comparingByValue(Comparator.reverseOrder())
                        .thenComparing(entry -> sideEffectById.get(entry.getKey()).getSortOrder())
                        .thenComparing(Map.Entry::getKey))
                .map(entry -> RecentSideEffectResponse.of(sideEffectById.get(entry.getKey()), entry.getValue()))
                .toList();
    }

    /**
     * 최근 목록에서 숨기기 (기록은 유지). 이미 숨긴 증상이면 숨긴 시각만 갱신한다 (upsert).
     *
     * <p>같은 증상을 거의 동시에 두 번 숨기면(연타·두 기기) 둘 다 "없음" 을 보고 만들다 한쪽이 유니크 위반(409)이 됐다.
     * 갱신 → (없으면) 생성 → (동시에 먼저 생겼으면) 다시 갱신을 각자 새 트랜잭션에서 한다.
     *
     * @param memberId     토큰의 회원 ID
     * @param sideEffectId 숨길 증상 ID
     * @throws SideEffectNotFoundException 증상이 없거나 다른 회원의 사용자 정의 증상인 경우
     */
    @Transactional(propagation = Propagation.SUPPORTS)
    public void hideFromRecent(Long memberId, Long sideEffectId) {
        boolean accessible = transactionRunner.read(() -> sideEffectRepository.findById(sideEffectId)
                .filter(found -> found.isAccessibleBy(memberId))
                .isPresent());
        if (!accessible) {
            throw new SideEffectNotFoundException();
        }

        LocalDateTime now = LocalDateTime.now(clock);
        if (!updateHiddenAt(memberId, sideEffectId, now)) {
            try {
                transactionRunner.write(() -> sideEffectRecentHideRepository.saveAndFlush(new SideEffectRecentHide(
                        memberRepository.getReferenceById(memberId), sideEffectRepository.getReferenceById(sideEffectId), now)));
            } catch (DataIntegrityViolationException e) {
                if (transactionRunner.inOuterTransaction() || !DataIntegrityViolations.isUniqueViolation(e)) {
                    throw e;
                }
                // 동시에 다른 요청이 먼저 숨김 행을 만들었다 → 그 행의 시각을 갱신
                updateHiddenAt(memberId, sideEffectId, now);
            }
        }

        log.info("최근 증상 숨김 - memberId: {}, sideEffectId: {}", memberId, sideEffectId);
    }

    /** 숨김 행이 있으면 숨긴 시각을 갱신하고 true */
    private boolean updateHiddenAt(Long memberId, Long sideEffectId, LocalDateTime hiddenAt) {
        return transactionRunner.write(() ->
                sideEffectRecentHideRepository.updateHiddenAt(memberId, sideEffectId, hiddenAt)) > 0;
    }

    /**
     * 최근 목록 시작 시각 = 오늘(논리적 날짜) 포함 14일 전 날의 04:00 (앱의 하루 경계, D39).
     * 예전에는 달력 날짜 자정이라 00~04시에 보면 하루가 더 들어가거나, 13일 전 새벽 기록이 빠졌다.
     */
    static LocalDateTime recentWindowStart(LocalDate today) {
        return today.minusDays(RECENT_WINDOW_DAYS - 1L).atTime(DosePolicy.DAY_START);
    }

    private static LocalDateTime later(LocalDateTime a, LocalDateTime b) {
        return a.isAfter(b) ? a : b;
    }
}

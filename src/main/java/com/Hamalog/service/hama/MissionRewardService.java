package com.Hamalog.service.hama;

import com.Hamalog.domain.hama.CoinLedger;
import com.Hamalog.domain.hama.MemberWallet;
import com.Hamalog.domain.hama.MissionCode;
import com.Hamalog.domain.hama.MissionCompletion;
import com.Hamalog.domain.hama.MissionDefinition;
import com.Hamalog.domain.hama.MissionPolicy;
import com.Hamalog.domain.medication.MedicationDose;
import com.Hamalog.dto.hama.response.AttendanceResponse;
import com.Hamalog.dto.hama.response.MissionRewardResponse;
import com.Hamalog.repository.hama.MissionCompletionRepository;
import com.Hamalog.repository.hama.MissionDefinitionRepository;
import com.Hamalog.service.medication.MedicationDoseReader;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 미션 보상 지급 서비스
 *
 * 보상은 서버가 자동 지급하고(G-4), 기록을 저장한 트랜잭션 안에서 함께 커밋·롤백된다.
 * - 오늘 기간(04:00 기준 논리적 날짜)만 지급한다. 지난 날짜 소급 기록은 지급하지 않는다.
 * - 미션마다 회원·기간당 1번 (mission_completion UNIQUE). 이미 지급했으면 조용히 건너뛴다 → 기록 요청은 실패하지 않는다.
 * - 기록을 지워도 회수하지 않고, 다시 채워도 재지급하지 않는다 (D25).
 * - 하루 상한 20코인 ({@link MissionPolicy#DAILY_COIN_CAP}).
 *
 * 순서: 지갑 잠금 → 오늘 달성 기록 확인 → 조건 판정 → 지급. 잠금 뒤에 확인하므로 동시 요청도 한 번만 지급된다.
 */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
@Slf4j
public class MissionRewardService {

    private final MissionDefinitionRepository missionDefinitionRepository;
    private final MissionCompletionRepository missionCompletionRepository;
    private final HamaWalletService hamaWalletService;
    private final MedicationDoseReader medicationDoseReader;
    private final Clock clock;

    /**
     * 출석 (멱등: 오늘 이미 출석했으면 awarded=false)
     */
    @Transactional(rollbackFor = {Exception.class}, isolation = Isolation.READ_COMMITTED)
    public AttendanceResponse attend(Long memberId) {
        LocalDateTime now = LocalDateTime.now(clock);
        List<MissionRewardResponse> rewards = grant(memberId, MissionCode.ATTENDANCE, MissionPolicy.periodOf(now), now,
                () -> true).map(List::of).orElse(List.of());
        return AttendanceResponse.of(rewards, hamaWalletService.getBalance(memberId));
    }

    /**
     * 복용 회차 기록 후: 오늘 예정 회차가 모두 기록(TAKEN·TAKEN_LATE·SKIPPED)됐으면 '오늘 약 기록' 지급
     *
     * @param doseDate 기록한 회차의 논리적 날짜 (오늘이 아니면 지급 없음)
     * @return 이번에 지급된 보상 (없으면 빈 목록)
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public List<MissionRewardResponse> rewardDoseRecorded(Long memberId, LocalDate doseDate) {
        LocalDateTime now = LocalDateTime.now(clock);
        LocalDate today = MissionPolicy.periodOf(now);
        if (!today.equals(doseDate)) {
            return List.of();
        }
        return grant(memberId, MissionCode.DOSE_ALL_RECORDED, today, now,
                () -> allDosesRecorded(memberId, today, now)).map(List::of).orElse(List.of());
    }

    /**
     * 마음 일기 작성 후: 오늘 날짜 일기면 '기분 기록' 지급
     *
     * @param diaryDate 일기 날짜 (오늘 논리적 날짜가 아니면 지급 없음)
     * @return 이번에 지급된 보상 (없으면 빈 목록)
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public List<MissionRewardResponse> rewardMoodRecorded(Long memberId, LocalDate diaryDate) {
        LocalDateTime now = LocalDateTime.now(clock);
        LocalDate today = MissionPolicy.periodOf(now);
        if (!today.equals(diaryDate)) {
            return List.of();
        }
        return grant(memberId, MissionCode.MOOD_RECORDED, today, now, () -> true)
                .map(List::of).orElse(List.of());
    }

    /**
     * 오늘 예정된 회차가 1개 이상이고 모두 기록됐는지 (먹었어요·안 먹었어요 모두 기록으로 침, G-1).
     * 기록하지 않은 등록 전 회차(BEFORE_REGISTRATION, D44)는 기록해야 할 회차가 아니다.
     */
    boolean allDosesRecorded(Long memberId, LocalDate today, LocalDateTime now) {
        List<MedicationDose> doses = medicationDoseReader.readDoses(memberId, today, today, now).stream()
                .filter(dose -> !dose.isBeforeRegistration())
                .toList();
        return !doses.isEmpty() && doses.stream().allMatch(dose -> dose.record() != null);
    }

    // ========== Private Methods ==========

    private Optional<MissionRewardResponse> grant(
            Long memberId, MissionCode code, LocalDate period, LocalDateTime now, BooleanSupplier condition) {
        Optional<MissionDefinition> definition = missionDefinitionRepository.findById(code.name())
                .filter(MissionDefinition::isActive);
        if (definition.isEmpty()) {
            return Optional.empty();
        }

        MemberWallet wallet = hamaWalletService.lockWallet(memberId);
        String periodKey = MissionPolicy.periodKey(period);
        List<MissionCompletion> completions = missionCompletionRepository.findByMemberIdAndPeriodKey(memberId, periodKey);
        if (completions.stream().anyMatch(completion -> completion.getMissionCode() == code)) {
            return Optional.empty(); // 이미 지급 - 재지급 없음
        }
        if (!condition.getAsBoolean()) {
            return Optional.empty();
        }

        int earned = completions.stream().mapToInt(MissionCompletion::getCoins).sum();
        int coins = MissionPolicy.coinsToGrant(definition.get().getReward(), earned);
        MissionCompletion completion = missionCompletionRepository.save(
                new MissionCompletion(memberId, code, periodKey, coins, now));

        if (coins == 0) {
            log.info("미션 달성 (하루 상한으로 0코인) - memberId: {}, mission: {}, period: {}", memberId, code, periodKey);
            return Optional.empty();
        }

        CoinLedger ledger = hamaWalletService.creditMission(wallet, coins, definition.get().getTitle(),
                completion.getMissionCompletionId(), code.ledgerKey(periodKey), now);
        completion.linkLedger(ledger.getCoinLedgerId());
        log.info("미션 보상 지급 - memberId: {}, mission: {}, period: {}, coins: {}", memberId, code, periodKey, coins);
        return Optional.of(MissionRewardResponse.of(code, ledger));
    }
}

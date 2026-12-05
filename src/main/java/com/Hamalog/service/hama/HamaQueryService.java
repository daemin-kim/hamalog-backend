package com.Hamalog.service.hama;

import com.Hamalog.domain.hama.AvatarCatalog;
import com.Hamalog.domain.hama.AvatarItem;
import com.Hamalog.domain.hama.AvatarSlot;
import com.Hamalog.domain.hama.CoinLedger;
import com.Hamalog.domain.hama.MemberWallet;
import com.Hamalog.domain.hama.MissionCode;
import com.Hamalog.domain.hama.MissionCompletion;
import com.Hamalog.domain.hama.MissionDefinition;
import com.Hamalog.domain.hama.MissionPolicy;
import com.Hamalog.dto.hama.response.AvatarItemResponse;
import com.Hamalog.dto.hama.response.CoinHistoryResponse;
import com.Hamalog.dto.hama.response.CoinLedgerResponse;
import com.Hamalog.dto.hama.response.EquippedItemResponse;
import com.Hamalog.dto.hama.response.HamaResponse;
import com.Hamalog.dto.hama.response.MissionStatusResponse;
import com.Hamalog.repository.hama.CoinLedgerRepository;
import com.Hamalog.repository.hama.MemberWalletRepository;
import com.Hamalog.repository.hama.MissionCompletionRepository;
import com.Hamalog.repository.hama.MissionDefinitionRepository;
import com.Hamalog.service.medication.MedicationDoseReader;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 하마씨 조회 서비스 (하마씨 화면 · 코인 내역 · 상점 목록)
 */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class HamaQueryService {

    static final int DEFAULT_COIN_PAGE_SIZE = 30;
    static final int MAX_COIN_PAGE_SIZE = 100;

    private final MemberWalletRepository memberWalletRepository;
    private final CoinLedgerRepository coinLedgerRepository;
    private final MissionDefinitionRepository missionDefinitionRepository;
    private final MissionCompletionRepository missionCompletionRepository;
    private final HamaWalletService hamaWalletService;
    private final AvatarItemReader avatarItemReader;
    private final MedicationDoseReader medicationDoseReader;
    private final Clock clock;

    /**
     * 하마씨 화면 한 번에: 잔액 · 착용 · 오늘의 미션
     *
     * 오늘 예정 복약이 0 이면 '오늘 약 기록' 미션은 숨긴다 (이미 달성했으면 보여 준다).
     */
    public HamaResponse getHama(Long memberId) {
        LocalDateTime now = LocalDateTime.now(clock);
        LocalDate today = MissionPolicy.periodOf(now);

        MemberWallet wallet = memberWalletRepository.findById(memberId).orElse(null);
        Map<MissionCode, MissionCompletion> completed = missionCompletionRepository
                .findByMemberIdAndPeriodKey(memberId, MissionPolicy.periodKey(today)).stream()
                .collect(Collectors.toMap(MissionCompletion::getMissionCode, completion -> completion));
        int earnedToday = completed.values().stream().mapToInt(MissionCompletion::getCoins).sum();

        List<MissionStatusResponse> missions = new ArrayList<>();
        for (MissionDefinition definition : missionDefinitionRepository.findByActiveTrueOrderBySortOrderAsc()) {
            MissionCode code = definition.code();
            if (code == null) {
                continue; // 서버가 판정할 수 없는 미션
            }
            boolean done = completed.containsKey(code);
            if (code == MissionCode.DOSE_ALL_RECORDED && !done && !hasDosesToday(memberId, today, now)) {
                continue;
            }
            missions.add(MissionStatusResponse.of(definition, code, done));
        }

        AvatarCatalog catalog = avatarItemReader.loadCatalog();
        List<CoinLedgerResponse> unseenRewards = hamaWalletService.unseenRewards(wallet, now).stream()
                .map(CoinLedgerResponse::from)
                .toList();
        return new HamaResponse(
                today,
                wallet != null ? wallet.getBalance() : 0,
                earnedToday,
                MissionPolicy.DAILY_COIN_CAP,
                !unseenRewards.isEmpty(),
                unseenRewards,
                EquippedItemResponse.mapOf(avatarItemReader.equipped(memberId, catalog)),
                missions
        );
    }

    /**
     * 코인 내역 (최신순, 커서 페이지)
     *
     * @param cursor 이전 페이지의 nextCursor (첫 페이지는 null)
     * @param size   페이지 크기 (기본 30, 최대 100)
     */
    public CoinHistoryResponse getCoinHistory(Long memberId, Long cursor, Integer size) {
        int pageSize = size == null || size < 1 ? DEFAULT_COIN_PAGE_SIZE : Math.min(size, MAX_COIN_PAGE_SIZE);
        PageRequest page = PageRequest.of(0, pageSize + 1);

        List<CoinLedger> ledgers = cursor == null
                ? coinLedgerRepository.findByMemberIdOrderByCoinLedgerIdDesc(memberId, page)
                : coinLedgerRepository.findByMemberIdAndCoinLedgerIdLessThanOrderByCoinLedgerIdDesc(memberId, cursor, page);

        boolean hasNext = ledgers.size() > pageSize;
        List<CoinLedgerResponse> items = ledgers.stream()
                .limit(pageSize)
                .map(CoinLedgerResponse::from)
                .toList();
        Long nextCursor = hasNext ? items.get(items.size() - 1).id() : null;

        return new CoinHistoryResponse(hamaWalletService.getBalance(memberId), items, nextCursor, hasNext);
    }

    /**
     * 상점 아이템 목록 (보유·착용 여부 포함)
     *
     * @param slot 슬롯 필터 (null 이면 전체, 슬롯 탭 순 → 슬롯 안 순서)
     */
    public List<AvatarItemResponse> getItems(Long memberId, AvatarSlot slot) {
        AvatarCatalog catalog = avatarItemReader.loadCatalog();
        Set<Long> owned = avatarItemReader.ownedItemIds(memberId, catalog);
        Set<Long> equipped = avatarItemReader.equipped(memberId, catalog).values().stream()
                .map(AvatarItem::getAvatarItemId)
                .collect(Collectors.toSet());

        return catalog.items().stream()
                .filter(item -> slot == null || item.getSlot() == slot)
                .map(item -> AvatarItemResponse.of(
                        item,
                        owned.contains(item.getAvatarItemId()),
                        equipped.contains(item.getAvatarItemId())))
                .toList();
    }

    private boolean hasDosesToday(Long memberId, LocalDate today, LocalDateTime now) {
        // 기록하지 않은 등록 전 회차(D44)만 있으면 '오늘 약 기록' 미션 대상이 아니다
        return medicationDoseReader.readDoses(memberId, today, today, now).stream()
                .anyMatch(dose -> !dose.isBeforeRegistration());
    }
}

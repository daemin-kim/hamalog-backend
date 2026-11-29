package com.Hamalog.service.hama;

import com.Hamalog.repository.hama.CoinLedgerRepository;
import com.Hamalog.repository.hama.MemberAvatarRepository;
import com.Hamalog.repository.hama.MemberItemRepository;
import com.Hamalog.repository.hama.MemberWalletRepository;
import com.Hamalog.repository.hama.MissionCompletionRepository;
import com.Hamalog.repository.hama.PurchaseRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 회원 탈퇴 시 하마씨 데이터(지갑 · 내역 · 미션 · 아이템 · 착용 · 구매) 삭제
 *
 * 탈퇴 유예(30일)가 끝나 실제로 지울 때 {@code MemberDeletionSchedulerService} 가 호출한다.
 */
@Service
@RequiredArgsConstructor
public class HamaMemberDataService {

    private final MemberAvatarRepository memberAvatarRepository;
    private final MemberItemRepository memberItemRepository;
    private final MissionCompletionRepository missionCompletionRepository;
    private final CoinLedgerRepository coinLedgerRepository;
    private final PurchaseRepository purchaseRepository;
    private final MemberWalletRepository memberWalletRepository;

    /**
     * FK 순서: 착용 → 보유 아이템(구매 참조) → 미션 달성(내역 참조) → 내역 → 구매 → 지갑
     */
    @Transactional(rollbackFor = {Exception.class})
    public void deleteAllByMemberId(Long memberId) {
        memberAvatarRepository.deleteByMemberId(memberId);
        memberItemRepository.deleteByMemberId(memberId);
        missionCompletionRepository.deleteByMemberId(memberId);
        coinLedgerRepository.deleteByMemberId(memberId);
        purchaseRepository.deleteByMemberId(memberId);
        memberWalletRepository.deleteByMemberId(memberId);
    }
}

package com.Hamalog.service.sideEffect;

import com.Hamalog.domain.member.Member;
import com.Hamalog.domain.sideEffect.SideEffect;
import com.Hamalog.dto.sideEffect.request.CustomSideEffectCreateRequest;
import com.Hamalog.dto.sideEffect.response.CustomSideEffectResponse;
import com.Hamalog.dto.sideEffect.response.SideEffectCatalogResponse;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.exception.member.MemberNotFoundException;
import com.Hamalog.exception.validation.InvalidInputException;
import com.Hamalog.repository.member.MemberRepository;
import com.Hamalog.repository.sideEffect.SideEffectRepository;
import com.Hamalog.service.common.TransactionRunner;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 증상 목록(카탈로그)·직접 입력 증상 서비스
 *
 * 증상 선택 화면이 그릴 시스템 증상 목록과 회원별 사용자 정의("my") 증상을 다룹니다.
 *
 * @see SideEffect
 * @see com.Hamalog.controller.sideEffect.SideEffectController
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
@Slf4j
public class SideEffectCatalogService {

    private final SideEffectRepository sideEffectRepository;
    private final MemberRepository memberRepository;
    private final TransactionRunner transactionRunner;

    /**
     * 증상 목록 조회 (시스템 증상 그룹 + 내 사용자 정의 증상)
     *
     * @param memberId 토큰의 회원 ID
     */
    public SideEffectCatalogResponse getCatalog(Long memberId) {
        List<SideEffect> systemSideEffects = sideEffectRepository.findSystemSideEffects();
        List<SideEffect> customSideEffects = sideEffectRepository.findByMember_MemberIdOrderByCreatedAtDesc(memberId);
        return SideEffectCatalogResponse.of(systemSideEffects, customSideEffects);
    }

    /**
     * 직접 입력 증상 추가
     *
     * 이름이 같은(공백·대소문자 무시, 내 증상은 DB 비교 규칙 - 악센트도 무시) 시스템 증상이나 내 증상이 있으면 새로 만들지 않고
     * 그 증상을 돌려줍니다 (created=false). 같은 이름을 거의 동시에 만들어 유니크 제약에 걸려도 409 가 아니라 먼저 만든 증상을
     * 돌려줍니다 - 조회·생성·다시 조회를 각자 짧은 트랜잭션으로 ({@link TransactionRunner#findOrCreate}).
     * 예전에는 "Cafe" 가 있을 때 "Café" 를 만들면 Java 비교로는 다른 이름이라 저장하다 유니크 위반 409 였다 (MySQL ai_ci).
     *
     * @param memberId 토큰의 회원 ID
     * @param request  증상 이름
     * @return 증상 정보 + 새로 만들었는지 여부
     * @throws MemberNotFoundException 회원이 없는 경우
     */
    @Transactional(propagation = Propagation.SUPPORTS)
    public CustomSideEffectResponse createCustomSideEffect(Long memberId, CustomSideEffectCreateRequest request) {
        String name = request.name() == null ? "" : request.name().strip();
        if (name.isEmpty() || !com.Hamalog.validation.TextLength.fits(name, SideEffect.MAX_NAME_LENGTH)) {
            throw new InvalidInputException(ErrorCode.INVALID_INPUT);
        }

        AtomicBoolean created = new AtomicBoolean(false);
        SideEffect sideEffect = transactionRunner.findOrCreate(
                () -> findSameNamedSideEffect(memberId, name),
                () -> {
                    Member member = memberRepository.findById(memberId)
                            .orElseThrow(MemberNotFoundException::new);
                    // 유니크 위반이 이 단계에서 드러나도록 바로 쓴다 (위반이면 findOrCreate 가 다시 읽는다)
                    SideEffect saved = sideEffectRepository.saveAndFlush(SideEffect.custom(member, name));
                    created.set(true);
                    return saved;
                });
        if (created.get()) {
            log.info("사용자 정의 증상 생성 - memberId: {}, sideEffectId: {}", memberId, sideEffect.getSideEffectId());
        } else {
            log.debug("같은 이름의 증상 재사용 - memberId: {}, sideEffectId: {}", memberId, sideEffect.getSideEffectId());
        }
        return CustomSideEffectResponse.of(sideEffect, created.get());
    }

    /**
     * 시스템 증상 → 내 증상 순으로 같은 이름을 찾는다. 내 증상은 DB 비교 규칙(유니크 제약과 같은 기준)으로 먼저 찾고,
     * 없으면 공백·대소문자를 무시한 이름으로 찾는다.
     */
    private Optional<SideEffect> findSameNamedSideEffect(Long memberId, String name) {
        Optional<SideEffect> systemMatch = sideEffectRepository.findSystemSideEffects().stream()
                .filter(sideEffect -> sideEffect.hasSameName(name))
                .findFirst();
        if (systemMatch.isPresent()) {
            return systemMatch;
        }
        Optional<SideEffect> collationMatch = sideEffectRepository.findByMember_MemberIdAndName(memberId, name).stream()
                .findFirst();
        if (collationMatch.isPresent()) {
            return collationMatch;
        }
        return sideEffectRepository.findByMember_MemberIdOrderByCreatedAtDesc(memberId).stream()
                .filter(sideEffect -> sideEffect.hasSameName(name))
                .findFirst();
    }
}

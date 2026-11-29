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
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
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
     * 이름이 같은(공백·대소문자 무시) 시스템 증상이나 내 증상이 있으면 새로 만들지 않고 그 증상을 돌려줍니다.
     *
     * @param memberId 토큰의 회원 ID
     * @param request  증상 이름
     * @return 증상 정보 + 새로 만들었는지 여부
     * @throws MemberNotFoundException 회원이 없는 경우
     */
    @Transactional(rollbackFor = {Exception.class})
    public CustomSideEffectResponse createCustomSideEffect(Long memberId, CustomSideEffectCreateRequest request) {
        String name = request.name() == null ? "" : request.name().strip();
        if (name.isEmpty() || !com.Hamalog.validation.TextLength.fits(name, SideEffect.MAX_NAME_LENGTH)) {
            throw new InvalidInputException(ErrorCode.INVALID_INPUT);
        }

        Optional<SideEffect> existing = findSameNamedSideEffect(memberId, name);
        if (existing.isPresent()) {
            log.debug("같은 이름의 증상 재사용 - memberId: {}, sideEffectId: {}", memberId, existing.get().getSideEffectId());
            return CustomSideEffectResponse.of(existing.get(), false);
        }

        Member member = memberRepository.findById(memberId)
                .orElseThrow(MemberNotFoundException::new);

        SideEffect saved = sideEffectRepository.save(SideEffect.custom(member, name));
        log.info("사용자 정의 증상 생성 - memberId: {}, sideEffectId: {}", memberId, saved.getSideEffectId());
        return CustomSideEffectResponse.of(saved, true);
    }

    /**
     * 시스템 증상 → 내 증상 순으로 같은 이름을 찾는다
     */
    private Optional<SideEffect> findSameNamedSideEffect(Long memberId, String name) {
        Optional<SideEffect> systemMatch = sideEffectRepository.findSystemSideEffects().stream()
                .filter(sideEffect -> sideEffect.hasSameName(name))
                .findFirst();
        if (systemMatch.isPresent()) {
            return systemMatch;
        }
        return sideEffectRepository.findByMember_MemberIdOrderByCreatedAtDesc(memberId).stream()
                .filter(sideEffect -> sideEffect.hasSameName(name))
                .findFirst();
    }
}

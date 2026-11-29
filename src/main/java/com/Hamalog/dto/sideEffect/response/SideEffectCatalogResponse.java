package com.Hamalog.dto.sideEffect.response;

import com.Hamalog.domain.sideEffect.SideEffect;
import com.Hamalog.domain.sideEffect.SideEffectCategory;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.Arrays;
import java.util.List;

@Schema(description = "증상 선택 화면용 증상 목록")
public record SideEffectCatalogResponse(
        @Schema(description = "시스템 증상 그룹 (화면 순서: EMOTION → PHYSICAL → PHYSIOLOGICAL → COGNITIVE)")
        List<SideEffectGroupResponse> groups,

        @Schema(description = "내가 직접 추가한 증상 전체 (최신순). 화면 노출은 최근 & MY 섹션 규칙(/side-effect/recent)을 따른다")
        List<SideEffectItemResponse> customItems
) {
    @Schema(description = "증상 그룹")
    public record SideEffectGroupResponse(
            @Schema(description = "그룹 코드", example = "PHYSICAL")
            SideEffectCategory group,

            @Schema(description = "왼쪽 탭 라벨", example = "신체")
            String tabLabel,

            @Schema(description = "섹션 제목", example = "신체 증상")
            String sectionTitle,

            @Schema(description = "그룹에 속한 증상 (화면 순서)")
            List<SideEffectItemResponse> items
    ) {}

    /**
     * 시스템 증상(화면 순서로 정렬된 목록)과 사용자 정의 증상으로 응답 생성
     */
    public static SideEffectCatalogResponse of(List<SideEffect> systemSideEffects, List<SideEffect> customSideEffects) {
        List<SideEffectGroupResponse> groups = Arrays.stream(SideEffectCategory.values())
                .map(category -> new SideEffectGroupResponse(
                        category,
                        category.getTabLabel(),
                        category.getSectionTitle(),
                        systemSideEffects.stream()
                                .filter(sideEffect -> sideEffect.getCategory() == category)
                                .map(SideEffectItemResponse::from)
                                .toList()))
                .toList();

        List<SideEffectItemResponse> customItems = customSideEffects.stream()
                .map(SideEffectItemResponse::from)
                .toList();

        return new SideEffectCatalogResponse(groups, customItems);
    }
}

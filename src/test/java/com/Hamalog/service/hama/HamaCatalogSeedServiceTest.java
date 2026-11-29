package com.Hamalog.service.hama;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.Hamalog.domain.hama.AvatarItem;
import com.Hamalog.domain.hama.AvatarItemDefinition;
import com.Hamalog.domain.hama.AvatarSlot;
import com.Hamalog.domain.hama.MissionCode;
import com.Hamalog.domain.hama.MissionDefinition;
import com.Hamalog.repository.hama.AvatarItemRepository;
import com.Hamalog.repository.hama.MissionDefinitionRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("하마씨 카탈로그 동기화 테스트")
class HamaCatalogSeedServiceTest {

    @Mock
    private AvatarItemRepository avatarItemRepository;

    @Mock
    private MissionDefinitionRepository missionDefinitionRepository;

    private HamaCatalogSeedService service;

    @BeforeEach
    void setUp() {
        service = new HamaCatalogSeedService(avatarItemRepository, missionDefinitionRepository, new ObjectMapper());
    }

    @Test
    @DisplayName("items.json: 24개, 슬롯마다 기본 1개(0코인) + 유료 5개, 가격 얼굴 10 · 액세서리 15 · 옷 20 · 배경 30")
    void catalogMatchesDecision() {
        List<AvatarItemDefinition> definitions = service.loadItemDefinitions();

        assertThat(definitions).hasSize(24);
        Map<AvatarSlot, List<AvatarItemDefinition>> bySlot = definitions.stream()
                .collect(Collectors.groupingBy(AvatarItemDefinition::slot));
        assertThat(bySlot).hasSize(4).allSatisfy((slot, items) -> {
            assertThat(items).hasSize(6);
            assertThat(items).filteredOn(AvatarItemDefinition::defaultItem).singleElement()
                    .extracting(AvatarItemDefinition::price).isEqualTo(0);
        });
        Map<AvatarSlot, Integer> price = Map.of(
                AvatarSlot.FACE, 10, AvatarSlot.ACCESSORY, 15, AvatarSlot.CLOTHES, 20, AvatarSlot.BACKGROUND, 30);
        assertThat(definitions).filteredOn(definition -> !definition.defaultItem())
                .allSatisfy(definition -> assertThat(definition.price()).isEqualTo(price.get(definition.slot())));
        assertThat(definitions).extracting(AvatarItemDefinition::code).doesNotHaveDuplicates()
                .contains("clothes_pajama", "bg_blossom");
        assertThat(definitions).filteredOn(definition -> definition.code().equals("clothes_raincoat")).singleElement()
                .extracting(AvatarItemDefinition::assetKey).isEqualTo("clothes/clothes-raincoat.svg");
    }

    @Test
    @DisplayName("처음엔 아이템 24개 · 미션 3개를 넣는다")
    void firstSync() {
        when(avatarItemRepository.findByCodeIn(anyCollection())).thenReturn(List.of());
        when(missionDefinitionRepository.findAll()).thenReturn(List.of());

        HamaCatalogSeedService.SyncResult result = service.syncCatalog();

        assertThat(result).isEqualTo(new HamaCatalogSeedService.SyncResult(24, 0, 3));
        verify(avatarItemRepository, times(24)).save(any(AvatarItem.class));
        verify(missionDefinitionRepository, times(3)).save(any(MissionDefinition.class));
    }

    @Test
    @DisplayName("다시 실행하면 같은 code 는 넣지 않고, 다른 값만 갱신, 기존 미션(운영 변경값)은 그대로")
    void idempotentSync() {
        List<AvatarItem> existing = service.loadItemDefinitions().stream().map(AvatarItem::from).toList();
        AvatarItem renamed = existing.get(1);
        renamed.syncWith(new AvatarItemDefinition(renamed.getCode(), "옛 이름", renamed.getSlot(),
                renamed.getPrice(), renamed.isDefaultItem(), renamed.getSortOrder(), renamed.getAssetKey()));
        when(avatarItemRepository.findByCodeIn(anyCollection())).thenReturn(existing);
        MissionDefinition changedMood = MissionDefinition.defaultOf(MissionCode.MOOD_RECORDED);
        changedMood.changeReward(7);
        when(missionDefinitionRepository.findAll()).thenReturn(List.of(
                MissionDefinition.defaultOf(MissionCode.ATTENDANCE),
                MissionDefinition.defaultOf(MissionCode.DOSE_ALL_RECORDED),
                changedMood));

        HamaCatalogSeedService.SyncResult result = service.syncCatalog();

        assertThat(result).isEqualTo(new HamaCatalogSeedService.SyncResult(0, 1, 0));
        assertThat(renamed.getName()).isEqualTo("웃는 얼굴");
        assertThat(changedMood.getReward()).isEqualTo(7);
        verify(avatarItemRepository, never()).save(any());
        verify(missionDefinitionRepository, never()).save(any());
        assertThat(Arrays.stream(MissionCode.values()).mapToInt(MissionCode::getDefaultReward).sum()).isEqualTo(20);
    }
}

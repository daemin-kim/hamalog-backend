package com.Hamalog.service.hama;

import com.Hamalog.domain.hama.AvatarItem;
import com.Hamalog.domain.hama.AvatarItemDefinition;
import com.Hamalog.domain.hama.AvatarSlot;
import com.Hamalog.domain.hama.MissionCode;
import com.Hamalog.domain.hama.MissionDefinition;
import com.Hamalog.repository.hama.AvatarItemRepository;
import com.Hamalog.repository.hama.MissionDefinitionRepository;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * 하마씨 카탈로그 동기화 서비스 (아이템 · 미션 정의)
 *
 * - 아이템: classpath {@value #ITEM_CATALOG_PATH} (디자인 원본 design/assets/hama-items/items.json 복사본)을
 *   code 기준으로 upsert 한다. 없으면 추가, 이름·슬롯·가격·기본·순서·파일이 다르면 갱신. 여러 번 실행해도 중복 없음.
 *   items.json 에서 빠진 아이템은 지우지 않는다 (code 는 회원 보유 기록의 키).
 * - 미션: {@link MissionCode} 중 없는 것만 넣는다. 보상·제목은 운영에서 바꿀 수 있어야 하므로 기존 행은 건드리지 않는다.
 *
 * Flyway 가 꺼진 환경(로컬 H2·테스트, 현재 운영 기본값)에서도 카탈로그가 비지 않도록
 * 애플리케이션 시작 시 {@link HamaCatalogInitializer} 가 호출한다. Flyway V15 시드와 같은 내용이다.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class HamaCatalogSeedService {

    static final String ITEM_CATALOG_PATH = "hama/items.json";

    private final AvatarItemRepository avatarItemRepository;
    private final MissionDefinitionRepository missionDefinitionRepository;
    private final ObjectMapper objectMapper;

    /**
     * 아이템 · 미션 동기화
     */
    @Transactional(rollbackFor = {Exception.class})
    public SyncResult syncCatalog() {
        List<AvatarItemDefinition> definitions = loadItemDefinitions();
        validateDefaults(definitions);

        Map<String, AvatarItem> existingByCode = avatarItemRepository
                .findByCodeIn(definitions.stream().map(AvatarItemDefinition::code).toList()).stream()
                .collect(Collectors.toMap(AvatarItem::getCode, Function.identity()));

        int inserted = 0;
        int updated = 0;
        for (AvatarItemDefinition definition : definitions) {
            AvatarItem existing = existingByCode.get(definition.code());
            if (existing == null) {
                avatarItemRepository.save(AvatarItem.from(definition));
                inserted++;
            } else if (existing.syncWith(definition)) {
                updated++;
            }
        }

        Set<String> existingMissions = missionDefinitionRepository.findAll().stream()
                .map(MissionDefinition::getMissionCode)
                .collect(Collectors.toSet());
        int missionsInserted = 0;
        for (MissionCode code : MissionCode.values()) {
            if (!existingMissions.contains(code.name())) {
                missionDefinitionRepository.save(MissionDefinition.defaultOf(code));
                missionsInserted++;
            }
        }

        if (inserted > 0 || updated > 0 || missionsInserted > 0) {
            log.info("하마씨 카탈로그 동기화 - 아이템 추가: {}, 갱신: {}, 미션 추가: {}", inserted, updated, missionsInserted);
        }
        return new SyncResult(inserted, updated, missionsInserted);
    }

    /**
     * items.json → 아이템 정의 목록
     */
    List<AvatarItemDefinition> loadItemDefinitions() {
        try (InputStream input = new ClassPathResource(ITEM_CATALOG_PATH).getInputStream()) {
            JsonNode root = objectMapper.readTree(input);
            List<AvatarItemDefinition> definitions = new ArrayList<>();
            for (JsonNode item : root.path("items")) {
                definitions.add(new AvatarItemDefinition(
                        item.path("code").asString(),
                        item.path("name").asString(),
                        AvatarSlot.fromKey(item.path("slot").asString()),
                        item.path("price").asInt(),
                        item.path("isDefault").asBoolean(),
                        item.path("sortOrder").asInt(),
                        item.path("file").asString()
                ));
            }
            return definitions;
        } catch (IOException | JacksonException e) {
            // Jackson 3 의 파싱 예외(JacksonException)는 unchecked - 파일을 못 읽은 것과 같이 알린다
            throw new IllegalStateException("하마씨 아이템 카탈로그를 읽지 못했습니다: " + ITEM_CATALOG_PATH, e);
        }
    }

    /**
     * 슬롯마다 기본 아이템(가격 0)이 정확히 1개여야 착용 규칙이 성립한다
     */
    private void validateDefaults(List<AvatarItemDefinition> definitions) {
        Map<AvatarSlot, Long> defaultCount = definitions.stream()
                .filter(AvatarItemDefinition::defaultItem)
                .collect(Collectors.groupingBy(AvatarItemDefinition::slot, Collectors.counting()));
        List<AvatarSlot> invalid = Arrays.stream(AvatarSlot.values())
                .filter(slot -> defaultCount.getOrDefault(slot, 0L) != 1L)
                .toList();
        if (!invalid.isEmpty()) {
            throw new IllegalStateException("슬롯마다 기본 아이템이 정확히 1개여야 합니다: " + invalid);
        }
        definitions.stream()
                .filter(definition -> definition.defaultItem() && definition.price() != 0)
                .findFirst()
                .ifPresent(definition -> {
                    throw new IllegalStateException("기본 아이템은 가격이 0 이어야 합니다: " + definition.code());
                });
    }

    /**
     * 동기화 결과
     */
    public record SyncResult(int itemsInserted, int itemsUpdated, int missionsInserted) {
    }
}

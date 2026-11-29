package com.Hamalog.service.sideEffect;

import static com.Hamalog.service.sideEffect.SideEffectTestFixtures.system;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.Hamalog.domain.sideEffect.SideEffect;
import com.Hamalog.domain.sideEffect.SideEffectCategory;
import com.Hamalog.domain.sideEffect.SystemSideEffect;
import com.Hamalog.repository.sideEffect.SideEffectRepository;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.io.ClassPathResource;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
@DisplayName("시스템 증상 마스터 동기화 테스트")
class SideEffectMasterDataServiceTest {

    @Mock
    private SideEffectRepository sideEffectRepository;

    @InjectMocks
    private SideEffectMasterDataService sideEffectMasterDataService;

    @Nested
    @DisplayName("동기화")
    class Sync {

        @Test
        @DisplayName("성공: 비어 있으면 19개를 모두 추가한다")
        void success_insertsAllWhenEmpty() {
            // given
            when(sideEffectRepository.findByCodeIn(anyCollection())).thenReturn(List.of());

            // when
            SideEffectMasterDataService.SyncResult result = sideEffectMasterDataService.syncSystemSideEffects();

            // then
            assertThat(result.inserted()).isEqualTo(19);
            assertThat(result.updated()).isZero();
            ArgumentCaptor<SideEffect> captor = ArgumentCaptor.forClass(SideEffect.class);
            verify(sideEffectRepository, times(19)).save(captor.capture());
            assertThat(captor.getAllValues()).extracting(SideEffect::getCode)
                    .containsExactly(Arrays.stream(SystemSideEffect.values()).map(SystemSideEffect::getCode)
                            .toArray(String[]::new));
        }

        @Test
        @DisplayName("성공: 이미 같은 code 가 있으면(Flyway 시드 포함) 다시 추가하지 않는다")
        void success_idempotent() {
            // given
            List<SideEffect> existing = new ArrayList<>();
            long id = 1;
            for (SystemSideEffect definition : SystemSideEffect.values()) {
                existing.add(system(definition, id++));
            }
            when(sideEffectRepository.findByCodeIn(anyCollection())).thenReturn(existing);

            // when
            SideEffectMasterDataService.SyncResult result = sideEffectMasterDataService.syncSystemSideEffects();

            // then
            assertThat(result.inserted()).isZero();
            assertThat(result.updated()).isZero();
            verify(sideEffectRepository, never()).save(org.mockito.ArgumentMatchers.any());
        }

        @Test
        @DisplayName("성공: 이름·순서가 다른 기존 행은 정의대로 맞춘다")
        void success_updatesChangedRows() {
            // given
            SideEffect stale = system(SystemSideEffect.HEADACHE, 9L);
            ReflectionTestUtils.setField(stale, "name", "머리 아픔");
            ReflectionTestUtils.setField(stale, "sortOrder", 99);
            ReflectionTestUtils.setField(stale, "category", SideEffectCategory.COGNITIVE);
            when(sideEffectRepository.findByCodeIn(anyCollection())).thenReturn(List.of(stale));

            // when
            SideEffectMasterDataService.SyncResult result = sideEffectMasterDataService.syncSystemSideEffects();

            // then
            assertThat(result.updated()).isEqualTo(1);
            assertThat(result.inserted()).isEqualTo(18);
            assertThat(stale.getName()).isEqualTo("두통");
            assertThat(stale.getSortOrder()).isEqualTo(9);
            assertThat(stale.getCategory()).isEqualTo(SideEffectCategory.PHYSICAL);
        }
    }

    @Nested
    @DisplayName("정의 정합성")
    class Definition {

        @Test
        @DisplayName("정본 표와 같은 19개, 순서 1-19, 그룹 순서대로")
        void definitionMatchesDesignTable() {
            SystemSideEffect[] values = SystemSideEffect.values();

            assertThat(values).hasSize(19);
            for (int i = 0; i < values.length; i++) {
                assertThat(values[i].getSortOrder()).isEqualTo(i + 1);
                if (i > 0) {
                    assertThat(values[i].getCategory().ordinal())
                            .isGreaterThanOrEqualTo(values[i - 1].getCategory().ordinal());
                }
            }
            assertThat(SystemSideEffect.HEARTBURN.getSortOrder())
                    .isEqualTo(SystemSideEffect.NAUSEA.getSortOrder() + 1);
            assertThat(Arrays.stream(values).map(SystemSideEffect::getDisplayName))
                    .allSatisfy(name -> assertThat(name.length()).isLessThanOrEqualTo(SideEffect.MAX_NAME_LENGTH));
        }

        @Test
        @DisplayName("Flyway V8 시드가 Java 정의와 같다 (code·그룹·이름·순서)")
        void flywaySeedMatchesDefinition() throws Exception {
            String sql = new String(new ClassPathResource(
                    "db/migration/V8__Add_side_effect_master_and_recent_hide.sql").getInputStream().readAllBytes(),
                    StandardCharsets.UTF_8);
            Pattern row = Pattern.compile("\\('([A-Z_]+)',\\s*'([A-Z]+)',\\s*'SYSTEM',\\s*'([^']+)',\\s*(\\d+),");
            Matcher matcher = row.matcher(sql);

            List<String> seeded = new ArrayList<>();
            while (matcher.find()) {
                SystemSideEffect definition = SystemSideEffect.valueOf(matcher.group(1));
                assertThat(matcher.group(2)).isEqualTo(definition.getCategory().name());
                assertThat(matcher.group(3)).isEqualTo(definition.getDisplayName());
                assertThat(Integer.parseInt(matcher.group(4))).isEqualTo(definition.getSortOrder());
                seeded.add(matcher.group(1));
            }

            assertThat(seeded).containsExactly(Arrays.stream(SystemSideEffect.values())
                    .map(SystemSideEffect::getCode).toArray(String[]::new));
        }
    }

    @Test
    @DisplayName("시작 시 동기화가 실패해도 예외를 밖으로 던지지 않는다")
    void initializerSwallowsFailure() {
        // given
        SideEffectMasterDataService failing = mock(SideEffectMasterDataService.class);
        doThrow(new IllegalStateException("DB down")).when(failing).syncSystemSideEffects();
        SideEffectMasterDataInitializer initializer = new SideEffectMasterDataInitializer(failing);

        // when
        initializer.run(null);

        // then
        verify(failing).syncSystemSideEffects();
    }
}

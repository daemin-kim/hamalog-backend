package com.Hamalog.service.sideEffect;

import static com.Hamalog.service.sideEffect.SideEffectTestFixtures.custom;
import static com.Hamalog.service.sideEffect.SideEffectTestFixtures.member;
import static com.Hamalog.service.sideEffect.SideEffectTestFixtures.system;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.Hamalog.domain.member.Member;
import com.Hamalog.domain.sideEffect.SideEffect;
import com.Hamalog.domain.sideEffect.SideEffectCategory;
import com.Hamalog.domain.sideEffect.SystemSideEffect;
import com.Hamalog.dto.sideEffect.request.CustomSideEffectCreateRequest;
import com.Hamalog.dto.sideEffect.response.CustomSideEffectResponse;
import com.Hamalog.dto.sideEffect.response.SideEffectCatalogResponse;
import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.exception.member.MemberNotFoundException;
import com.Hamalog.repository.member.MemberRepository;
import com.Hamalog.repository.sideEffect.SideEffectRepository;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
@DisplayName("증상 목록·직접 입력 서비스 테스트")
class SideEffectCatalogServiceTest {

    @Mock
    private SideEffectRepository sideEffectRepository;

    @Mock
    private MemberRepository memberRepository;

    @org.mockito.Spy
    private com.Hamalog.service.common.TransactionRunner transactionRunner =
            com.Hamalog.service.common.TestTransactions.runner();

    @InjectMocks
    private SideEffectCatalogService sideEffectCatalogService;

    private static final long MEMBER_ID = 1L;

    private Member me;
    private List<SideEffect> systemSideEffects;

    @BeforeEach
    void setUp() {
        me = member(MEMBER_ID);
        systemSideEffects = List.of(
                system(SystemSideEffect.DEPRESSED, 1L),
                system(SystemSideEffect.NAUSEA, 7L),
                system(SystemSideEffect.DRY_MOUTH, 13L));
    }

    @Nested
    @DisplayName("증상 목록 조회")
    class GetCatalog {

        @Test
        @DisplayName("성공: 시스템 증상을 그룹별로, 내 증상을 따로 돌려준다")
        void success() {
            // given
            SideEffect mine = custom(me, "충동 조절 안됨", 41L);
            when(sideEffectRepository.findSystemSideEffects()).thenReturn(systemSideEffects);
            when(sideEffectRepository.findByMember_MemberIdOrderByCreatedAtDesc(MEMBER_ID)).thenReturn(List.of(mine));

            // when
            SideEffectCatalogResponse response = sideEffectCatalogService.getCatalog(MEMBER_ID);

            // then
            assertThat(response.groups()).hasSize(4);
            assertThat(response.groups().get(0).group()).isEqualTo(SideEffectCategory.EMOTION);
            assertThat(response.groups().get(0).items()).extracting("code").containsExactly("DEPRESSED");
            assertThat(response.groups().get(1).items()).extracting("code").containsExactly("NAUSEA", "DRY_MOUTH");
            assertThat(response.customItems()).extracting("sideEffectId").containsExactly(41L);
        }
    }

    @Nested
    @DisplayName("직접 입력 증상 추가")
    class CreateCustom {

        @Test
        @DisplayName("성공: 새 이름이면 앞뒤 공백을 지우고 회원 소유로 만든다")
        void success_createsNew() {
            // given
            when(sideEffectRepository.findSystemSideEffects()).thenReturn(systemSideEffects);
            when(sideEffectRepository.findByMember_MemberIdOrderByCreatedAtDesc(MEMBER_ID)).thenReturn(List.of());
            when(memberRepository.findById(MEMBER_ID)).thenReturn(Optional.of(me));
            when(sideEffectRepository.saveAndFlush(any(SideEffect.class))).thenAnswer(invocation -> {
                SideEffect saved = invocation.getArgument(0);
                ReflectionTestUtils.setField(saved, "sideEffectId", 41L);
                return saved;
            });

            // when
            CustomSideEffectResponse response = sideEffectCatalogService.createCustomSideEffect(
                    MEMBER_ID, new CustomSideEffectCreateRequest("  충동 조절 안됨 "));

            // then
            ArgumentCaptor<SideEffect> captor = ArgumentCaptor.forClass(SideEffect.class);
            verify(sideEffectRepository).saveAndFlush(captor.capture());
            assertThat(captor.getValue().getName()).isEqualTo("충동 조절 안됨");
            assertThat(captor.getValue().isOwnedBy(MEMBER_ID)).isTrue();
            assertThat(captor.getValue().getType()).isEqualTo(SideEffect.TYPE_CUSTOM);
            assertThat(response.created()).isTrue();
            assertThat(response.isCustom()).isTrue();
            assertThat(response.sideEffectId()).isEqualTo(41L);
        }

        @Test
        @DisplayName("성공: 시스템 증상과 이름이 같으면(공백 무시) 그 증상을 돌려준다")
        void success_returnsSystemSideEffectWithSameName() {
            // given
            when(sideEffectRepository.findSystemSideEffects()).thenReturn(systemSideEffects);

            // when
            CustomSideEffectResponse response = sideEffectCatalogService.createCustomSideEffect(
                    MEMBER_ID, new CustomSideEffectCreateRequest("입마름"));

            // then
            assertThat(response.created()).isFalse();
            assertThat(response.code()).isEqualTo("DRY_MOUTH");
            assertThat(response.isCustom()).isFalse();
            verify(sideEffectRepository, never()).saveAndFlush(any());
        }

        @Test
        @DisplayName("성공: 내 증상과 이름이 같으면 새로 만들지 않는다")
        void success_returnsOwnCustomWithSameName() {
            // given
            SideEffect mine = custom(me, "Brain Fog", 41L);
            when(sideEffectRepository.findSystemSideEffects()).thenReturn(systemSideEffects);
            when(sideEffectRepository.findByMember_MemberIdOrderByCreatedAtDesc(MEMBER_ID)).thenReturn(List.of(mine));

            // when
            CustomSideEffectResponse response = sideEffectCatalogService.createCustomSideEffect(
                    MEMBER_ID, new CustomSideEffectCreateRequest("brain fog"));

            // then
            assertThat(response.created()).isFalse();
            assertThat(response.sideEffectId()).isEqualTo(41L);
            verify(sideEffectRepository, never()).saveAndFlush(any());
        }

        @Test
        @DisplayName("성공: DB 비교 규칙으로 같은 이름(Cafe ↔ Café, MySQL ai_ci)이면 그 증상을 돌려준다")
        void success_returnsCollationMatch() {
            SideEffect cafe = custom(me, "Cafe", 42L);
            when(sideEffectRepository.findSystemSideEffects()).thenReturn(systemSideEffects);
            when(sideEffectRepository.findByMember_MemberIdAndName(MEMBER_ID, "Café")).thenReturn(List.of(cafe));

            CustomSideEffectResponse response = sideEffectCatalogService.createCustomSideEffect(
                    MEMBER_ID, new CustomSideEffectCreateRequest("Café"));

            assertThat(response.created()).isFalse();
            assertThat(response.sideEffectId()).isEqualTo(42L);
            verify(sideEffectRepository, never()).saveAndFlush(any());
        }

        @Test
        @DisplayName("성공: 거의 동시에 같은 이름을 먼저 만들어 유니크 위반이면 409 대신 다시 읽어 그 증상을 돌려준다 (created=false)")
        void success_uniqueViolationReturnsExisting() {
            SideEffect other = custom(me, "Café", 43L);
            when(sideEffectRepository.findSystemSideEffects()).thenReturn(systemSideEffects);
            when(sideEffectRepository.findByMember_MemberIdAndName(MEMBER_ID, "Café"))
                    .thenReturn(List.of())
                    .thenReturn(List.of(other));
            when(sideEffectRepository.findByMember_MemberIdOrderByCreatedAtDesc(MEMBER_ID)).thenReturn(List.of());
            when(memberRepository.findById(MEMBER_ID)).thenReturn(Optional.of(me));
            when(sideEffectRepository.saveAndFlush(any(SideEffect.class))).thenThrow(
                    new org.springframework.dao.DataIntegrityViolationException("dup",
                            new java.sql.SQLException("Duplicate entry", "23000", 1062)));

            CustomSideEffectResponse response = sideEffectCatalogService.createCustomSideEffect(
                    MEMBER_ID, new CustomSideEffectCreateRequest("Café"));

            assertThat(response.created()).isFalse();
            assertThat(response.sideEffectId()).isEqualTo(43L);
        }

        @Test
        @DisplayName("실패: 공백만 있는 이름")
        void fail_blankName() {
            assertThatThrownBy(() -> sideEffectCatalogService.createCustomSideEffect(
                    MEMBER_ID, new CustomSideEffectCreateRequest("   ")))
                    .isInstanceOf(CustomException.class)
                    .hasFieldOrPropertyWithValue("errorCode", ErrorCode.INVALID_INPUT);
        }

        @Test
        @DisplayName("실패: 21자 이상")
        void fail_tooLongName() {
            assertThatThrownBy(() -> sideEffectCatalogService.createCustomSideEffect(
                    MEMBER_ID, new CustomSideEffectCreateRequest("가".repeat(21))))
                    .isInstanceOf(CustomException.class)
                    .hasFieldOrPropertyWithValue("errorCode", ErrorCode.INVALID_INPUT);
        }

        @Test
        @DisplayName("실패: 회원 없음")
        void fail_memberNotFound() {
            when(sideEffectRepository.findSystemSideEffects()).thenReturn(systemSideEffects);
            when(sideEffectRepository.findByMember_MemberIdOrderByCreatedAtDesc(MEMBER_ID)).thenReturn(List.of());
            when(memberRepository.findById(MEMBER_ID)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> sideEffectCatalogService.createCustomSideEffect(
                    MEMBER_ID, new CustomSideEffectCreateRequest("새 증상")))
                    .isInstanceOf(MemberNotFoundException.class);
        }
    }
}

package com.Hamalog.repository.sideEffect;

import static org.assertj.core.api.Assertions.assertThat;

import com.Hamalog.config.TestEncryptionConfig;
import com.Hamalog.domain.member.Member;
import com.Hamalog.domain.sideEffect.SideEffect;
import com.Hamalog.domain.sideEffect.SystemSideEffect;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

@DataJpaTest
@ActiveProfiles("test")
@Import(TestEncryptionConfig.class)
@DisplayName("SideEffectRepository Tests")
class SideEffectRepositoryTest {

    @Autowired
    private TestEntityManager entityManager;

    @Autowired
    private SideEffectRepository sideEffectRepository;

    private Member testMember;
    private Member anotherMember;
    private SideEffect headache;
    private SideEffect nausea;
    private SideEffect dizziness;
    private SideEffect fatigue;
    private SideEffect stomachPain;

    @BeforeEach
    void setUp() {
        testMember = createTestMember("test@example.com");
        anotherMember = createTestMember("another@example.com");
        entityManager.persistAndFlush(testMember);
        entityManager.persistAndFlush(anotherMember);
        
        // Create sample side effects
        headache = createTestSideEffect("neurological", "headache");
        nausea = createTestSideEffect("gastrointestinal", "nausea");
        dizziness = createTestSideEffect("neurological", "dizziness");
        fatigue = createTestSideEffect("general", "fatigue");
        stomachPain = createTestSideEffect("gastrointestinal", "stomach pain");
        
        entityManager.persistAndFlush(headache);
        entityManager.persistAndFlush(nausea);
        entityManager.persistAndFlush(dizziness);
        entityManager.persistAndFlush(fatigue);
        entityManager.persistAndFlush(stomachPain);
    }

    @Test
    @DisplayName("Should save side effect successfully")
    void save_ValidSideEffect_SavesSuccessfully() {
        // given
        SideEffect sideEffect = createTestSideEffect("skin", "rash");

        // when
        SideEffect savedSideEffect = sideEffectRepository.save(sideEffect);

        // then
        assertThat(savedSideEffect).isNotNull();
        assertThat(savedSideEffect.getSideEffectId()).isNotNull();
        assertThat(savedSideEffect.getType()).isEqualTo("skin");
        assertThat(savedSideEffect.getName()).isEqualTo("rash");
    }

    @Test
    @DisplayName("Should find side effect by ID when exists")
    void findById_ExistingSideEffect_ReturnsSideEffect() {
        // given
        SideEffect sideEffect = createTestSideEffect("cardiac", "palpitations");
        SideEffect savedSideEffect = entityManager.persistAndFlush(sideEffect);

        // when
        Optional<SideEffect> foundSideEffect = sideEffectRepository.findById(savedSideEffect.getSideEffectId());

        // then
        assertThat(foundSideEffect).isPresent();
        assertThat(foundSideEffect.get().getSideEffectId()).isEqualTo(savedSideEffect.getSideEffectId());
        assertThat(foundSideEffect.get().getType()).isEqualTo("cardiac");
        assertThat(foundSideEffect.get().getName()).isEqualTo("palpitations");
    }

    @Test
    @DisplayName("Should return empty when side effect does not exist")
    void findById_NonExistentSideEffect_ReturnsEmpty() {
        // given
        Long nonExistentId = 999L;

        // when
        Optional<SideEffect> foundSideEffect = sideEffectRepository.findById(nonExistentId);

        // then
        assertThat(foundSideEffect).isEmpty();
    }

    @Test
    @DisplayName("Should find all side effects")
    void findAll_WithSideEffects_ReturnsAllSideEffects() {
        // when
        List<SideEffect> sideEffects = sideEffectRepository.findAll();

        // then
        assertThat(sideEffects).hasSize(5);
        assertThat(sideEffects).extracting("name")
            .containsExactlyInAnyOrder("headache", "nausea", "dizziness", "fatigue", "stomach pain");
    }

    @Test
    @DisplayName("Should count side effects correctly")
    void count_WithSideEffects_ReturnsCorrectCount() {
        // when
        long count = sideEffectRepository.count();

        // then
        assertThat(count).isEqualTo(5L);
    }

    @Test
    @DisplayName("Should delete side effect successfully")
    void delete_ExistingSideEffect_DeletesSuccessfully() {
        // given
        SideEffect sideEffect = createTestSideEffect("respiratory", "cough");
        SideEffect savedSideEffect = entityManager.persistAndFlush(sideEffect);

        // when
        sideEffectRepository.delete(savedSideEffect);
        entityManager.flush();

        // then
        Optional<SideEffect> foundSideEffect = sideEffectRepository.findById(savedSideEffect.getSideEffectId());
        assertThat(foundSideEffect).isEmpty();
    }

    @Test
    @DisplayName("시스템 증상만 화면 순서대로 조회한다 (사용자 정의·code 없는 예전 행 제외)")
    void findSystemSideEffects_ReturnsOnlySystemInSortOrder() {
        // given
        entityManager.persist(SideEffect.system(SystemSideEffect.HEADACHE));
        entityManager.persist(SideEffect.system(SystemSideEffect.DEPRESSED));
        entityManager.persist(SideEffect.system(SystemSideEffect.CONCENTRATION));
        entityManager.persist(SideEffect.custom(testMember, "충동 조절 안됨"));
        entityManager.flush();

        // when
        List<SideEffect> result = sideEffectRepository.findSystemSideEffects();

        // then - setUp 의 code 없는 예전 형식 행 5개도 제외된다
        assertThat(result).extracting(SideEffect::getCode)
                .containsExactly("DEPRESSED", "HEADACHE", "CONCENTRATION");
    }

    @Test
    @DisplayName("code 목록으로 시스템 증상을 조회한다")
    void findByCodeIn_ReturnsMatchingCodes() {
        // given
        entityManager.persist(SideEffect.system(SystemSideEffect.NAUSEA));
        entityManager.persist(SideEffect.system(SystemSideEffect.HEARTBURN));
        entityManager.flush();

        // when
        List<SideEffect> result = sideEffectRepository.findByCodeIn(List.of("HEARTBURN", "TREMOR"));

        // then
        assertThat(result).extracting(SideEffect::getName).containsExactly("속쓰림");
    }

    @Test
    @DisplayName("같은 code 의 시스템 증상은 두 번 저장할 수 없다")
    void save_DuplicateCode_Fails() {
        // given
        entityManager.persistAndFlush(SideEffect.system(SystemSideEffect.NAUSEA));

        // when & then
        org.assertj.core.api.Assertions.assertThatThrownBy(
                () -> entityManager.persistAndFlush(SideEffect.system(SystemSideEffect.NAUSEA)))
                .isInstanceOf(jakarta.persistence.PersistenceException.class);
    }

    @Test
    @DisplayName("회원별 사용자 정의 증상만 조회하고, 생성 시각 조건도 적용된다")
    void findCustomSideEffects_ByMember() {
        // given
        SideEffect mine = entityManager.persist(SideEffect.custom(testMember, "내 증상"));
        entityManager.persist(SideEffect.custom(anotherMember, "남의 증상"));
        entityManager.flush();

        // when
        List<SideEffect> all = sideEffectRepository.findByMember_MemberIdOrderByCreatedAtDesc(testMember.getMemberId());
        List<SideEffect> recent = sideEffectRepository.findByMember_MemberIdAndCreatedAtGreaterThanEqual(
                testMember.getMemberId(), LocalDateTime.now().minusDays(1));
        List<SideEffect> future = sideEffectRepository.findByMember_MemberIdAndCreatedAtGreaterThanEqual(
                testMember.getMemberId(), LocalDateTime.now().plusDays(1));

        // then
        assertThat(all).containsExactly(mine);
        assertThat(recent).containsExactly(mine);
        assertThat(future).isEmpty();
    }

    @Test
    @DisplayName("회원 탈퇴 시 그 회원의 사용자 정의 증상만 삭제한다")
    void deleteByMemberId_DeletesOnlyMembersCustomSideEffects() {
        // given
        entityManager.persist(SideEffect.custom(testMember, "내 증상"));
        SideEffect others = entityManager.persist(SideEffect.custom(anotherMember, "남의 증상"));
        SideEffect system = entityManager.persist(SideEffect.system(SystemSideEffect.HEADACHE));
        entityManager.flush();

        // when
        sideEffectRepository.deleteByMemberId(testMember.getMemberId());
        entityManager.clear();

        // then
        assertThat(sideEffectRepository.findByMember_MemberIdOrderByCreatedAtDesc(testMember.getMemberId())).isEmpty();
        assertThat(sideEffectRepository.findById(others.getSideEffectId())).isPresent();
        assertThat(sideEffectRepository.findById(system.getSideEffectId())).isPresent();
    }

    private Member createTestMember(String loginId) {
        return Member.builder()
                .loginId(loginId)
                .password("$2a$10$encrypted.password.hash")
                .name("TestUser")
                .phoneNumber("01012345678")
                .nickName("TestNick")
                .birth(LocalDate.of(1990, 1, 1))
                .createdAt(LocalDateTime.now())
                .build();
    }

    private SideEffect createTestSideEffect(String type, String name) {
        // Use reflection to instantiate SideEffect since it has protected no-args constructor
        try {
            java.lang.reflect.Constructor<SideEffect> constructor = SideEffect.class.getDeclaredConstructor();
            constructor.setAccessible(true);
            SideEffect sideEffect = constructor.newInstance();

            java.lang.reflect.Field typeField = SideEffect.class.getDeclaredField("type");
            typeField.setAccessible(true);
            typeField.set(sideEffect, type);
            
            java.lang.reflect.Field nameField = SideEffect.class.getDeclaredField("name");
            nameField.setAccessible(true);
            nameField.set(sideEffect, name);

            return sideEffect;
        } catch (Exception e) {
            throw new RuntimeException("Failed to create test SideEffect", e);
        }
    }
}

package com.Hamalog.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.Hamalog.repository.diary.MoodDiaryRepository;
import com.Hamalog.repository.medication.MedicationRecordRepository;
import com.Hamalog.repository.medication.MedicationScheduleGroupRepository;
import com.Hamalog.repository.medication.MedicationScheduleRepository;
import com.Hamalog.repository.medication.MedicationTimeRepository;
import com.Hamalog.repository.member.MemberRepository;
import com.Hamalog.repository.sideEffect.SideEffectRecordRepository;
import com.Hamalog.repository.sleep.SleepRecordRepository;
import com.tngtech.archunit.core.domain.AccessTarget.CodeUnitAccessTarget;
import com.tngtech.archunit.core.domain.JavaAccess;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 회원 소유 리소스는 회원 범위로만 찾는다 (정책 2026-11-30: 다른 회원의 리소스 ID 는 없는 ID 와 같은 404 {@code *_NOT_FOUND}).
 *
 * <p>아래 저장소의 "ID 만으로" 찾는 메서드 — {@code findById}·{@code existsById}·{@code findAllById}·{@code getReferenceById}·
 * {@code getById}·{@code getOne}·{@code deleteById}·{@code deleteAllById} 와, 이름이 {@code findById}·{@code existsById} 로
 * 시작하면서 {@code MemberId} 가 없는 맞춤 메서드({@code findByIdForUpdate} 등) — 를 저장소 밖(서비스·컨트롤러 등)에서 부르면 실패한다.
 * Spring Data 기본 메서드의 메서드 참조({@code repository::findById})는 바이트코드에 엔티티 저장소가 아니라 {@code CrudRepository} 로
 * 남아 어느 저장소인지 알 수 없으므로, 저장소 밖에서는 모두 막는다 (회원 범위 메서드를 쓰거나 람다로 쓴다).
 *
 * <p>서비스는 {@code @CurrentMemberId} 로 받은 회원 ID 를 조건에 넣은 메서드로 찾고, 그 이름에 {@code MemberId} 를 넣는다:
 * {@code findBy<Entity>IdAndMember_MemberId}, 기록·시각은 스케줄의 회원으로 ({@code findByMedicationRecordIdAndMedicationSchedule_Member_MemberId},
 * {@code findByIdAndMemberIdWithSchedule}). 이미 회원 범위로 찾은 스케줄 아래의 시각은 그 스케줄 범위로 찾는다
 * ({@code findByMedicationTimeIdAndMedicationSchedule_MedicationScheduleId}).
 * 예전 {@code @RequireResourceOwnership} 애스펙트처럼 "ID 로 읽고 나서 따로 확인" 하지 않으므로 쿼리는 한 번이고, 확인을 빠뜨릴 수도 없다.
 *
 * <p><b>한계</b> (리뷰 2차): 이 규칙은 "기본 키 하나로 찾기" 만 막는다. 자식 리소스를 부모 ID 로 찾는 메서드
 * ({@code findAllByMedicationSchedule_MedicationScheduleId} 등)는 그 부모를 회원 범위로 먼저 찾았는지 알 수 없어 통과한다 -
 * 서비스에서 부모를 먼저 회원 범위로 찾고, 실제 보장은 {@code CrossMemberAccessE2ETest} 가 한다. 저장소 패키지 안(기본 메서드·Impl)도
 * 검사하지 않는다. 대신 저장소 밖에서 {@code EntityManager}·{@code JdbcTemplate} 를 직접 쓰는 것은 막는다 (아래 규칙).
 *
 * <p>새 회원 소유 엔티티의 저장소는 {@link #MEMBER_OWNED_REPOSITORIES} 에 더한다. 증상 카탈로그({@code SideEffectRepository})는
 * 시스템 증상(공용)과 my 증상(회원)이 섞여 있어 넣지 않는다 — 한 번 읽고 {@code SideEffect.isAccessibleBy} 로 거른다.
 */
@DisplayName("회원 범위 조회 규칙 테스트 (회원 소유 리소스를 ID 만으로 읽지 않는다)")
class MemberScopedLookupRulesTest {

    /** 회원이 소유하는 엔티티의 저장소 */
    static final Set<Class<?>> MEMBER_OWNED_REPOSITORIES = Set.of(
            MedicationScheduleRepository.class,
            MedicationTimeRepository.class,
            MedicationRecordRepository.class,
            MedicationScheduleGroupRepository.class,
            MoodDiaryRepository.class,
            SleepRecordRepository.class,
            SideEffectRecordRepository.class);

    /** ID 만으로 읽거나 지우는 Spring Data 기본 메서드 */
    static final Set<String> UNSCOPED_BY_ID_METHODS = Set.of(
            "findById", "existsById", "findAllById", "getReferenceById", "getById", "getOne", "deleteById", "deleteAllById");

    /** 이 이름으로 시작하고 {@link #MEMBER_SCOPE_MARKER} 가 없는 맞춤 메서드도 ID 만으로 읽는 것으로 본다 (findByIdForUpdate 등) */
    static final List<String> UNSCOPED_BY_ID_PREFIXES = List.of("findById", "existsById");

    /** 회원 범위 메서드 이름에 들어가는 말 (findByIdAndMemberIdForUpdate·findByMedicationScheduleIdAndMember_MemberId 등) */
    static final String MEMBER_SCOPE_MARKER = "MemberId";

    /** 기본 메서드를 선언한 Spring Data 저장소 인터페이스의 패키지 (메서드 참조의 대상이 여기로 남는다) */
    static final String SPRING_DATA_PACKAGE_PREFIX = "org.springframework.data.";

    private static JavaClasses importedClasses;

    @BeforeAll
    static void importClasses() {
        importedClasses = new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages("com.Hamalog");
    }

    private static ArchRule memberScopedLookupRule() {
        return classes()
                .that().resideOutsideOfPackage("com.Hamalog.repository..")
                .should(notLoadMemberOwnedResourcesByIdAlone())
                .because("다른 회원의 ID 는 없는 ID 와 같은 404 여야 하므로 회원 ID 를 조건에 넣어 한 번에 찾는다 "
                        + "(findBy<Entity>IdAndMember_MemberId, 정책 2026-11-30)");
    }

    @Test
    @DisplayName("저장소 밖에서는 회원 소유 리소스를 ID 만으로 조회·삭제하지 않는다")
    void memberOwnedResourcesAreLoadedWithMemberScope() {
        memberScopedLookupRule().check(importedClasses);
    }

    @Test
    @DisplayName("규칙이 잡아야 할 호출을 실제로 잡는다 (findById·findAllById·existsById·deleteById·메서드 참조), 회원 범위 조회는 통과")
    void ruleDetectsUnscopedLookups() {
        JavaClasses sample = new ClassFileImporter().importClasses(UnscopedLookups.class, ScopedLookups.class);

        List<String> detected = sample.get(UnscopedLookups.class).getAccessesFromSelf().stream()
                .filter(MemberScopedLookupRulesTest::isUnscopedByIdAccess)
                .map(access -> access.getTarget().getOwner().getSimpleName() + "." + access.getTarget().getName())
                .toList();
        assertThat(detected).containsExactlyInAnyOrder(
                "MedicationScheduleRepository.findById",
                "MedicationRecordRepository.findAllById",
                "SleepRecordRepository.existsById",
                "MedicationTimeRepository.deleteById",
                "CrudRepository.findById", // generic.findById - 기본 타입 변수로 부른 호출
                "CrudRepository.findById"); // diaries::findById - 메서드 참조는 선언한 인터페이스로 남는다
        assertThat(sample.get(ScopedLookups.class).getAccessesFromSelf().stream()
                .filter(MemberScopedLookupRulesTest::isUnscopedByIdAccess))
                .as("회원 범위 조회, 회원 소유가 아닌 저장소(람다 안 포함)는 통과")
                .isEmpty();
        assertThatThrownBy(() -> memberScopedLookupRule().check(
                new ClassFileImporter().importClasses(UnscopedLookups.class)))
                .isInstanceOf(AssertionError.class);
    }

    @Test
    @DisplayName("저장소 밖에서는 EntityManager·JdbcTemplate 로 직접 읽고 쓰지 않는다 (회원 범위 규칙을 우회할 수 있다)")
    void noRawPersistenceOutsideRepositories() {
        noClasses()
                .that().resideOutsideOfPackage("com.Hamalog.repository..")
                .should().dependOnClassesThat().haveFullyQualifiedName("jakarta.persistence.EntityManager")
                .orShould().dependOnClassesThat().haveFullyQualifiedName("org.springframework.jdbc.core.JdbcTemplate")
                .orShould().dependOnClassesThat()
                .haveFullyQualifiedName("org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate")
                .because("회원 소유 데이터는 저장소의 회원 범위 메서드로만 읽는다 (MemberScopedLookupRulesTest 한계 참고)")
                .check(importedClasses);
    }

    @Test
    @DisplayName("맞춤 메서드 이름: findById·existsById 로 시작해도 MemberId 가 있으면 회원 범위로 본다")
    void customMethodNames() {
        assertThat(isUnscopedByIdMethodName("findByIdForUpdate")).isTrue();
        assertThat(isUnscopedByIdMethodName("findByIdWithScheduleAndMember")).isTrue();
        assertThat(isUnscopedByIdMethodName("existsByIdAndLoginId")).isTrue();
        assertThat(isUnscopedByIdMethodName("getReferenceById")).isTrue();
        assertThat(isUnscopedByIdMethodName("findByIdAndMemberIdForUpdate")).isFalse();
        assertThat(isUnscopedByIdMethodName("findByIdAndMemberIdWithSchedule")).isFalse();
        assertThat(isUnscopedByIdMethodName("findByMedicationScheduleIdAndMember_MemberId")).isFalse();
        assertThat(isUnscopedByIdMethodName("findByMedicationTimeIdAndMedicationSchedule_MedicationScheduleId")).isFalse();
    }

    private static ArchCondition<JavaClass> notLoadMemberOwnedResourcesByIdAlone() {
        return new ArchCondition<>("not load member-owned resources by id alone") {
            @Override
            public void check(JavaClass javaClass, ConditionEvents events) {
                for (JavaAccess<?> access : javaClass.getAccessesFromSelf()) {
                    if (isUnscopedByIdAccess(access)) {
                        events.add(SimpleConditionEvent.violated(access, access.getDescription()));
                    }
                }
            }
        };
    }

    /** 회원 소유 엔티티 저장소의 ID 만으로 읽는 메서드를 부르거나 참조하는지 */
    static boolean isUnscopedByIdAccess(JavaAccess<?> access) {
        if (!(access.getTarget() instanceof CodeUnitAccessTarget target)) {
            return false;
        }
        String owner = target.getOwner().getName();
        String name = target.getName();
        if (owner.startsWith(SPRING_DATA_PACKAGE_PREFIX)) {
            // 메서드 참조, 또는 CrudRepository·JpaRepository 타입 변수로 부른 호출 - 어느 저장소인지 알 수 없다, 막는다 (리뷰 2차)
            return UNSCOPED_BY_ID_METHODS.contains(name);
        }
        boolean memberOwned = MEMBER_OWNED_REPOSITORIES.stream().anyMatch(repository -> repository.getName().equals(owner));
        return memberOwned && isUnscopedByIdMethodName(name);
    }

    /** ID 만으로 읽는 메서드 이름인지 (기본 메서드, 또는 findById·existsById 로 시작하고 MemberId 가 없는 맞춤 메서드) */
    static boolean isUnscopedByIdMethodName(String name) {
        return UNSCOPED_BY_ID_METHODS.contains(name)
                || (UNSCOPED_BY_ID_PREFIXES.stream().anyMatch(name::startsWith) && !name.contains(MEMBER_SCOPE_MARKER));
    }

    /** 규칙 자체를 확인하는 표본 - 잡혀야 하는 호출 (실제 코드에 쓰지 말 것) */
    @SuppressWarnings("unused")
    static class UnscopedLookups {

        Object reads(MedicationScheduleRepository schedules, MedicationRecordRepository records,
                     SleepRecordRepository sleeps, MoodDiaryRepository diaries, MedicationTimeRepository times) {
            schedules.findById(1L);
            records.findAllById(List.of(1L));
            sleeps.existsById(1L);
            times.deleteById(1L);
            org.springframework.data.repository.CrudRepository<?, Long> generic = sleeps;
            generic.findById(2L); // 기본 타입 변수로 부른 호출도 어느 저장소인지 알 수 없다
            return Stream.of(1L).map(diaries::findById).toList();
        }
    }

    /** 규칙 자체를 확인하는 표본 - 통과해야 하는 호출 */
    @SuppressWarnings("unused")
    static class ScopedLookups {

        Object reads(MedicationScheduleRepository schedules, MedicationRecordRepository records,
                     MedicationTimeRepository times, SleepRecordRepository sleeps, MemberRepository members) {
            schedules.findByMedicationScheduleIdAndMember_MemberId(1L, 2L);
            schedules.findByIdAndMemberIdForUpdate(1L, 2L);
            records.findByMedicationRecordIdAndMedicationSchedule_Member_MemberId(1L, 2L);
            times.findByIdAndMemberIdWithSchedule(1L, 2L);
            sleeps.findBySleepRecordIdAndMember_MemberId(1L, 2L);
            Stream.of(1L).map(id -> members.findById(id)).toList();
            return members.findById(1L);
        }
    }
}

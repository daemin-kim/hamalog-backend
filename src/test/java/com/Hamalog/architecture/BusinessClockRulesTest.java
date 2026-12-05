package com.Hamalog.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static org.assertj.core.api.Assertions.assertThat;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.AccessTarget.CodeUnitAccessTarget;
import com.tngtech.archunit.core.domain.JavaAccess;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 업무 코드가 시스템 시계를 직접 읽지 않는지 (업무 시각 = 앱 Clock 빈 / AppClock)
 *
 * <p>domain·service·controller·dto 에서 {@code LocalDateTime.now()}·{@code LocalDate.now()}·{@code Instant.now()}·
 * {@code System.currentTimeMillis()}·{@code new Date()}·{@code Clock.systemUTC()} 처럼 Clock 인자 없이 현재 시각을 읽으면 실패한다.
 * 서비스는 주입받은 Clock({@code LocalDateTime.now(clock)}), 엔티티는 {@code AppClock.now()} 를 쓴다.
 *
 * <p>인프라 시각(실제 시각이어야 하는 곳)만 아래 허용 목록에 이유와 함께 둔다. 로컬 개발 시계({@code /dev/clock})로
 * 업무 시각을 옮겨도 토큰·세션·잠금이 만료되거나 풀리지 않아야 하기 때문이다. 새 항목은 정말 인프라 시각일 때만 더한다.
 */
@DisplayName("업무 시각 규칙 테스트 (시스템 시계 직접 읽기 금지)")
class BusinessClockRulesTest {

    /** 검사하는 업무 계층 */
    private static final String[] BUSINESS_PACKAGES = {
        "com.Hamalog.domain..", "com.Hamalog.service..", "com.Hamalog.controller..", "com.Hamalog.dto.."
    };

    /** 실제 시각을 그대로 쓰는 인프라 클래스 (중첩 클래스 포함) → 이유 */
    static final Map<String, String> INFRA_TIME_ALLOW_LIST = Map.ofEntries(
            Map.entry("com.Hamalog.domain.security.LoginHistory",
                    "로그인 기록·세션 행: 세션 만료(expiresAt)가 refresh token 만료와 같은 실제 시각"),
            Map.entry("com.Hamalog.domain.security.RefreshToken", "refresh token 만료·재사용 감지 시각"),
            Map.entry("com.Hamalog.service.auth.LoginHistoryService", "로그인 기록 보관 기간·최근 실패 횟수 (보안 감사)"),
            Map.entry("com.Hamalog.service.auth.LoginSessionService", "세션 시작·로테이션·종료, refresh token 만료 계산"),
            Map.entry("com.Hamalog.service.security.RefreshTokenService", "만료된 refresh token 정리"),
            Map.entry("com.Hamalog.service.security.LoginAttemptService", "로그인 실패 잠금 창"),
            Map.entry("com.Hamalog.service.security.RateLimitingService", "요청 제한 창"),
            Map.entry("com.Hamalog.service.auth.AccountRestoreTokenStore", "탈퇴 복구 토큰 TTL"),
            Map.entry("com.Hamalog.service.alert.DiscordAlertService", "장애 알림 시각·알림 제한"),
            Map.entry("com.Hamalog.service.oauth2.AppleTokenVerifier", "Apple identity token exp/iat 검증·공개키 재조회 간격"),
            Map.entry("com.Hamalog.service.oauth2.GoogleIdTokenVerifier", "Google ID 토큰 exp/iat 검증·공개키 캐시(max-age)·재조회 간격"),
            Map.entry("com.Hamalog.controller.auth.CsrfController", "CSRF 토큰 응답의 서버 시각 (토큰 만료와 같은 실제 시각)"));

    private static final Set<String> TIME_TYPES = Set.of(
            "java.time.LocalDateTime", "java.time.LocalDate", "java.time.LocalTime", "java.time.Instant",
            "java.time.ZonedDateTime", "java.time.OffsetDateTime", "java.time.OffsetTime",
            "java.time.Year", "java.time.YearMonth", "java.time.MonthDay");

    private static final Set<String> SYSTEM_CLOCK_FACTORIES = Set.of("systemUTC", "systemDefaultZone", "system");

    private static JavaClasses importedClasses;

    @BeforeAll
    static void importClasses() {
        importedClasses = new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages("com.Hamalog");
    }

    @Test
    @DisplayName("domain·service·controller·dto 는 Clock 없이 현재 시각을 읽지 않는다 (인프라 허용 목록 제외)")
    void businessCodeUsesAppClock() {
        classes()
                .that().resideInAnyPackage(BUSINESS_PACKAGES)
                .and(DescribedPredicate.not(allowListed()))
                .should(notReadSystemTimeDirectly())
                .because("업무 시각은 주입받은 Clock(서비스) 또는 AppClock(엔티티)으로 읽어야 테스트 고정 시계·로컬 개발 시계와 맞는다")
                .check(importedClasses);
    }

    @Test
    @DisplayName("허용 목록의 클래스는 아직 있고 실제로 시스템 시계를 읽는다 (옮겼으면 목록에서 지운다)")
    void allowListIsNotStale() {
        for (String className : INFRA_TIME_ALLOW_LIST.keySet()) {
            assertThat(importedClasses.contain(className)).as("허용 목록 클래스 %s 가 없다", className).isTrue();
            boolean readsSystemTime = importedClasses.stream()
                    .filter(javaClass -> isSameOrNested(javaClass, className))
                    .flatMap(javaClass -> javaClass.getAccessesFromSelf().stream())
                    .anyMatch(BusinessClockRulesTest::isSystemTimeRead);
            assertThat(readsSystemTime).as("%s 는 더 이상 시스템 시계를 읽지 않는다 → 허용 목록에서 지운다", className).isTrue();
        }
    }

    @Test
    @DisplayName("규칙이 잡아야 할 호출을 실제로 잡는다 (LocalDateTime.now()·System.currentTimeMillis()·new Date())")
    void ruleDetectsDirectReads() {
        JavaClasses sample = new ClassFileImporter().importClasses(DirectTimeReads.class);
        List<String> detected = sample.get(DirectTimeReads.class).getAccessesFromSelf().stream()
                .filter(BusinessClockRulesTest::isSystemTimeRead)
                .map(access -> access.getTarget().getOwner().getSimpleName() + "." + access.getTarget().getName())
                .toList();

        assertThat(detected).contains("LocalDateTime.now", "LocalDate.now", "Instant.now", "System.currentTimeMillis",
                "Date.<init>", "Clock.systemUTC");
        assertThat(detected).as("Clock 을 넘긴 호출은 통과").hasSize(6);
    }

    private static DescribedPredicate<JavaClass> allowListed() {
        return DescribedPredicate.describe("are on the infra-time allow-list",
                javaClass -> INFRA_TIME_ALLOW_LIST.keySet().stream().anyMatch(name -> isSameOrNested(javaClass, name)));
    }

    private static boolean isSameOrNested(JavaClass javaClass, String className) {
        return javaClass.getName().equals(className) || javaClass.getName().startsWith(className + "$");
    }

    private static ArchCondition<JavaClass> notReadSystemTimeDirectly() {
        return new ArchCondition<>("not read the system clock directly") {
            @Override
            public void check(JavaClass javaClass, ConditionEvents events) {
                for (JavaAccess<?> access : javaClass.getAccessesFromSelf()) {
                    if (isSystemTimeRead(access)) {
                        events.add(SimpleConditionEvent.violated(access, access.getDescription()));
                    }
                }
            }
        };
    }

    /** Clock 인자 없이 현재 시각을 읽는 호출·메서드 참조인지 */
    static boolean isSystemTimeRead(JavaAccess<?> access) {
        if (!(access.getTarget() instanceof CodeUnitAccessTarget target)) {
            return false;
        }
        String owner = target.getOwner().getName();
        String name = target.getName();
        List<String> parameterTypes = target.getRawParameterTypes().stream().map(JavaClass::getName).toList();
        if (TIME_TYPES.contains(owner) && name.equals("now")) {
            return !parameterTypes.contains("java.time.Clock");
        }
        if (owner.equals("java.time.Clock")) {
            return SYSTEM_CLOCK_FACTORIES.contains(name);
        }
        if (owner.equals("java.lang.System")) {
            return name.equals("currentTimeMillis");
        }
        return owner.equals("java.util.Date") && name.equals("<init>") && parameterTypes.isEmpty();
    }

    /** 규칙 자체를 확인하는 표본 (실제 코드에 쓰지 말 것) */
    @SuppressWarnings("unused")
    static class DirectTimeReads {

        void reads(java.time.Clock clock) {
            java.time.LocalDateTime.now();
            java.time.LocalDate.now();
            java.time.Instant.now();
            System.currentTimeMillis();
            new java.util.Date();
            java.time.Clock.systemUTC();
            // 통과해야 하는 호출
            java.time.LocalDateTime.now(clock);
            java.time.LocalDate.now(clock);
            clock.instant();
            new java.util.Date(0L);
        }
    }
}

# 🏷️ Hamalog 커스텀 어노테이션 가이드

> 이 문서는 Hamalog 프로젝트에서 사용하는 커스텀 어노테이션의 사용법을 설명합니다.
> AI 코드 생성 시 이 문서를 참조하여 선언적 패턴을 적용할 수 있습니다.

---

## 📋 목차

0. [@CurrentMemberId / @CurrentSessionId](#0-currentmemberid--currentsessionid)
1. [리소스 소유권 (어노테이션 없음)](#1-리소스-소유권-어노테이션-없음)
2. [@Cacheable / @CacheEvict](#2-cacheable--cacheevict)
3. [새 어노테이션 추가 가이드](#3-새-어노테이션-추가-가이드)

---

## 0. @CurrentMemberId / @CurrentSessionId

로그인한 회원 ID(`Long`)·이 요청의 세션 ID(`String`, access token 의 `sid`)를 컨트롤러 인자로 받는다
(`security/CurrentPrincipalArgumentResolver`, `WebMvcConfig` 에 등록). 인증 주체가 없으면 401 UNAUTHORIZED, OpenAPI 에는 보이지 않는다.

```java
@GetMapping                       // GET /mood-diary - 회원 ID 를 경로에 넣지 않는다
public ResponseEntity<MoodDiaryListResponse> getMyMoodDiaries(@CurrentMemberId Long memberId, ...) {
    return ResponseEntity.ok(moodDiaryService.getMoodDiariesByMember(memberId, page, size));
}
```

- 컨트롤러 테스트(standalone MockMvc)는 `TestPrincipals.resolver()` 를 등록하고 `TestPrincipals.signIn(1L)` 로 SecurityContext 를 채운다.
- 요청 DTO 에 회원 ID 필드를 두지 않는다. 옛 앱이 본문에 `memberId` 를 보내도 Jackson 이 모르는 필드로 무시한다
  (Spring Boot 기본 `FAIL_ON_UNKNOWN_PROPERTIES=false`). 옛 별칭 기간에 쓰던 `RequestedMemberIds` 는 2026-11-30 에 없앴다.

---

## 1. 리소스 소유권 (어노테이션 없음)

`@RequireResourceOwnership` + `ResourceOwnershipAspect` 는 2026-12 에 없앴다. 컨트롤러와 서비스에 둘 다 붙어 요청마다 소유권 쿼리를
두세 번 더 했고, 일괄 API·사진 복사·복용 시각 등은 애스펙트가 못 덮어 따로 비교하고 있었다.

이제 소유권은 **서비스의 회원 범위 조회 한 번**이다 — 컨트롤러는 `@CurrentMemberId` 를 넘기고, 서비스는
`findBy<Entity>IdAndMember_MemberId` 처럼 회원 ID 를 조건에 넣어 찾는다. 없거나 남의 것이면 같은 404 `*_NOT_FOUND`.

```java
@DeleteMapping("/{medication-schedule-id}")
public ResponseEntity<Void> deleteMedicationSchedule(
        @PathVariable("medication-schedule-id") Long medicationScheduleId, @CurrentMemberId Long memberId) {
    medicationScheduleService.deleteMedicationSchedule(memberId, medicationScheduleId);   // 서비스가 회원 범위로 찾는다
    return ResponseEntity.noContent().build();
}
```

- 규칙·리소스별 저장소 메서드: [보안 패턴 3장](./SECURITY-PATTERNS.md#3-리소스-소유권-검증), [코딩 컨벤션 2.4.2](../CODING-CONVENTIONS.md)
- 강제: `MemberScopedLookupRulesTest`(ArchUnit) — 저장소 밖에서 회원 소유 엔티티를 ID 만으로 읽으면 실패
- 테스트: `CrossMemberAccessE2ETest` — 다른 회원의 ID 는 없는 ID 와 같은 404, 데이터 그대로

---

## 2. @Cacheable / @CacheEvict

### 2.1 개요

Spring Cache + Redis를 사용한 캐싱 어노테이션입니다. 메서드 결과를 캐시하거나 캐시를 무효화합니다.

### 2.2 사용법

#### 캐시 저장

```java
@Cacheable(value = "memberProfile", key = "#memberId", ttl = 3600)
public MemberProfileResponse getProfile(Long memberId) {
    return memberRepository.findById(memberId)
        .map(MemberProfileResponse::from)
        .orElseThrow(ErrorCode.MEMBER_NOT_FOUND::toException);
}
```

#### 캐시 무효화

```java
@CacheEvict(value = "memberProfile", key = "#memberId")
@Transactional(rollbackFor = {Exception.class})
public MemberProfileResponse updateProfile(Long memberId, ProfileUpdateRequest request) {
    Member member = memberRepository.findById(memberId)
        .orElseThrow(ErrorCode.MEMBER_NOT_FOUND::toException);
    member.updateProfile(request);
    return MemberProfileResponse.from(member);
}
```

#### 다중 키 캐시

```java
@Cacheable(value = "medicationStats", key = "'member:' + #memberId + ':year:' + #year")
public MedicationStatsResponse getYearlyStats(Long memberId, int year) {
    // ...
}
```

### 2.3 캐시 네이밍 규칙

| 캐시명 | 용도 | TTL |
|--------|------|-----|
| `memberProfile` | 회원 프로필 | 1시간 |
| `memberCache` | 회원 정보 (인증용) | 5분 |
| `medicationStats` | 복약 통계 | 30분 |
| `diaryStats` | 일기 통계 | 30분 |

### 2.4 주의사항

- ⚠️ 캐시 키는 고유해야 함 (memberId + 조건 조합)
- ⚠️ 데이터 변경 시 반드시 `@CacheEvict` 적용
- ⚠️ 복잡한 객체 캐싱 시 직렬화 고려

---

## 3. 새 어노테이션 추가 가이드

### 3.1 어노테이션 정의

```java
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface MyCustomAnnotation {
    String value() default "";
    int timeout() default 5000;
}
```

### 3.2 Aspect 구현

```java
@Slf4j
@Aspect
@Component
@Order(10)  // 실행 순서
public class MyCustomAspect {

    @Around("@annotation(myAnnotation)")
    public Object around(ProceedingJoinPoint joinPoint, MyCustomAnnotation myAnnotation) 
            throws Throwable {
        // Before logic
        log.info("Before: {}", myAnnotation.value());
        
        try {
            Object result = joinPoint.proceed();
            // After returning logic
            return result;
        } catch (Exception e) {
            // After throwing logic
            throw e;
        } finally {
            // After logic
        }
    }
}
```

### 3.3 테스트

```java
@SpringBootTest
class MyCustomAspectTest {

    @Autowired
    private TestService testService;

    @Test
    @DisplayName("커스텀 어노테이션이 정상 동작한다")
    void customAnnotationWorks() {
        // given & when
        testService.methodWithAnnotation();
        
        // then - 로그 확인 또는 동작 검증
    }
}
```

---

## 📚 관련 문서

- [에러 처리 패턴](./ERROR-HANDLING.md)
- [보안 패턴](./SECURITY-PATTERNS.md)
- [캐싱 패턴](./CACHING-PATTERNS.md)
- [코딩 컨벤션](../CODING-CONVENTIONS.md)

---

> 📝 최종 업데이트: 2026년 12월 1일 (@RequireResourceOwnership 삭제)


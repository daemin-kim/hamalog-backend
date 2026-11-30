# 🏷️ Hamalog 커스텀 어노테이션 가이드

> 이 문서는 Hamalog 프로젝트에서 사용하는 커스텀 어노테이션의 사용법을 설명합니다.
> AI 코드 생성 시 이 문서를 참조하여 선언적 패턴을 적용할 수 있습니다.

---

## 📋 목차

0. [@CurrentMemberId / @CurrentSessionId](#0-currentmemberid--currentsessionid)
1. [@RequireResourceOwnership](#1-requireresourceownership)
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

## 1. @RequireResourceOwnership

### 1.1 개요

리소스 소유권을 AOP로 검증하는 어노테이션입니다. 메서드 실행 전에 현재 인증된 사용자가 해당 리소스의 소유자인지 자동으로 검증합니다.

### 1.2 위치

```
src/main/java/com/Hamalog/security/annotation/RequireResourceOwnership.java
```

### 1.3 지원 리소스 타입

| ResourceType | 설명 | 검증 방식 |
|--------------|------|-----------|
| `MEDICATION_RECORD` | 복약 기록 | 기록 → 스케줄 → 회원 |
| `MEDICATION_SCHEDULE` | 복약 스케줄 | 스케줄 → 회원 |
| `MOOD_DIARY` | 마음 일기 | 일기 → 회원 |

> 회원 ID 자체를 받는 종류(`MEMBER`·`MEDICATION_SCHEDULE_BY_MEMBER`·`MOOD_DIARY_BY_MEMBER`)는 회원 ID 를 경로에 넣던 옛 경로와 함께
> 2026-11-30 에 없앴다. "내 것" 목록·통계는 `@CurrentMemberId` 로 받고, 소유권 검사는 **다른 리소스 ID** 를 받을 때만 쓴다.

### 1.4 사용법

#### 기본 사용

```java
@GetMapping("/{id}")
@RequireResourceOwnership(
    resourceType = ResourceType.MEDICATION_SCHEDULE,
    paramName = "id"
)
public ResponseEntity<MedicationScheduleResponse> getById(@PathVariable Long id) {
    return ResponseEntity.ok(medicationScheduleService.findById(id));
}
```

#### 요청 본문의 리소스 ID 검증 (`REQUEST_BODY`)

```java
// MedicationRecordController - 본문의 스케줄 ID 가 내 스케줄인지
@PostMapping
@RequireResourceOwnership(
    resourceType = ResourceType.MEDICATION_SCHEDULE,
    paramName = "medicationRecordCreateRequest",
    source = ParameterSource.REQUEST_BODY,
    bodyField = "medicationScheduleId"
)
public ResponseEntity<MedicationRecordResponse> createMedicationRecord(
    @Valid @RequestBody MedicationRecordCreateRequest request
) { ... }
```

#### 서비스 레이어에서 사용

```java
// MedicationRecordService - 서비스 메서드에도 붙일 수 있다 (파라미터 이름으로 ID 를 찾음)
@RequireResourceOwnership(
    resourceType = ResourceType.MEDICATION_RECORD,
    paramName = "medicationRecordId"
)
public MedicationRecord getMedicationRecord(Long medicationRecordId) { ... }
```

> 소유권 검사용 메서드(`isOwnerOfSchedule` 등)에는 `@RequireResourceOwnership` 을 붙이지 않는다 — 애스펙트가 그 메서드를 부르므로 무한 재귀가 된다.

### 1.5 속성

| 속성 | 타입 | 필수 | 기본값 | 설명 |
|------|------|------|--------|------|
| `resourceType` | ResourceType | ✅ | - | 검증할 리소스 타입 |
| `paramName` | String | ✅ | - | 리소스 ID를 가져올 파라미터명 |
| `source` | ParameterSource | ❌ | PATH_VARIABLE | 파라미터 추출 전략 |
| `strategy` | OwnershipStrategy | ❌ | DIRECT | 소유권 검증 전략 |
| `bodyField` | String | ❌ | "" | REQUEST_BODY 사용 시 추출할 필드명 |
| `errorStatus` | int | ❌ | 403 | 인가 실패 시 HTTP 상태 코드 |
| `errorMessage` | String | ❌ | "접근 권한이 없습니다." | 인가 실패 시 에러 메시지 |

### 1.6 동작 원리

```
1. 메서드 호출 전 AOP Aspect 실행
2. SecurityContext에서 현재 인증된 사용자 ID 추출
3. paramName으로 지정된 파라미터에서 리소스 ID 추출
4. resourceType에 따라 DB에서 리소스 조회
5. 리소스 소유자와 현재 사용자 비교
6. 불일치 시 ErrorCode.FORBIDDEN 예외 발생
7. 일치 시 원래 메서드 실행
```

### 1.7 주의사항

- ⚠️ 인증되지 않은 요청에서는 동작하지 않음 (Spring Security 필터에서 먼저 차단)
- ⚠️ 리소스가 존재하지 않으면 NOT_FOUND 예외 발생
- ⚠️ 테스트 시 `@WithMockUser` 또는 `SecurityContext` 설정 필요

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

> 📝 최종 업데이트: 2026년 1월 5일


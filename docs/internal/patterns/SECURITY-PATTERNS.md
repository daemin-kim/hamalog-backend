# 🔐 Hamalog 보안 패턴

> 이 문서는 Hamalog 프로젝트의 보안 패턴과 구현 방법을 설명합니다.
> 모든 API는 이 보안 패턴을 따라 구현되어야 합니다.

---

## 📋 목차

1. [인증 아키텍처](#1-인증-아키텍처)
2. [JWT + CSRF 이중 보호](#2-jwt--csrf-이중-보호)
3. [리소스 소유권 검증](#3-리소스-소유권-검증)
4. [Rate Limiting](#4-rate-limiting)
5. [민감 데이터 암호화](#5-민감-데이터-암호화)
6. [보안 헤더](#6-보안-헤더)
7. [API 보안 체크리스트](#7-api-보안-체크리스트)

---

## 1. 인증 아키텍처

### 1.1 전체 흐름

```
┌─────────────────────────────────────────────────────────────────┐
│                         Client (SPA)                             │
│  1. 로그인 요청 (loginId, password)                              │
│  2. Access Token + Refresh Token + CSRF Token 수신               │
│  3. API 요청 시 Authorization + X-CSRF-TOKEN 헤더 포함           │
└─────────────────────────────────────────────────────────────────┘
                                 ↓
┌─────────────────────────────────────────────────────────────────┐
│                      Spring Security Filter Chain                │
│  ┌─────────────┐  ┌─────────────┐  ┌─────────────────────────┐  │
│  │ CORS Filter │→ │ CSRF Filter │→ │ JWT Authentication      │  │
│  │             │  │ (Redis)     │  │ Filter                  │  │
│  └─────────────┘  └─────────────┘  └─────────────────────────┘  │
└─────────────────────────────────────────────────────────────────┘
                                 ↓
┌─────────────────────────────────────────────────────────────────┐
│                         Controller                               │
│  @CurrentMemberId → 서비스에 회원 ID 를 넘긴다                    │
└─────────────────────────────────────────────────────────────────┘
                                 ↓
┌─────────────────────────────────────────────────────────────────┐
│                          Service                                 │
│  회원 범위 조회 (…AndMember_MemberId) → 없거나 남의 것 = 같은 404 │
└─────────────────────────────────────────────────────────────────┘
```

### 1.2 인증 제외 경로

```java
// SecurityConfig.java
.authorizeHttpRequests(auth -> auth
    // 인증 없이 접근 가능
    .requestMatchers("/api/auth/login", "/api/auth/register").permitAll()
    .requestMatchers("/api/auth/refresh").permitAll()
    .requestMatchers("/api/oauth2/**").permitAll()
    .requestMatchers("/actuator/health").permitAll()
    .requestMatchers("/swagger-ui/**", "/v3/api-docs/**").permitAll()
    
    // 그 외 모든 요청은 인증 필요
    .anyRequest().authenticated()
)
```

---

## 2. JWT + CSRF 이중 보호

### 2.1 왜 이중 보호인가?

| 공격 유형 | JWT만 | JWT + CSRF |
|-----------|-------|------------|
| XSS (스크립트 삽입) | ⚠️ 토큰 탈취 가능 | ⚠️ 토큰 탈취 가능 |
| CSRF (교차 사이트 요청) | ✅ 헤더 필요 | ✅ 헤더 필요 |
| 세션 고정 | ✅ Stateless | ✅ Stateless |
| 토큰 재사용 | ⚠️ 가능 | ✅ CSRF 토큰 만료 |

### 2.2 토큰 구조

#### Access Token (JWT)
```
Header: { "alg": "HS512", "typ": "JWT" }
Payload: {
    "sub": "loginId",
    "memberId": 123,
    "iat": 1703404800,
    "exp": 1703408400  // 1시간
}
Signature: HMACSHA512(header + payload, secret)
```

#### Refresh Token
```
- Redis 저장 (key: "refresh:memberId:tokenId")
- TTL: 7일
- Rotation: 사용 시 새 토큰 발급
```

#### CSRF Token
```
- Redis 저장 (key: "csrf:memberId")
- TTL: 1시간 (Access Token과 동일)
- 요청마다 X-CSRF-TOKEN 헤더로 전송
```

### 2.3 구현 코드

```java
// 로그인 응답
@PostMapping("/login")
public ResponseEntity<LoginResponse> login(@Valid @RequestBody LoginRequest request) {
    AuthTokens tokens = authService.login(request);
    
    return ResponseEntity.ok()
        .header("X-CSRF-TOKEN", tokens.csrfToken())
        .body(new LoginResponse(
            tokens.accessToken(),
            tokens.refreshToken(),
            tokens.expiresIn()
        ));
}

// API 요청 시 클라이언트
fetch('/api/medication-schedule', {
    method: 'POST',
    headers: {
        'Authorization': 'Bearer ' + accessToken,
        'X-CSRF-TOKEN': csrfToken,
        'Content-Type': 'application/json'
    },
    body: JSON.stringify(data)
});
```

### 2.4 토큰 갱신

```java
@PostMapping("/refresh")
public ResponseEntity<TokenRefreshResponse> refresh(
    @RequestHeader("X-Refresh-Token") String refreshToken
) {
    // 1. Refresh Token 검증 (Redis 확인)
    // 2. 새 Access Token 발급
    // 3. Refresh Token Rotation (선택)
    // 4. 새 CSRF Token 발급
    
    AuthTokens newTokens = authService.refresh(refreshToken);
    
    return ResponseEntity.ok()
        .header("X-CSRF-TOKEN", newTokens.csrfToken())
        .body(new TokenRefreshResponse(newTokens.accessToken()));
}
```

---

## 3. 리소스 소유권 검증

정책(2026-11-30): **다른 회원의 리소스 ID 는 없는 ID 와 같은 404 `*_NOT_FOUND`** — 403 이면 남의 ID 가 있는지 드러난다.

### 3.1 서비스의 회원 범위 조회

소유권은 서비스가 회원 ID 를 조건에 넣은 저장소 메서드로 **한 번에** 찾아 확인한다. 비면 그 리소스의 NotFound 예외.

```java
// 컨트롤러: 회원 ID 를 넘기기만 한다
@GetMapping("/{medication-schedule-id}")
public ResponseEntity<MedicationScheduleResponse> getMedicationScheduleById(
        @PathVariable("medication-schedule-id") Long medicationScheduleId, @CurrentMemberId Long memberId) {
    return ResponseEntity.ok(toResponse(medicationScheduleService.getMedicationSchedule(memberId, medicationScheduleId)));
}

// 서비스: 쿼리 1번 - 없거나 남의 것이면 같은 404
private MedicationSchedule findOwnedSchedule(Long memberId, Long scheduleId) {
    return medicationScheduleRepository.findByMedicationScheduleIdAndMember_MemberId(scheduleId, memberId)
            .orElseThrow(MedicationScheduleNotFoundException::new);
}
```

### 3.2 규칙

1. 서비스 메서드가 `memberId` 를 받는다 (`@CurrentMemberId` 에서). 경로·쿼리·본문의 회원 ID 는 쓰지 않는다 (3.4).
2. 회원 범위 메서드(`findBy<Entity>IdAndMember_MemberId`, 기록·시각은 스케줄의 회원 JOIN)로 찾는다. 이름에 `MemberId` 를 넣는다.
3. `findById` 뒤에 `getMember().getMemberId()` 를 비교하지 않는다. 컨트롤러·서비스 양쪽에서 확인하지 않는다.
4. 소유권을 본문 검증보다 먼저 본다 (남의 ID + 잘못된 본문 → 400 이 아니라 404). 파일 저장도 소유권 확인 뒤.
5. 일괄 API 는 IN 조회 한 번 → 개수가 모자라면 아무것도 바꾸기 전에 404.

### 3.3 리소스별 조회

| 리소스 | 저장소 메서드 | 404 |
|--------|---------------|-----|
| 복약 스케줄 (사진·시각 목록·기록 목록·회차 포함) | `MedicationScheduleRepository.findByMedicationScheduleIdAndMember_MemberId` · `existsBy…` · `findByIdAndMemberIdForUpdate` · `findAllByMedicationScheduleIdInAndMember_MemberId` | `SCHEDULE_NOT_FOUND` |
| 복약 기록 | `MedicationRecordRepository.findByMedicationRecordIdAndMedicationSchedule_Member_MemberId` · `findAllByMedicationRecordIdIn…` | `RECORD_NOT_FOUND` |
| 복용 시각 | `MedicationTimeRepository.findByIdAndMemberIdWithSchedule` · (내 스케줄 아래) `findByMedicationTimeIdAndMedicationSchedule_MedicationScheduleId` | `TIME_NOT_FOUND` |
| 마음 일기 | `MoodDiaryRepository.findByIdAndMemberId` | `MOOD_DIARY_NOT_FOUND` |
| 증상 기록 | `SideEffectRecordRepository.findByIdAndMemberId` | `SIDE_EFFECT_NOT_FOUND` |
| my 증상 (카탈로그) | `SideEffectRepository.findById(…)` + `isAccessibleBy(memberId)` (시스템 증상은 모두 공용) | `SIDE_EFFECT_NOT_FOUND` |
| 수면 기록 | `SleepRecordRepository.findBySleepRecordIdAndMember_MemberId` | `SLEEP_RECORD_NOT_FOUND` |
| 복약 그룹 | `MedicationScheduleGroupRepository.findByMedicationScheduleGroupIdAndMember_MemberId` | `MEDICATION_GROUP_NOT_FOUND` |
| 로그인 세션 | `LoginHistoryRepository.findBySessionIdAndMember_MemberId` | `SESSION_NOT_FOUND` |

`MemberScopedLookupRulesTest`(ArchUnit) 가 저장소 밖에서 회원 소유 엔티티 저장소를 ID 만으로 읽으면(`findById`·`existsById`·
`findAllById`·`getReferenceById`·`deleteById`, `MemberId` 없는 `findById…` 맞춤 메서드) 실패한다.
예전 `@RequireResourceOwnership` + `ResourceOwnershipAspect`(컨트롤러와 서비스에 둘 다 붙어 요청마다 소유권 쿼리를 두세 번 더 했다)는
2026-12 에 회원 범위 조회로 바꾸고 지웠다.

### 3.4 로그인한 회원 (`@CurrentMemberId`)

회원 ID 를 받는 API 는 경로·쿼리·본문 대신 인증 주체에서 꺼낸다 (`@CurrentMemberId Long memberId`,
`CurrentPrincipalArgumentResolver`). "남의 회원 ID 를 넣어 본다" 공격면이 없어진다. 회원 ID 를 경로에 받던 옛 경로
(`@RequireResourceOwnership(MEMBER / *_BY_MEMBER)` 별칭)는 앱 이전을 확인한 뒤 2026-11-30 에 지웠다 — 이제 404
([API 명세 이전 표](../../shared/API-specification.md#app-api-migration)). 본문의 옛 `memberId`·쿼리의 옛 `userId` 는 모르는 값이라 무시된다.

### 3.5 테스트

`CrossMemberAccessE2ETest` 가 리소스 ID 를 받는 모든 API 를 회원 B 가 A 의 ID 로 불러, 없는 ID 로 부른 것과 같은 404 code·message 이고
A 의 데이터가 그대로인지 (테스트 트랜잭션 없이) 확인한다. 새 API 는 여기에 더한다.

---

## 4. Rate Limiting

> ✅ **구현 완료** - Redis 기반 Rate Limiting 및 Brute Force IP 차단 기능이 구현되어 있습니다.

### 4.1 Rate Limiting 구현

`RateLimitingService`와 `RateLimitingFilter`를 통해 Redis 기반 Sliding Window 알고리즘으로 구현되어 있습니다.

| 엔드포인트 | 제한 | 기준 |
|------------|------|------|
| `/api/auth/**` | 5회/분, 20회/시간 | IP |
| 일반 API | 60회/분, 1000회/시간 | IP |

### 4.2 Brute Force IP 차단

> ⚠️ 2026-11-29: `SecurityEventMonitor` 는 제거됐습니다 — Redis 에 차단 키(`blocked_ip:`)를 쓰기만 하고 읽는 곳이 없어 실제로는 아무것도 차단하지 않았습니다. 아래는 당시 기록입니다.

`SecurityEventMonitor`에서 인증 실패 횟수를 추적하고, 임계값 초과 시 자동으로 IP를 차단합니다.

```java
// SecurityEventMonitor.java
private static final int MAX_LOGIN_FAILURES = 5;      // 경고 시작
private static final int BRUTE_FORCE_THRESHOLD = 10;  // IP 차단
private static final Duration FAILURE_WINDOW = Duration.ofMinutes(15);

// Brute Force 감지 시 1시간 동안 IP 차단
private void blockIpAddress(String clientIp, Duration duration) {
    String blockKey = "blocked_ip:" + clientIp;
    redisTemplate.opsForValue().set(blockKey, "BRUTE_FORCE", duration);
    log.info("IP {} blocked for {} due to brute force attack", clientIp, duration);
}

// IP 차단 여부 확인
public boolean isIpBlocked(String clientIp) {
    String blockKey = "blocked_ip:" + clientIp;
    return Boolean.TRUE.equals(redisTemplate.hasKey(blockKey));
}
```

### 4.3 리스크 레벨 판단

| 실패 횟수 | 리스크 레벨 | 조치 |
|-----------|-------------|------|
| 1-2회 | LOW | 로그만 기록 |
| 3-4회 | MEDIUM | 경고 로그 |
| 5-9회 | HIGH | 에러 로그, 모니터링 알림 |
| 10회 이상 | CRITICAL | IP 1시간 차단, 보안 이벤트 발행 |

### 4.4 응답 헤더

```
X-RateLimit-Limit: 60
X-RateLimit-Remaining: 55
X-RateLimit-Reset: 1703404860
```

---

## 5. 민감 데이터 암호화

### 5.1 암호화 대상

| 데이터 | 암호화 방식 | 저장 위치 |
|--------|-------------|-----------|
| 비밀번호 | BCrypt (단방향) | DB |
| Refresh Token | UUID (Redis TTL) | Redis |
| 마음 일기 내용 | AES-256 (양방향) | DB |
| 부작용 상세 | AES-256 (양방향) | DB |

### 5.2 AES 암호화 서비스

```java
@Service
public class EncryptionService {

    @Value("${app.encryption.key}")
    private String encryptionKey;
    
    public String encrypt(String plainText) {
        // AES-256-GCM 암호화
    }
    
    public String decrypt(String cipherText) {
        // AES-256-GCM 복호화
    }
}
```

### 5.3 Entity 적용

```java
@Entity
public class MoodDiary {
    
    @Column(columnDefinition = "TEXT")
    @Convert(converter = EncryptedStringConverter.class)
    private String content;  // 자동 암/복호화
}
```

---

## 6. 보안 헤더

### 6.1 SecurityConfig 설정

```java
.headers(headers -> headers
    .contentSecurityPolicy(csp -> csp
        .policyDirectives("default-src 'self'; script-src 'self'"))
    .frameOptions(frame -> frame.deny())
    .xssProtection(xss -> xss.enable())
    .contentTypeOptions(Customizer.withDefaults())
    .referrerPolicy(referrer -> referrer
        .policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN))
)
```

### 6.2 응답 헤더

```
X-Content-Type-Options: nosniff
X-Frame-Options: DENY
X-XSS-Protection: 1; mode=block
Referrer-Policy: strict-origin-when-cross-origin
Content-Security-Policy: default-src 'self'
```

---

## 7. API 보안 체크리스트

### 7.1 새 API 추가 시 체크리스트

- [ ] 인증 필요 여부 확인 (`SecurityConfig`에 제외 경로 추가?)
- [ ] 리소스 ID 를 받으면 서비스가 회원 범위로 찾기 (`findBy…AndMember_MemberId`, 없거나 남의 것 → 같은 404)
- [ ] `CrossMemberAccessE2ETest` 에 다른 회원 → 404·데이터 그대로 테스트 추가
- [ ] `@Valid` 적용 (요청 DTO 검증)
- [ ] 민감 데이터 로깅 제외 (`@NoLogging` 또는 마스킹)
- [ ] 에러 메시지에 민감 정보 미포함

### 7.2 코드 리뷰 체크리스트

```java
// ❌ 잘못된 예 - ID 만으로 읽고 나서 비교 (쿼리 2번, 비교를 빠뜨리기 쉽다, 남의 것에 403 을 주기 쉽다)
MedicationSchedule schedule = scheduleRepository.findById(id).orElseThrow(MedicationScheduleNotFoundException::new);
if (!schedule.getMember().getMemberId().equals(memberId)) {
    throw new CustomException(ErrorCode.FORBIDDEN);
}

// ✅ 올바른 예 - 회원 범위로 한 번에 (없거나 남의 것 → 같은 404)
MedicationSchedule schedule = scheduleRepository.findByMedicationScheduleIdAndMember_MemberId(id, memberId)
        .orElseThrow(MedicationScheduleNotFoundException::new);
```

### 7.3 보안 테스트

```java
@Test
@DisplayName("GET 상세 → SCHEDULE_NOT_FOUND")
void read() throws Exception {
    // 회원 B 가 A 의 ID 로 부른 응답 = 없는 ID 로 부른 응답 (같은 404 code·message)
    assertNotFoundLikeMissing("SCHEDULE_NOT_FOUND", id -> get("/medication-schedule/{id}", id), scheduleA);
}
```

(`CrossMemberAccessE2ETest`)

---

## 📚 관련 문서

- [ADR-0002: JWT + CSRF 이중 보호](../adr/0002-jwt-csrf-dual-protection.md)
- [커스텀 어노테이션 가이드](./ANNOTATION-GUIDE.md)
- [에러 처리 패턴](./ERROR-HANDLING.md)

---

> 📝 최종 업데이트: 2026년 12월 1일 (소유권: 애스펙트 → 서비스의 회원 범위 조회)


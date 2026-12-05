# 🏥 Hamalog - 백엔드 포트폴리오

> ℹ️ 2026-12-01 이후 현재 코드: `@RequireResourceOwnership`·`ResourceOwnershipAspect`·`ResourceOwnershipValidator` 는 없앴고, 리소스 소유권은 서비스의 회원 범위 조회(`findBy<Entity>IdAndMember_MemberId`, 남의 ID = 없는 ID 와 같은 404 `*_NOT_FOUND`)로 한다 — ArchUnit `MemberScopedLookupRulesTest` 가 강제 ([보안 패턴 3장](internal/patterns/SECURITY-PATTERNS.md#3-리소스-소유권-검증)). 이 문서의 `@RequireResourceOwnership`·애스펙트 언급은 당시 기록이다.

> **헬스케어 복약 관리 시스템 백엔드 개발**
>
> 복약 스케줄, 마음 일기, 부작용 추적을 통합 관리하는 Spring Boot 기반 REST API 서버

[![Java 21](https://img.shields.io/badge/Java-21-orange?logo=openjdk)](https://openjdk.org/projects/jdk/21/)
[![Spring Boot 3.5.16](https://img.shields.io/badge/Spring%20Boot-3.5.16-brightgreen?logo=springboot)](https://spring.io/projects/spring-boot)
[![MySQL 8.0](https://img.shields.io/badge/MySQL-8.0-blue?logo=mysql)](https://www.mysql.com/)
[![Redis 7](https://img.shields.io/badge/Redis-7-red?logo=redis)](https://redis.io/)

---

## 📋 목차

1. [프로젝트 개요](#1-프로젝트-개요)
2. [핵심 담당 작업](#2-핵심-담당-작업)
3. [기술적 도전과 해결](#3-기술적-도전과-해결)
4. [아키텍처 하이라이트](#4-아키텍처-하이라이트)
5. [프로젝트 성과](#5-프로젝트-성과)
6. [배운 점과 성장](#6-배운-점과-성장)

---

## 1. 프로젝트 개요

### 1.1 프로젝트 소개

**Hamalog**는 환자의 복약 일정 관리, 복약 기록 추적, 부작용 모니터링, 마음 일기 작성을 지원하는 **헬스케어 백엔드 시스템**입니다. 의료 데이터의 민감성을 고려하여 **보안과 데이터 무결성**을 최우선으로 설계했습니다.

### 1.2 기술 스택

| 구분 | 기술 | 선택 이유 |
|------|------|----------|
| **Language** | Java 21 | Virtual Thread, Pattern Matching 등 최신 기능 활용 |
| **Framework** | Spring Boot 3.5.16 | 생산성, 생태계, 기업 표준 |
| **ORM** | Spring Data JPA + Hibernate | 객체 지향적 데이터 접근, 생산성 |
| **Database** | MySQL 8.0 | 안정성, ACID 보장, 의료 데이터 적합 |
| **Cache** | Redis 7 | 분산 캐시, 세션 관리, Rate Limiting |
| **Security** | Spring Security + JWT | Stateless 인증, 수평 확장 용이 |
| **Migration** | Flyway | 버전 관리형 스키마 마이그레이션 |
| **Container** | Docker + Docker Compose | 일관된 개발/배포 환경 |
| **Monitoring** | Micrometer + Prometheus | 메트릭 수집 및 모니터링 |
| **Testing** | JUnit 5 + Mockito + ArchUnit | 단위/통합/아키텍처 테스트 |

### 1.3 개발 기간 및 역할

| 항목 | 내용 |
|------|------|
| **개발 기간** | 2025.08 ~ 현재 (약 5개월) |
| **역할** | 백엔드 전담 개발 (1인) |
| **기여도** | 설계, 구현, 테스트, 배포, 문서화 100% |

---

## 2. 핵심 담당 작업

### 2.1 인증/보안 시스템 구축

> **JWT + CSRF 이중 보호**, **리소스 소유권 검증**, **Rate Limiting** 등 엔터프라이즈급 보안 체계 구현

| 기능 | 구현 내용 |
|------|----------|
| JWT 인증 | Access Token(15분) + Refresh Token(7일) 기반 Stateless 인증 |
| CSRF 방어 | Redis 기반 CSRF 토큰 관리 (60분 TTL) |
| Refresh Token Rotation | 토큰 사용 시 새 토큰 발급 + 기존 토큰 무효화 |
| Rate Limiting | Redis Sorted Set 기반 Sliding Window 알고리즘 |
| OAuth2 | 카카오 소셜 로그인 통합 |
| 세션 관리 | 다중 디바이스 로그인 이력 및 원격 세션 종료 |

### 2.2 복약 관리 도메인

> 복약 스케줄 CRUD, 알림 시간 관리, 복약 기록 추적, 이행률 통계

| 기능 | 구현 내용 |
|------|----------|
| 스케줄 관리 | 처방 정보, 복용 시간, 알람 타입 관리 |
| 이미지 업로드 | 약 사진 첨부 (Multipart, 5MB 제한) |
| 복약 기록 | 개별/배치 기록 생성 (최대 100건) |
| 통계 분석 | 일별/주별/월별 이행률, 누락 일자 추적 |
| 그룹 관리 | 스케줄 그룹화 (아침약, 저녁약 등) |

### 2.3 마음 일기 도메인

> 템플릿/자유 형식 일기, 기분 통계, 캘린더 조회

| 기능 | 구현 내용 |
|------|----------|
| 일기 작성 | 템플릿(4단계 질문) / 자유 형식 선택 |
| 하루 1회 제한 | 같은 날짜 중복 작성 방지 비즈니스 규칙 |
| 기분 통계 | 기분 분포, 연속 작성일, 작성률 분석 |
| 캘린더 뷰 | 월별 작성 현황 및 기분 타입 표시 |

### 2.4 부작용 추적 도메인

> 부작용 기록, 정도 평가, 최근 기록 캐싱

| 기능 | 구현 내용 |
|------|----------|
| 부작용 기록 | 다중 부작용 동시 기록 (정도 1-5단계) |
| 최근 조회 | Redis 캐시 기반 최근 5건 빠른 조회 |
| 목록/상세 | 페이지네이션, 상세 조회 |

### 2.5 알림 시스템

> Redis Stream 기반 비동기 메시지 큐, FCM 푸시 알림

> 2026-11-29: 알림을 앱의 기기 로컬 알림으로 바꾸면서 서버 푸시(FCM)·Redis Stream 큐는 제거됨 (ADR-0007 Superseded)

| 기능 | 구현 내용 |
|------|----------|
| 메시지 큐 | Redis Stream Producer/Consumer 패턴 (제거됨) |
| FCM 연동 | Firebase Cloud Messaging 푸시 알림 (제거됨) |
| 재시도/DLQ | 3회 재시도 후 Dead Letter Queue 적재 (제거됨) |
| Discord 알림 | DLQ 발생 시 운영팀 Webhook 알림 (제거됨) |
| 알림 설정 | 복약 알림, 일기 알림, 방해 금지 시간 (방해 금지는 제거됨) |

### 2.6 데이터 내보내기

> 사용자 데이터 JSON/CSV 내보내기 (GDPR 대응)

| 기능 | 구현 내용 |
|------|----------|
| JSON Export | 전체 데이터 구조화 내보내기 |
| CSV Export | 복약 기록 CSV (의사 상담용) |

---

## 3. 기술적 도전과 해결

### 3.1 SPA 환경에서의 CSRF 공격 방어

#### 🔴 문제 상황
JWT만으로는 CSRF(Cross-Site Request Forgery) 공격에 취약할 수 있습니다. 특히 쿠키에 토큰을 저장하는 경우, 악의적인 사이트에서 인증된 요청을 위조할 수 있습니다.

#### 🟢 적용 기술
**JWT + CSRF 이중 보호 패턴**을 채택했습니다.

```
┌─────────────────────────────────────────────────────────────────┐
│                         Client (SPA)                             │
│  1. CSRF 토큰 요청 (GET /auth/csrf-token)                        │
│  2. API 요청 시 Authorization + X-CSRF-TOKEN 헤더 포함           │
└─────────────────────────────────────────────────────────────────┘
                                 ↓
┌─────────────────────────────────────────────────────────────────┐
│                      Spring Security Filter Chain                │
│  ┌─────────────┐  ┌─────────────┐  ┌─────────────────────────┐  │
│  │ CORS Filter │→ │ CSRF Filter │→ │ JWT Authentication      │  │
│  │             │  │ (Redis)     │  │ Filter                  │  │
│  └─────────────┘  └─────────────┘  └─────────────────────────┘  │
└─────────────────────────────────────────────────────────────────┘
```

- **CSRF 토큰**: Redis에 저장 (60분 TTL), 상태 변경 요청(POST/PUT/DELETE) 시 검증
- **Refresh Token Rotation**: 토큰 탈취 시 피해 최소화

#### ✅ 결과
- CSRF 공격 완전 차단
- Stateless 아키텍처 유지 (수평 확장 가능)
- 토큰 탈취 시에도 Rotation으로 피해 시간 최소화

> 📄 [ADR-0002: JWT + CSRF 이중 보호](./internal/adr/0002-jwt-csrf-dual-protection.md)

---

### 3.2 리소스 소유권 검증의 코드 중복 문제

#### 🔴 문제 상황
모든 API에서 "요청자가 해당 리소스의 소유자인지" 검증하는 코드가 중복되었습니다.

```java
// 모든 서비스 메서드에서 반복되는 패턴
Member member = memberRepository.findById(memberId)
    .orElseThrow(ErrorCode.MEMBER_NOT_FOUND::toException);
MedicationSchedule schedule = scheduleRepository.findById(scheduleId)
    .orElseThrow(ErrorCode.SCHEDULE_NOT_FOUND::toException);
if (!schedule.getMember().getMemberId().equals(member.getMemberId())) {
    throw ErrorCode.FORBIDDEN.toException();
}
```

#### 🟢 적용 기술
**AOP 기반 선언적 소유권 검증** 어노테이션을 구현했습니다.

```java
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface RequireResourceOwnership {
    String resourceType();  // MEDICATION_SCHEDULE, MOOD_DIARY 등
    String idParam();       // 경로 변수명
}

// 사용 예시 - 한 줄로 소유권 검증 완료
@GetMapping("/{id}")
@RequireResourceOwnership(resourceType = "MEDICATION_SCHEDULE", idParam = "id")
public ResponseEntity<ScheduleResponse> getById(@PathVariable Long id) {
    return ResponseEntity.ok(service.findById(id));
}
```

#### ✅ 결과
- 검증 로직 중복 제거 (약 200줄 → 1줄)
- 검증 누락 방지 (컴파일 타임 명시)
- 관심사 분리 (비즈니스 로직 ↔ 보안 로직)

> 📄 [ADR-0003: AOP 기반 횡단 관심사 처리](./internal/adr/0003-aop-cross-cutting-concerns.md)

---

### 3.3 JPA N+1 문제로 인한 성능 저하

#### 🔴 문제 상황
복약 스케줄 목록 조회 시 연관된 Member, MedicationTime 엔티티를 추가로 조회하면서 N+1 쿼리가 발생했습니다.

```
// 10개 스케줄 조회 시
1 (스케줄 목록) + 10 (Member) + 10 (MedicationTime) = 21개 쿼리 발생
```

#### 🟢 적용 기술
**복합 전략**으로 N+1 문제를 해결했습니다.

```java
// 1. @EntityGraph로 연관 엔티티 함께 조회
@EntityGraph(attributePaths = {"member", "medicationTimes"})
List<MedicationSchedule> findAllByMember_MemberId(Long memberId);

// 2. DTO Projection으로 필요한 필드만 조회
@Query("SELECT new com.Hamalog.dto.medication.projection.MedicationScheduleProjection(" +
       "ms.medicationScheduleId, ms.member.memberId, ms.name, ...) " +
       "FROM MedicationSchedule ms WHERE ms.member.memberId = :memberId")
Page<MedicationScheduleProjection> findProjectionsByMemberId(@Param("memberId") Long memberId, Pageable pageable);

// 3. 배치 조회 (IN 절 사용)
@Query("SELECT mr FROM MedicationRecord mr " +
       "JOIN FETCH mr.medicationSchedule ms " +
       "WHERE ms.medicationScheduleId IN :scheduleIds")
List<MedicationRecord> findAllByScheduleIds(@Param("scheduleIds") List<Long> scheduleIds);
```

#### ✅ 결과
- 쿼리 수 21개 → 1~2개로 감소 (95% 개선)
- 목록 조회 응답 시간 약 70% 단축
- 메모리 사용량 감소 (불필요한 필드 제외)

> 📄 [JPA 성능 최적화 가이드](./internal/patterns/JPA-PERFORMANCE.md)

---

### 3.4 민감 의료 정보의 안전한 저장

#### 🔴 문제 상황
개인정보보호법, 의료법에 따라 전화번호, 생년월일 등 민감 정보를 암호화하여 저장해야 합니다. DB 수준 암호화(TDE)만으로는 애플리케이션 레벨 보호가 부족합니다.

#### 🟢 적용 기술
**AES-256-GCM 필드 단위 암호화**를 구현했습니다.

```java
@Component
public class DataEncryptionUtil {
    
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int GCM_IV_LENGTH = 12;
    private static final int GCM_TAG_LENGTH = 16;
    
    public String encrypt(String plainText) {
        // IV(Initialization Vector) 무작위 생성
        byte[] iv = new byte[GCM_IV_LENGTH];
        secureRandom.nextBytes(iv);
        
        // GCM 모드로 인증 태그 포함 암호화
        Cipher cipher = Cipher.getInstance(TRANSFORMATION);
        GCMParameterSpec parameterSpec = new GCMParameterSpec(GCM_TAG_LENGTH * 8, iv);
        cipher.init(Cipher.ENCRYPT_MODE, secretKey, parameterSpec);
        
        byte[] encrypted = cipher.doFinal(plainText.getBytes(UTF_8));
        // IV + 암호문을 합쳐서 Base64 인코딩
        return Base64.getEncoder().encodeToString(combine(iv, encrypted));
    }
}
```

#### ✅ 결과
- 개인정보보호법 암호화 요건 충족
- DB 탈취 시에도 복호화 불가 (키 분리 저장)
- GCM 모드로 무결성 검증까지 보장

> 📄 [ADR-0006: 민감 정보 AES 암호화](./internal/adr/0006-sensitive-data-encryption.md)

---

### 3.5 동시성 문제와 데이터 정합성

#### 🔴 문제 상황
여러 디바이스에서 동시에 같은 복약 기록을 수정할 때 **Lost Update** 문제가 발생할 수 있습니다.

#### 🟢 적용 기술
**낙관적 락 + 자동 재시도 패턴**을 적용했습니다.

```java
// Entity에 Version 필드 추가
@Entity
public class MedicationRecord {
    @Version
    private Long version;
}

// 재시도 어노테이션 (커스텀 AOP)
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface Retryable {
    int maxAttempts() default 3;
    long delay() default 1000;
    double backoffMultiplier() default 1.5;
}

// 사용 예시
@Retryable(maxAttempts = 3, delay = 500)
@Transactional
public void updateRecord(UpdateRequest request) {
    // 낙관적 락 충돌 시 자동으로 3회까지 재시도
}
```

#### ✅ 결과
- 동시 수정 충돌 감지 및 자동 복구
- 데이터 정합성 보장
- 사용자 경험 개선 (대부분 재시도로 성공)

---

### 3.6 알림 발송의 응답 시간 영향

> 2026-11-29: 알림을 앱의 기기 로컬 알림으로 바꾸면서 서버 푸시(FCM)·Redis Stream 큐는 제거됨 (ADR-0007 Superseded)

#### 🔴 문제 상황
FCM 푸시 알림을 동기로 발송하면 외부 API 호출로 인해 API 응답 시간이 증가합니다 (평균 200~500ms 추가).

#### 🟢 적용 기술
**Redis Stream 기반 비동기 메시지 큐**를 구현했습니다.

```
┌─────────────────┐     ┌─────────────────┐     ┌─────────────────┐
│    Service      │────▶│  Redis Stream   │────▶│   Consumer      │
│   (Producer)    │     │  (Message Queue)│     │   (FCM 발송)    │
└─────────────────┘     └─────────────────┘     └─────────────────┘
       │                                              │
   즉시 반환                                      비동기 처리
   (10ms 이하)                                   (별도 스레드)
                                                      │
                               ▼ (실패 시)            │
                        ┌─────────────────┐     ┌─────────────────┐
                        │  Dead Letter    │────▶│  Discord Alert  │
                        │  Queue (DLQ)    │     │  (Webhook)      │
                        └─────────────────┘     └─────────────────┘
```

- **Redis Stream**: 이미 사용 중인 Redis 활용 (추가 인프라 불필요)
- **재시도 로직**: 3회 재시도 후 DLQ 적재
- **Discord 알림**: 실패 시 운영팀 즉시 인지

#### ✅ 결과
- API 응답 시간에서 알림 발송 시간 제거
- 알림 발송 실패 시에도 API 성공 응답
- DLQ로 실패 메시지 추적 및 재처리 가능

> 📄 [ADR-0007: Redis Stream 메시지 큐](./internal/adr/0007-message-queue-redis-stream.md)

---

### 3.7 Redis 캐시 일관성 문제

#### 🔴 문제 상황
데이터 수정 시 캐시와 DB 간 불일치가 발생할 수 있습니다. 특히 분산 환경에서 캐시 무효화 타이밍이 중요합니다.

#### 🟢 적용 기술
**Cache-Aside 패턴 + 선제적 무효화** 전략을 적용했습니다.

```java
// 조회: 캐시 우선, 없으면 DB 조회 후 캐싱
@Cacheable(value = "memberProfile", key = "#memberId")
public MemberProfileResponse getProfile(Long memberId) {
    return memberRepository.findById(memberId)
        .map(MemberProfileResponse::from)
        .orElseThrow(ErrorCode.MEMBER_NOT_FOUND::toException);
}

// 수정: DB 업데이트 후 캐시 무효화
@CacheEvict(value = "memberProfile", key = "#memberId")
@Transactional
public MemberProfileResponse updateProfile(Long memberId, UpdateRequest request) {
    // 1. DB 업데이트
    // 2. @CacheEvict로 캐시 자동 무효화
}
```

| 캐시명 | TTL | 용도 |
|--------|-----|------|
| `memberCache` | 5분 | 인증용 회원 정보 |
| `memberProfile` | 1시간 | 회원 프로필 |
| `medicationStats` | 30분 | 복약 통계 |
| `diaryStats` | 30분 | 일기 통계 |

#### ✅ 결과
- DB 부하 70% 이상 감소 (반복 조회 캐싱)
- 캐시-DB 일관성 보장
- TTL 기반 자동 갱신으로 오래된 데이터 방지

> 📄 [ADR-0005: Redis 캐시 전략](./internal/adr/0005-redis-cache-strategy.md)

---

## 4. 아키텍처 하이라이트

### 4.1 레이어드 아키텍처

```
┌─────────────────────────────────────────────────────────────────┐
│                       Presentation Layer                         │
│  Controller ─ @RestController, @Valid, @RequireResourceOwnership │
└─────────────────────────────────────────────────────────────────┘
                                 ↓
┌─────────────────────────────────────────────────────────────────┐
│                       Application Layer                          │
│  Service ─ @Transactional, @Cacheable, @Retryable               │
└─────────────────────────────────────────────────────────────────┘
                                 ↓
┌─────────────────────────────────────────────────────────────────┐
│                        Domain Layer                              │
│  Entity ─ JPA, @Version (낙관적 락), Domain Event                │
└─────────────────────────────────────────────────────────────────┘
                                 ↓
┌─────────────────────────────────────────────────────────────────┐
│                     Infrastructure Layer                         │
│  Repository ─ Spring Data JPA, Redis, File Storage              │
└─────────────────────────────────────────────────────────────────┘
```

### 4.2 Zero Trust 배포 아키텍처

```
사용자 → Cloudflare (WAF/DDoS) → Cloudflare Tunnel → Nginx → Spring Boot
                                        │
                              외부 포트 노출 없음
                              (보안 터널만 허용)
```

- **Cloudflare**: WAF, DDoS 방어, SSL 종료
- **Cloudflare Tunnel**: 인바운드 포트 없이 보안 연결
- **Nginx**: 리버스 프록시, 정적 자원 캐싱

### 4.3 AOP 기반 횡단 관심사 분리

| Aspect | 적용 대상 | 역할 |
|--------|-----------|------|
| `ResourceOwnershipAspect` | `@RequireResourceOwnership` | 리소스 소유권 검증 |
| `ApiLoggingAspect` | `@RestController` | API 요청/응답 로깅 |
| `PerformanceMonitoringAspect` | Service Layer | 실행 시간 측정, Prometheus 메트릭 |
| `BusinessAuditAspect` | create/update/delete 메서드 | 비즈니스 감사 로깅 (2026-11-29 제거) |
| `RetryAspect` | `@Retryable` | 낙관적 락 재시도 |
| `CachingAspect` | `@Cacheable` | Redis 캐싱 (2026-11-29 제거) |

### 4.4 로그 분리 전략

```
logs/
├── application.log     # 일반 애플리케이션 로그
├── security.log        # 인증/인가 관련 로그
├── audit.log           # 비즈니스 감사 로그 (CRUD 이력) — 2026-11-29 제거
└── performance.log     # 성능 모니터링 로그 (실행 시간) — 2026-11-29 제거
```

- **JSON 포맷**: Logstash 연동 가능 (ELK Stack)
- **traceId**: 요청별 추적 ID로 상관관계 분석

### 4.5 테스트 전략

| 테스트 유형 | 도구 | 목적 |
|-------------|------|------|
| **단위 테스트** | JUnit 5 + Mockito | 서비스 로직 검증 |
| **통합 테스트** | @SpringBootTest | 레이어 간 연동 검증 |
| **아키텍처 테스트** | ArchUnit | 레이어 의존성 규칙 강제 |
| **N+1 테스트** | 커스텀 테스트 | JPA 쿼리 최적화 검증 |
| **E2E 테스트** | RestAssured | API 전체 흐름 검증 |

```java
// ArchUnit 예시 - 레이어 의존성 규칙
@ArchTest
static final ArchRule service_should_not_depend_on_controller =
    noClasses()
        .that().resideInAPackage("..service..")
        .should().dependOnClassesThat().resideInAPackage("..controller..");
```

---

## 5. 프로젝트 성과

### 5.1 정량적 지표

| 지표 | 수치 |
|------|------|
| **API 엔드포인트** | 50+ 개 |
| **테스트 케이스** | 1,300+ 개 |
| **테스트 커버리지** | 80%+ (JaCoCo 기준) |
| **ADR 문서** | 7개 (주요 설계 결정 문서화) |
| **패턴 가이드** | 6개 (보안, 캐싱, JPA, 에러처리 등) |

### 5.2 API 현황

| 도메인 | 엔드포인트 수 | 주요 기능 |
|--------|--------------|----------|
| 인증 (`/auth`, `/oauth2`) | 13개 | 로그인, 토큰, 세션, OAuth2 |
| 회원 (`/member`) | 3개 | 프로필, 비밀번호 |
| 복약 스케줄 (`/medication-schedule`) | 12개 | CRUD, 검색, 이미지 |
| 복약 기록 (`/medication-record`) | 7개 | CRUD, 배치 |
| 복약 통계 (`/medication-stats`) | 2개 | 이행률, 요약 |
| 복약 그룹 (`/medication-group`) | 5개 | CRUD |
| 부작용 (`/side-effect`) | 5개 | CRUD, 캐시 |
| 마음 일기 (`/mood-diary`) | 9개 | CRUD, 통계, 캘린더 |
| 내보내기 (`/export`) | 3개 | JSON, CSV |
| 알림 (`/notification`) | 2개 | 설정 (FCM 토큰 API 4개는 제거됨) |

### 5.3 문서화 현황

| 문서 유형 | 개수 | 목적 |
|----------|------|------|
| **ADR** | 7개 | 아키텍처 결정 근거 기록 |
| **패턴 가이드** | 6개 | 구현 표준 및 베스트 프랙티스 |
| **API 명세서** | 900+ 줄 | 프론트엔드 연동 가이드 |
| **코딩 컨벤션** | 400+ 줄 | 코드 스타일 통일 |

---

## 6. 배운 점과 성장

### 6.1 기술적 성장

| 영역 | 배운 점 |
|------|---------|
| **보안** | JWT + CSRF 이중 보호, Refresh Token Rotation의 중요성 이해 |
| **성능** | N+1 문제 해결, 캐싱 전략, 비동기 처리의 실무 적용 |
| **설계** | AOP를 활용한 횡단 관심사 분리, 선언적 프로그래밍의 장점 |
| **테스트** | ArchUnit을 통한 아키텍처 규칙 강제, 테스트 피라미드 이해 |
| **운영** | 로그 분리, traceId 기반 추적, Prometheus 메트릭 수집 |

### 6.2 설계 철학

1. **보안은 기본값**: 모든 API는 인증/인가가 기본, 예외 경로만 명시적 허용
2. **선언적 프로그래밍**: 어노테이션으로 의도 명시, 구현은 AOP가 담당
3. **문서화는 코드의 일부**: ADR로 결정 근거 기록, 패턴 가이드로 표준화
4. **테스트는 설계의 일부**: 테스트하기 어려운 코드는 설계가 잘못된 것

### 6.3 향후 개선 방향

| 영역 | 개선 계획 |
|------|----------|
| **성능** | QueryDSL 도입, 복잡한 동적 쿼리 최적화 |
| **확장성** | 마이크로서비스 분리 준비 (도메인 이벤트 기반) |
| **모니터링** | Grafana 대시보드 구축, 알림 임계값 설정 |
| **테스트** | 성능 테스트(JMeter), 계약 테스트(Pact) 도입 |

---

## 📎 참고 자료

| 문서 | 링크 |
|------|------|
| API 명세서 | [API-specification.md](./shared/API-specification.md) |
| 프로젝트 구조 | [Project-Structure.md](./shared/Project-Structure.md) |
| 코딩 컨벤션 | [CODING-CONVENTIONS.md](./internal/CODING-CONVENTIONS.md) |
| ADR 목록 | [docs/internal/adr/](./internal/adr/) |
| 패턴 가이드 | [docs/internal/patterns/](./internal/patterns/) |
| 트러블슈팅 로그 | [docs/troubleshooting/](./troubleshooting/) |
| 의사결정/트러블슈팅 가이드 | [DECISION-TROUBLESHOOTING-GUIDE.md](./internal/DECISION-TROUBLESHOOTING-GUIDE.md) |

---

## 🔥 Technical Issues & Solutions

> 문제 해결 과정을 "가설 → 검증 → 기각/채택" 사이클로 기록한 수사 일지입니다.

| # | 문제 상황 | 핵심 해결 방법 | 상세 문서 |
|---|----------|---------------|----------|
| - | (아직 문서 없음) | - | [트러블슈팅 폴더](./troubleshooting/) |

> 💡 새로운 트러블슈팅 로그는 [트러블슈팅 가이드](./internal/DECISION-TROUBLESHOOTING-GUIDE.md)를 참고하여 작성하세요.

---

> 📧 **Contact**: [GitHub](https://github.com/daemin-kim)


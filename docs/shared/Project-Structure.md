# Hamalog 프로젝트 구조 명세서

## 개요

Hamalog는 **Spring Boot 4.1.3** 기반의 건강 관리 애플리케이션 백엔드 서버입니다. 복약 스케줄 관리, 마음 일기 작성, 부작용 기록 등의 기능을 제공합니다.

### 기술 스택

| 구분 | 기술 | 버전 |
|------|------|------|
| **Language** | Java | 21 |
| **Framework** | Spring Boot (Spring Framework 7.0, Spring Security 7.1, Tomcat 11.0) | 4.1.3 |
| **Build Tool** | Gradle (Wrapper) | 8.14.8 |
| **ORM** | Spring Data JPA, Hibernate | 7.4 (Boot 관리) |
| **Database** | MySQL (Production), H2 (Test·로컬) | 8.4 |
| **Migration** | Flyway (`spring-boot-starter-flyway` + `flyway-mysql`) | 12.4 (Boot 관리, MySQL 8.4 지원) |
| **Cache** | Redis | 7 |
| **Security** | Spring Security, JWT (jjwt) | 0.13.0 |
| **JSON** | Jackson 3 (`tools.jackson`, 어노테이션은 `com.fasterxml.jackson.annotation`) - `spring.jackson.use-jackson2-defaults=true` | 3.1 (Boot 관리) |
| **API Documentation** | SpringDoc OpenAPI (문서 형식 OpenAPI 3.0 고정) | 3.2.0 |
| **Logging** | Logback (Boot 관리) | 1.5 |
| **Code Quality** | Spotless, JaCoCo, ArchUnit | 8.12.0, 0.8.16, 1.5.1 |
| **Container** | Docker, Docker Compose | - |
| **Reverse Proxy** | Nginx | Alpine |
| **CDN/Security** | Cloudflare Tunnel | - |

---

## 프로젝트 디렉토리 구조

```
Hamalog/
├── src/
│   ├── main/
│   │   ├── java/com/Hamalog/
│   │   │   ├── HamalogApplication.java      # 애플리케이션 진입점
│   │   │   ├── common/time/                 # 업무 시각 (AppClock, 로컬 개발용 ShiftableClock)
│   │   │   ├── config/                      # 설정 클래스
│   │   │   ├── controller/                  # REST 컨트롤러
│   │   │   ├── domain/                      # 엔티티 및 도메인 모델
│   │   │   ├── dto/                         # 데이터 전송 객체
│   │   │   ├── exception/                   # 예외 클래스
│   │   │   ├── handler/                     # 전역 예외 핸들러
│   │   │   ├── logging/                     # 로깅 관련 클래스
│   │   │   ├── repository/                  # 데이터 접근 계층
│   │   │   ├── security/                    # 보안 관련 클래스
│   │   │   ├── service/                     # 비즈니스 로직 계층
│   │   │   └── validation/                  # 커스텀 유효성 검증
│   │   └── resources/
│   │       ├── application.properties       # 기본 설정
│   │       ├── application-prod.properties  # 운영 설정 (비밀값 없음, 서버 .env 의 환경변수만 참조)
│   │       ├── db/migration/                # Flyway 마이그레이션 스크립트
│   │       ├── logback-spring.xml           # 로깅 설정
│   │       ├── messages.properties          # 메시지 리소스 (영어)
│   │       ├── messages_ko.properties       # 메시지 리소스 (한국어)
│   │       └── ValidationMessages.properties # 유효성 검사 메시지
│   ├── test/
│   │   └── java/com/Hamalog/
│   │       ├── architecture/                # ArchUnit 아키텍처 테스트
│   │       └── ...                          # 기타 테스트 코드
│   └── mysqlTest/java/com/Hamalog/migration/ # 실제 MySQL 마이그레이션 검증 (opt-in, ./gradlew test 에 미포함)
├── .github/
│   ├── workflows/
│   │   ├── ci.yml                           # CI (테스트·커버리지·MySQL 마이그레이션 검증·아키텍처)
│   │   ├── deploy-main.yml                  # main → GHCR 이미지 → Lightsail SSH 배포 (자동 롤백)
│   │   └── release.yml                      # 태그 릴리스·CHANGELOG
│   └── copilot-instructions.md              # GitHub Copilot 지시 파일
├── deploy/                                  # 운영 서버 /opt/hamalog 와 같은 구조 (docs/deploy/DEPLOY.md)
│   ├── docker-compose.yml                   # 운영 스택 (cloudflared·nginx·app·mysql·redis)
│   ├── .env.example                         # 운영 환경변수 템플릿 (실제 .env 는 서버에만)
│   ├── nginx/default.conf                   # Nginx (실제 IP 복원·요청 제한·업로드 6MB)
│   ├── mysql/conf.d/hamalog.cnf             # MySQL 8.4 설정 (2 GB 서버용)
│   └── scripts/                             # deploy.sh (배포·롤백), backup.sh (매일 백업), restore.sh (복원)
├── scripts/
│   ├── server-bootstrap.sh                  # 운영 서버 초기 설정 (Ubuntu 24.04)
│   ├── verify-mysql-migrations.sh           # 실제 MySQL 8 에서 Flyway·엔티티·E2E 검증
│   ├── dev-up.sh / seed-local.py            # 로컬 개발 서버·시드 (기본 로컬 MySQL 8.4 Docker, HAMALOG_LOCAL_DB=h2 로 H2)
│   ├── dev-db-reset.sh                      # 로컬 MySQL 데이터 지우기
│   └── generate-crud.sh                     # CRUD 스캐폴딩 스크립트
├── docs/
│   ├── README.md                            # 문서 가이드
│   ├── deploy/DEPLOY.md                     # 운영 배포 가이드 (Lightsail + Cloudflare Tunnel)
│   ├── PORTFOLIO.md                         # 메인 포트폴리오
│   ├── PORTFOLIO-SUMMARY.md                 # 포트폴리오 요약
│   ├── GITHUB-PROJECT-CARD.md               # GitHub 프로젝트 카드
│   ├── shared/                              # 공유용 문서 (프론트엔드, 기획자)
│   │   ├── API-specification.md
│   │   ├── Project-Structure.md
│   │   └── FUTURE-IMPROVEMENTS.md
│   ├── internal/                            # 개발용 내부 문서
│   │   ├── API-reference.md
│   │   ├── CODING-CONVENTIONS.md
│   │   ├── KOTLIN-GUIDE.md
│   │   ├── PROJECT-AUDIT-GUIDE.md
│   │   ├── IMPROVEMENT-TASKS.md
│   │   ├── adr/                             # Architecture Decision Records
│   │   │   ├── 0001-adr-template.md
│   │   │   ├── 0002-jwt-csrf-dual-protection.md
│   │   │   ├── 0003-aop-cross-cutting-concerns.md
│   │   │   ├── 0004-domain-event-pattern.md
│   │   │   ├── 0005-redis-cache-strategy.md
│   │   │   ├── 0006-sensitive-data-encryption.md
│   │   │   └── 0007-message-queue-redis-stream.md  (Superseded)
│   │   └── patterns/                        # 선언적 패턴 가이드
│   │       ├── ANNOTATION-GUIDE.md
│   │       ├── ERROR-HANDLING.md
│   │       ├── SECURITY-PATTERNS.md
│   │       ├── CACHING-PATTERNS.md
│   │       └── JPA-PERFORMANCE.md
│   ├── portfolio/                           # 기술적 도전 심층 분석 (9개)
│   │   ├── README.md
│   │   └── 01~09-*.md
│   └── ai/                                  # AI 협업 가이드
│       └── VIBE-CODING-GUIDE.md
├── .cursorrules                             # Cursor IDE 컨텍스트
├── CHANGELOG.md                             # 변경 이력
├── build.gradle                             # Gradle 빌드 설정
├── docker-compose-dev.yml                   # Docker 컴포즈 (개발)
├── Dockerfile                               # 운영 Docker 이미지 (ghcr.io/daemin-kim/hamalog-backend)
└── README.md                                # 프로젝트 소개
```

---

## 패키지 상세 설명

### 1. Controller Layer (`controller/`)

HTTP 요청을 처리하는 REST API 컨트롤러 계층입니다.

| 패키지 | 파일 | 설명 |
|--------|------|------|
| `controller/auth/` | `AuthController.java` | 회원가입, 로그인, 로그아웃, 토큰 갱신, 회원 탈퇴, 로그인 이력, 세션 관리 |
| | `CsrfController.java` | CSRF 토큰 발급 및 상태 확인 |
| | `MemberController.java` | 회원 프로필 조회/수정, 비밀번호 변경 |
| `controller/diary/` | `MoodDiaryController.java` | 마음 일기 CRUD, 통계, 캘린더, 검색 |
| `controller/medication/` | `MedicationScheduleController.java` | 복약 스케줄 관리, 검색, 이미지 관리, 필터링 |
| | `MedicationRecordController.java` | 복약 기록 관리, 배치 작업 |
| | `MedicationStatsController.java` | 복약 통계 (이행률, 요약) |
| | `MedicationTimeController.java` | 복약 알림 시간 CRUD |
| | `MedicationScheduleGroupController.java` | 복약 스케줄 그룹 관리 |
| `controller/oauth2/` | `OAuth2Controller.java` | 카카오 OAuth2 로그인 처리 |
| `controller/sideEffect/` | `SideEffectController.java` | 부작용 기록 CRUD, 목록 조회 |
| `controller/export/` | `ExportController.java` | 데이터 내보내기 (JSON/CSV) |
| `controller/notification/` | `NotificationController.java` | 알림 설정 조회·수정 (발송은 앱 기기 로컬 알림) |

---

### 2. Service Layer (`service/`)

비즈니스 로직을 담당하는 서비스 계층입니다.

| 패키지 | 파일 | 설명 |
|--------|------|------|
| `service/auth/` | `MemberRegistrationService.java` | 회원가입(약관 동의 포함), 이메일 가입 여부 확인 |
| | `AuthenticationService.java` | 로그인/로그아웃/토큰 관리 (로그인 응답 발급 공통) |
| | `MemberDeletionService.java` | 회원 탈퇴 및 관련 데이터 삭제 |
| | `MemberConsentService.java` | 약관 동의 기록·선택 동의 변경·동의 필요 여부 |
| | `KakaoOAuth2AuthService.java` | 카카오 앱 로그인 (SDK 토큰 → 하마로그 토큰) |
| | `AppleOAuth2AuthService.java` | Apple로 로그인 (identity token → 하마로그 토큰) |
| | `AppleNotificationService.java` | Apple 서버 간 알림 처리 |
| | `AppleTokenRevocationHandler.java` | 탈퇴 접수 시 Apple 토큰 폐기 |
| | `MemberProfileService.java` | 회원 프로필 조회/수정, 비밀번호 변경 |
| | `LoginHistoryService.java` | 로그인 이력 및 세션 관리 **(신규)** |
| `service/diary/` | `MoodDiaryService.java` | 마음 일기 비즈니스 로직 |
| | `MoodDiaryStatsService.java` | 마음 일기 통계 및 캘린더 |
| `service/medication/` | `MedicationScheduleService.java` | 복약 스케줄 비즈니스 로직, 이미지 관리 |
| | `MedicationRecordService.java` | 복약 기록 비즈니스 로직, 배치 작업 |
| | `MedicationStatsService.java` | 복약 이행률 및 통계 |
| | `MedicationTimeService.java` | 복약 알림 시간 관리 |
| | `MedicationScheduleGroupService.java` | 복약 스케줄 그룹 관리 |
| | `FileStorageService.java` | 파일 저장/조회/삭제 서비스 |
| `service/sideEffect/` | `SideEffectService.java` | 증상(부작용) 기록 생성·조회·삭제 |
| | `SideEffectCatalogService.java` | 증상 목록(카탈로그)·직접 입력 증상 |
| | `RecentSideEffectService.java` | 최근 & MY 증상 (14일), 최근에서 숨기기 |
| | `SideEffectMasterDataService.java` | 시스템 증상 마스터 동기화 (시작 시 `SideEffectMasterDataInitializer`) |
| `service/sleep/` | `SleepRecordService.java` | 수면 기록 CRUD (기상 날짜당 1건) |
| `service/oauth2/` | `KakaoOAuth2UserService.java` | 웹 카카오 OAuth2 사용자 서비스 |
| | `KakaoMemberService.java` | 카카오 회원 조회·생성 (웹·앱 공통) |
| | `KakaoApiClient.java` / `RestTemplateKakaoApiClient.java` | 카카오 API (토큰 정보·사용자 정보) |
| | `AppleTokenVerifier.java` | Apple JWT(identity token·알림) 서명·클레임 검증, 공개키 캐시 |
| | `ApplePublicKeyClient.java` / `RestTemplateApplePublicKeyClient.java` | Apple JWKS 조회 |
| | `AppleAuthClient.java` / `UnconfiguredAppleAuthClient.java` | Apple 토큰 교환·폐기 (팀 키 설정 전엔 미동작) |
| | `AppleMemberService.java` | Apple 회원 조회·생성·상태 변경 |
| `service/security/` | `RateLimitingService.java` | 요청 제한 서비스 |
| | `RefreshTokenService.java` | 리프레시 토큰 관리 |
| `service/export/` | `ExportService.java` | 데이터 내보내기 서비스 |
| `service/notification/` | `NotificationSettingsService.java` | 알림 설정 조회·부분 수정 (기기 간 동기화용 저장) |
| | `NotificationType.java` | 알림 유형 상수 |
| `service/alert/` | `DiscordAlertService.java` | Discord Webhook 알림 서비스 |

---

### 3. Domain Layer (`domain/`)

JPA 엔티티 및 도메인 모델을 정의합니다.

| 패키지 | 파일 | 설명 |
|--------|------|------|
| `domain/member/` | `Member.java` | 회원 엔티티 |
| `domain/diary/` | `MoodDiary.java` | 마음 일기 엔티티 |
| | `MoodType.java` | 기분 타입 Enum |
| | `DiaryType.java` | 일기 타입 Enum |
| `domain/medication/` | `MedicationSchedule.java` | 복약 스케줄 엔티티 |
| | `MedicationScheduleGroup.java` | 복약 스케줄 그룹 엔티티 |
| | `MedicationScheduleMedicationScheduleGroup.java` | 스케줄-그룹 연결 테이블 |
| | `MedicationRecord.java` | 복약 기록 엔티티 |
| | `MedicationTime.java` | 복약 시간 엔티티 |
| | `AlarmType.java` | 알람 타입 Enum |
| `domain/sideEffect/` | `SideEffect.java` | 부작용 엔티티 |
| | `SideEffectRecord.java` | 부작용 기록 엔티티 |
| | `SideEffectSideEffectRecord.java` | 부작용-기록 연결 테이블 |
| | `SideEffectDegree.java` | 부작용 정도 Enum |
| `domain/security/` | `RefreshToken.java` | 리프레시 토큰 엔티티 |
| | `LoginHistory.java` | 로그인 이력 엔티티 **(신규)** |
| `domain/notification/` | `NotificationSettings.java` | 알림 설정 엔티티 **(신규)** |
| | `DeviceType.java` | 디바이스 타입 Enum **(신규)** |
| | `NotificationType.java` | 알림 타입 Enum **(신규)** |
| `domain/events/member/` | `MemberDeletedEvent.java` | 탈퇴 접수 이벤트 (커밋 후 Apple 토큰 폐기용, 회원 ID 만) |
| `domain/idClass/` | `MedicationScheduleMedicationScheduleGroupId.java` | 복합 키 클래스 |
| | `SideEffectSideEffectRecordId.java` | 복합 키 클래스 |

---

### 4. Repository Layer (`repository/`)

데이터베이스 접근을 담당하는 JPA Repository 계층입니다.

| 패키지 | 파일 | 설명 |
|--------|------|------|
| `repository/member/` | `MemberRepository.java` | 회원 데이터 접근 |
| `repository/diary/` | `MoodDiaryRepository.java` | 마음 일기 데이터 접근 |
| `repository/medication/` | `MedicationScheduleRepository.java` | 복약 스케줄 데이터 접근 |
| | `MedicationRecordRepository.java` | 복약 기록 데이터 접근 |
| | `MedicationTimeRepository.java` | 복약 시간 데이터 접근 |
| | `MedicationScheduleGroupRepository.java` | 복약 그룹 데이터 접근 |
| `repository/sideEffect/` | `SideEffectRepository.java` | 부작용 데이터 접근 |
| | `SideEffectRecordRepository.java` | 부작용 기록 데이터 접근 |
| | `SideEffectSideEffectRecordRepository.java` | 부작용-기록 연결 데이터 접근 |
| `repository/security/` | `RefreshTokenRepository.java` | 리프레시 토큰 데이터 접근 |
| | `LoginHistoryRepository.java` | 로그인 이력 데이터 접근 **(신규)** |
| `repository/notification/` | `NotificationSettingsRepository.java` | 알림 설정 데이터 접근 **(신규)** |

---

### 5. DTO Layer (`dto/`)

요청 및 응답 데이터 전송 객체를 정의합니다.

| 패키지 | 구분 | 파일 | 설명 |
|--------|------|------|------|
| `dto/auth/request/` | Request | `SignupRequest.java` | 회원가입 요청 |
| | | `LoginRequest.java` | 로그인 요청 |
| | | `TokenRefreshRequest.java` | 토큰 갱신 요청 |
| | | `ProfileUpdateRequest.java` | 프로필 수정 요청 **(신규)** |
| | | `PasswordChangeRequest.java` | 비밀번호 변경 요청 **(신규)** |
| `dto/auth/response/` | Response | `LoginResponse.java` | 로그인 응답 |
| | | `TokenRefreshResponse.java` | 토큰 갱신 응답 |
| | | `MemberProfileResponse.java` | 회원 프로필 응답 **(신규)** |
| `dto/diary/request/` | Request | `MoodDiaryCreateRequest.java` | 마음 일기 생성 요청 |
| | | `MoodDiaryUpdateRequest.java` | 마음 일기 수정 요청 **(신규)** |
| `dto/diary/response/` | Response | `MoodDiaryResponse.java` | 마음 일기 응답 |
| | | `MoodDiaryListResponse.java` | 마음 일기 목록 응답 |
| | | `MoodDiaryStatsResponse.java` | 마음 일기 통계 응답 **(신규)** |
| | | `MoodDiaryCalendarResponse.java` | 마음 일기 캘린더 응답 **(신규)** |
| `dto/medication/request/` | Request | `MedicationScheduleCreateRequest.java` | 복약 스케줄 생성 요청 |
| | | `MedicationScheduleUpdateRequest.java` | 복약 스케줄 수정 요청 |
| | | `MedicationRecordCreateRequest.java` | 복약 기록 생성 요청 |
| | | `MedicationRecordUpdateRequest.java` | 복약 기록 수정 요청 |
| | | `MedicationTimeCreateRequest.java` | 알림 시간 생성 요청 **(신규)** |
| | | `MedicationTimeUpdateRequest.java` | 알림 시간 수정 요청 **(신규)** |
| `dto/medication/response/` | Response | `MedicationScheduleResponse.java` | 복약 스케줄 응답 |
| | | `MedicationScheduleListResponse.java` | 복약 스케줄 목록 응답 |
| | | `MedicationRecordResponse.java` | 복약 기록 응답 |
| | | `MedicationAdherenceResponse.java` | 복약 이행률 응답 **(신규)** |
| | | `MedicationSummaryResponse.java` | 복약 요약 응답 **(신규)** |
| | | `MedicationTimeResponse.java` | 알림 시간 응답 **(신규)** |
| `dto/sideEffect/request/` | Request | `SideEffectRecordRequest.java` | 부작용 기록 요청 |
| `dto/sideEffect/response/` | Response | `RecentSideEffectResponse.java` | 최근 부작용 응답 |
| | | `SideEffectRecordResponse.java` | 부작용 기록 상세 응답 **(신규)** |
| | | `SideEffectRecordListResponse.java` | 부작용 기록 목록 응답 **(신규)** |
| `dto/notification/request/` | Request | `NotificationSettingsUpdateRequest.java` | 알림 설정 부분 수정 요청 |
| `dto/notification/response/` | Response | `NotificationSettingsResponse.java` | 알림 설정 응답 **(신규)** |

---

### 6. Security Layer (`security/`)

보안 관련 기능을 담당합니다.

| 패키지 | 파일 | 설명 |
|--------|------|------|
| `security/` | `CustomUserDetails.java` | 커스텀 UserDetails 구현 |
| | `CustomUserDetailsService.java` | 커스텀 UserDetailsService 구현 |
| | `CurrentPrincipalArgumentResolver.java` | `@CurrentMemberId Long` · `@CurrentSessionId String` 컨트롤러 인자를 인증 주체에서 채움 (없으면 401) |
| `security/jwt/` | `JwtTokenProvider.java` | JWT 토큰 생성 및 검증 |
| | `JwtAuthenticationFilter.java` | JWT 인증 필터 |
| | `BearerTokens.java` | `Authorization: Bearer` 헤더 읽기 (필터·컨트롤러 공용) |
| | `TokenBlacklistService.java` | 토큰 블랙리스트 관리 |
| `security/filter/` | `RateLimitingFilter.java` | 요청 제한 필터 |
| | `CsrfValidationFilter.java` | CSRF 검증 필터 |
| | `BotProtectionFilter.java` | 봇 차단 필터 |
| | `RequestSizeMonitoringFilter.java` | 요청 크기 모니터링 필터 |
| | `TrustedProxyService.java` | 신뢰 프록시 서비스 |
| `security/oauth2/` | `OAuth2AuthenticationSuccessHandler.java` | OAuth2 인증 성공 핸들러 |
| `security/csrf/` | `CsrfTokenProvider.java` | CSRF 토큰 제공자 |
| `security/encryption/` | `DataEncryptionUtil.java` | 데이터 암호화 유틸리티 |
| | `EncryptedStringConverter.java` | 암호화된 문자열 변환기 |
| | `EncryptedLocalDateConverter.java` | 암호화된 날짜 변환기 |
| `security/validation/` | `InputValidationUtil.java` | 입력 검증 유틸리티 |
| `security/annotation/` | `CurrentMemberId.java` · `CurrentSessionId.java` | 로그인한 회원 ID · 세션 ID 를 받는 컨트롤러 인자 (OpenAPI 에 숨김). 리소스 소유권은 서비스가 이 회원 ID 로 회원 범위 조회 (아래 '리소스 소유권') |

---

### 7. Configuration Layer (`config/`)

애플리케이션 설정 클래스들입니다.

| 파일 | 설명 |
|------|------|
| `ApiVersion.java` | API 경로 상수 |
| `SecurityConfig.java` | Spring Security 설정 |
| `WebMvcConfig.java` | Web MVC 설정 (CORS 등) |
| `RedisConfig.java` | Redis 연결 설정 |
| `RateLimitProperties.java` | Rate Limit 설정 프로퍼티 |
| `RestTemplateConfig.java` | RestTemplate 설정 |
| `OpenApiConfig.java` | Swagger/OpenAPI 설정 |
| `TextPlainJsonHttpMessageConverter.java` | 커스텀 HTTP 메시지 변환기 |
| `AlertConfig.java` | Discord 알림 설정 **(신규)** |
| `AlertProperties.java` | 알림 프로퍼티 **(신규)** |
| `AsyncConfig.java` | 비동기 처리 설정 |
| `SchedulingConfig.java` | 스케줄링 설정 |
| `ClockConfig.java` | 업무 시각 Clock 빈 (시스템 시계, `local` 프로필은 옮길 수 있는 `ShiftableClock` + `/dev/clock`). 엔티티용 `common/time/AppClock` 연결. 인프라 시각(JWT·토큰 만료·잠금)은 실제 시각 — 코딩 컨벤션 2.5 |

---

### 8. AOP · 리소스 소유권

Aspect 는 없습니다. 예전 `aop/` 패키지(로깅·성능·감사·재시도·캐싱 Aspect)는 2026-11-29 까지, 마지막 남은 리소스 소유권 Aspect
(`@RequireResourceOwnership` · `ResourceOwnershipAspect` · `ResourceOwnershipValidator`)는 2026-12-01 에 지웠습니다 (요청 로그는 `RequestLoggingFilter` 한 곳).

리소스 소유권은 **서비스의 회원 범위 조회**입니다. 컨트롤러가 `@CurrentMemberId` 를 넘기고, 서비스가 `findBy<Entity>IdAndMember_MemberId`
처럼 회원 ID 를 조건에 넣은 저장소 메서드로 한 번에 찾습니다 (없거나 남의 것 → 같은 404 `*_NOT_FOUND`).
`test/.../architecture/MemberScopedLookupRulesTest`(ArchUnit)가 저장소 밖에서 회원 소유 엔티티를 ID 만으로 읽으면 실패시키고,
`test/.../e2e/CrossMemberAccessE2ETest` 가 리소스 ID 를 받는 모든 API 의 다른 회원 접근을 확인합니다
([보안 패턴 3장](../internal/patterns/SECURITY-PATTERNS.md#3-리소스-소유권-검증)).

---

### 9. Logging Layer (`logging/`)

구조화된 로깅 시스템을 제공합니다.

| 패키지 | 파일 | 설명 |
|--------|------|------|
| `logging/` | `StructuredLogger.java` | 구조화된 로거 |
| | `RequestLoggingFilter.java` | 요청 로깅 필터 |
| | `HealthCheckFilter.java` | 헬스체크 필터 |
| | `MDCUtil.java` | MDC 유틸리티 |
| | `LoggingConstants.java` | 로깅 상수 |
| | `SensitiveDataMasker.java` | 민감 데이터 마스킹 |
| | `StatusAwareResponseWrapper.java` | 응답 래퍼 |
| `logging/events/` | `ApiEvent.java` | API 요청 로그 항목 |

---

### 10. Exception Layer (`exception/`)

예외 처리 클래스들입니다.

| 패키지 | 파일 | 설명 |
|--------|------|------|
| `exception/` | `CustomException.java` | 커스텀 예외 기본 클래스 |
| | `ErrorCode.java` | 에러 코드 Enum |
| `exception/member/` | `MemberNotFoundException.java` | 회원 없음 예외 |
| `exception/diary/` | `MoodDiaryNotFoundException.java` | 마음 일기 없음 예외 |
| | `DiaryAlreadyExistsException.java` | 일기 중복 예외 |
| | `InvalidDiaryTypeException.java` | 잘못된 일기 타입 예외 |
| `exception/medication/` | `MedicationScheduleNotFoundException.java` | 복약 스케줄 없음 예외 |
| | `MedicationRecordNotFoundException.java` | 복약 기록 없음 예외 |
| | `MedicationTimeNotFoundException.java` | 복약 시간 없음 예외 |
| `exception/sideEffect/` | `SideEffectNotFoundException.java` | 부작용 없음 예외 |
| `exception/token/` | `TokenException.java` | 토큰 예외 |
| | `TokenExpiredException.java` | 토큰 만료 예외 |
| | `RefreshTokenException.java` | 리프레시 토큰 예외 |
| `exception/file/` | `FileSaveFailException.java` | 파일 저장 실패 예외 |
| `exception/validation/` | `InvalidInputException.java` | 잘못된 입력 예외 |

---

### 11. Handler Layer (`handler/`)

전역 예외 핸들러 클래스들입니다.

| 파일 | 설명 |
|------|------|
| `GlobalExceptionHandler.java` | 전역 예외 처리기 (보안 기능 통합) |
| `ExceptionHandlerUtils.java` | 예외 처리 유틸리티 |
| `ErrorResponse.java` | 에러 응답 DTO |
| `ErrorSeverity.java` | 에러 심각도 Enum |

---

### 12. Validation Layer (`validation/`)

커스텀 유효성 검증 클래스들입니다.

| 파일 | 설명 |
|------|------|
| `ValidImage.java` | 이미지 유효성 검증 어노테이션 |
| `ImageValidator.java` | 이미지 유효성 검증 구현체 |

---

## 리소스 파일

### `application.properties` 주요 설정

| 설정 영역 | 설명 |
|-----------|------|
| 데이터베이스 | MySQL/H2 연결 설정 |
| JPA | Hibernate 설정 |
| Security | JWT 시크릿, 만료 시간 |
| Redis | 캐시 및 세션 저장소 설정 |
| OAuth2 | 카카오 OAuth2 설정 |
| Logging | 로그 레벨 설정 |
| Actuator | 모니터링 엔드포인트 설정 |

### 로그 파일 구조

| 파일 | 설명 |
|------|------|
| `logs/application.log` | 애플리케이션 일반 로그 |
| `logs/audit.log` | 감사 로그 |
| `logs/performance.log` | 성능 로그 |
| `logs/security.log` | 보안 로그 |

---

## 배포 아키텍처

> 절차·운영 방법은 [docs/deploy/DEPLOY.md](../deploy/DEPLOY.md) 가 정본이다. 여기는 구성 요약.

### 인프라 구성도

```
앱(iOS·Android) ── HTTPS api.hamalog.shop ──► Cloudflare (TLS·WAF·DDoS)
                                                 │ Cloudflare Tunnel (서버 → 바깥 연결, 열린 웹 포트 없음)
                                                 ▼
AWS Lightsail 서울 · Ubuntu 24.04 · 2 GB RAM · 2 vCPU   /opt/hamalog (docker compose, 프로젝트 hamalog)
  ┌──────────────┐   ┌──────────────┐   ┌──────────────────────┐   ┌──────────────┐
  │ cloudflared  │──►│ nginx :80    │──►│ app :8080            │──►│ mysql :3306  │ mysql-data
  │ 2026.11.2    │   │ 1.30-alpine  │   │ Spring Boot (prod)   │   │ 8.4 LTS      │
  └──────────────┘   │ 실제 IP 복원 │   │ Flyway + validate    │   └──────────────┘
                     │ 요청 제한    │   │ uploads · app-logs   │──►┌──────────────┐
                     └──────────────┘   └──────────────────────┘   │ redis :6379  │ redis-data
                                                                    │ 7.4 (AOF)    │
                                                                    └──────────────┘
  매일 03:30 backup.sh → /opt/hamalog/backups (mysqldump + 업로드 이미지, 7일) · Lightsail 자동 스냅샷 · 복원은 restore.sh (DEPLOY.md 10장)
```

- 공개 포트 없음 (SSH 22 만 Lightsail 방화벽·ufw 에서 허용)
- 비밀값은 서버 `/opt/hamalog/.env` 에만 (템플릿 `deploy/.env.example`), GitHub 에는 SSH 접속 정보만

### CI/CD 파이프라인 (GitHub Actions, 호스티드 러너)

| 워크플로 | 트리거 | 하는 일 |
|----------|--------|---------|
| `ci.yml` | push·PR (main, develop) | Spotless · 테스트 + 커버리지 · 실제 MySQL 8.4 마이그레이션 검증 · 의존성 검사 · 아키텍처 테스트 · (PR) Docker 빌드 |
| `deploy-main.yml` | main push · 수동 | 테스트 → bootJar → `ghcr.io/daemin-kim/hamalog-backend:{sha,latest}` → `deploy/` 서버 동기화(scp) → SSH 로 `deploy.sh <sha>` → 헬스체크, 실패 시 이전 태그로 자동 롤백. 수동 실행에 `image_tag` 를 주면 그 이미지로 롤백 |

배포 Secrets: `DEPLOY_HOST`, `DEPLOY_USER`, `DEPLOY_SSH_KEY`, (선택) `DEPLOY_SSH_FINGERPRINT` - [GITHUB-SECRETS-GUIDE](../internal/GITHUB-SECRETS-GUIDE.md)

### 컨테이너 구성 (`deploy/docker-compose.yml`)

| 서비스 | 이미지 | 메모리 상한 | 헬스체크 | 볼륨 |
|--------|--------|-------------|----------|------|
| `cloudflared` | `cloudflare/cloudflared:2026.11.2` | 96M | - | - |
| `nginx` | `nginx:1.30-alpine` | 64M | `/nginx-health` | `./nginx/default.conf` |
| `app` | `ghcr.io/daemin-kim/hamalog-backend:${APP_IMAGE_TAG}` | 900M (힙 60%, SerialGC) | `/actuator/health` (start 180s) | `uploads`, `app-logs` |
| `mysql` | `mysql:8.4` | 640M (buffer pool 256M) | `mysqladmin ping` (TCP) | `mysql-data`, `./mysql/conf.d` |
| `redis` | `redis:7.4-alpine` | 160M (maxmemory 128mb, volatile-ttl) | `redis-cli ping` | `redis-data` |

모든 서비스 `restart: unless-stopped`, 로그 json-file 10MB × 5.

### Nginx (`deploy/nginx/default.conf`)

- **실제 IP**: `CF-Connecting-IP` 를 Docker 내부 대역(cloudflared)에서만 믿고, 앱에는 `X-Forwarded-For` 를 그 IP 하나로 덮어써 넘긴다
  (앱 `TrustedProxyService` 는 첫 번째 IP 를 쓰므로 클라이언트가 보낸 값이 남으면 위조된다)
- **요청 제한**: 앱(Redis, 인증 분 5회·API 분 60회)보다 넉넉한 홍수 방지용 - 인증 30r/m(burst 20), API 20r/s(burst 40), IP 당 동시 연결 30
- **업로드** 6MB (앱 multipart 5MB), health 외 `/actuator/*` 404, 스캐너 User-Agent·의심 경로 403
- nginx 가 만드는 403·429·503 도 앱 표준 에러 형식(`code`·`message`)으로 응답
- `upstream ... resolve` 로 앱 컨테이너를 다시 만들어 IP 가 바뀌어도 따라간다

### 개발 vs 운영

| 구분 | 로컬 개발 | 운영 |
|------|-----------|------|
| 실행 | `scripts/dev-up.sh` (로컬 MySQL + Flyway, 재시작해도 데이터 유지) 또는 `./gradlew bootRun --args=--spring.profiles.active=local` (H2 인메모리) | `deploy/docker-compose.yml` |
| DB 스키마 | H2 + `ddl-auto=update` | MySQL 8.4 + Flyway, `ddl-auto=validate` |
| 프로파일 | `local` / `dev` | `prod` (`application-prod.properties`) |
| 외부 노출 | localhost | Cloudflare Tunnel 만 |
| 봇 차단 | 끔 | 켬 |

---

## 빌드 및 의존성

### Gradle 주요 의존성

| 구분 | 의존성 | 설명 |
|------|--------|------|
| **Core** | `spring-boot-starter-webmvc` | Spring MVC 웹 애플리케이션 (Jackson 3 포함) |
| | `spring-boot-starter-data-jpa` | JPA/Hibernate |
| | `spring-boot-starter-validation` | Bean Validation |
| | `spring-boot-starter-restclient` | RestTemplateBuilder (카카오·Apple API 호출) |
| | `spring-boot-starter-flyway`, `flyway-mysql` | DB 마이그레이션 (스타터가 없으면 Boot 4 는 Flyway 를 실행하지 않음) |
| **Security** | `spring-boot-starter-security` | Spring Security |
| | `spring-boot-starter-security-oauth2-client` | OAuth2 클라이언트 (웹 카카오 로그인) |
| | `jjwt-api`, `jjwt-impl`, `jjwt-jackson` | JWT 토큰 처리 |
| **Database** | `mysql-connector-j` | MySQL 드라이버 |
| | `h2` | H2 인메모리 DB (개발용) |
| | `spring-boot-starter-data-redis` | Redis 연동 |
| **Monitoring** | `spring-boot-starter-actuator` | 애플리케이션 모니터링 |
| **Documentation** | `springdoc-openapi-starter-webmvc-ui` | Swagger UI |
| **Development** | `lombok` | 보일러플레이트 코드 제거 |
| | `spring-boot-devtools` | 개발 편의 도구 |

### Dockerfile 구성

| 설정 | 값 | 설명 |
|------|-----|------|
| Base Image | `eclipse-temurin:21-jre-alpine` | 경량 JRE |
| 실행 계정 | `hamalog` (uid 10001) | 비루트 |
| 시작 | `exec java $JAVA_OPTS -jar` | java 가 PID 1 → SIGTERM 으로 graceful shutdown |
| JVM 옵션 | compose 에서 지정 | `MaxRAMPercentage=60`, SerialGC, `MaxMetaspaceSize=256m`, `ExitOnOutOfMemoryError` |
| 기본 환경 | `SPRING_PROFILES_ACTIVE=prod`, `TZ=Asia/Seoul` | |

`build.gradle` 은 plain jar 를 만들지 않는다 (`build/libs` 에 실행 jar 하나 → `COPY build/libs/*.jar`).

---

## 아키텍처 패턴

### 계층형 아키텍처 (Layered Architecture)

```
┌─────────────────────────────────────────────────────────────┐
│                    Controller Layer                          │
│              (REST API 엔드포인트 처리)                       │
├─────────────────────────────────────────────────────────────┤
│                     Service Layer                            │
│                  (비즈니스 로직 처리)                         │
├─────────────────────────────────────────────────────────────┤
│                   Repository Layer                           │
│                  (데이터 접근 처리)                           │
├─────────────────────────────────────────────────────────────┤
│                     Domain Layer                             │
│               (엔티티 및 도메인 모델)                         │
└─────────────────────────────────────────────────────────────┘
```

### 적용된 디자인 패턴

| 패턴 | 적용 위치 | 설명 |
|------|-----------|------|
| **Repository Pattern** | `repository/` | 데이터 접근 추상화 |
| **DTO Pattern** | `dto/` | 계층 간 데이터 전송 |
| **Strategy Pattern** | `security/filter/` | 다양한 필터 전략 |
| **Template Method** | `logging/` | 로깅 템플릿 |

---

## 보안 기능

| 기능 | 구현 위치 | 설명 |
|------|-----------|------|
| **JWT 인증** | `security/jwt/` | 토큰 기반 인증 |
| **CSRF 보호** | `security/csrf/`, `security/filter/` | CSRF 토큰 검증 |
| **Rate Limiting** | `security/filter/RateLimitingFilter.java` | 요청 제한 |
| **봇 차단** | `security/filter/BotProtectionFilter.java` | 악성 봇 차단 |
| **리소스 소유권 검증** | `service/` (회원 범위 조회 `…AndMember_MemberId`) | 남의 리소스 ID 는 없는 ID 와 같은 404, ArchUnit `MemberScopedLookupRulesTest` 가 강제 |
| **데이터 암호화** | `security/encryption/` | 민감 데이터 암호화 저장 |
| **SSRF 방지** | `security/ssrf/` | 서버 사이드 요청 위조 방지 |
| **입력 검증** | `security/validation/`, `validation/` | XSS, SQL Injection 방지 |

---

## 테스트 구조

```
src/test/java/com/Hamalog/
├── HamalogApplicationTests.java    # 통합 테스트
├── config/                         # 설정 테스트
├── controller/                     # 컨트롤러 테스트
├── domain/                         # 도메인 테스트
├── dto/                            # DTO 테스트
├── exception/                      # 예외 테스트
├── handler/                        # 핸들러 테스트
├── logging/                        # 로깅 테스트
├── nplusone/                       # N+1 문제 테스트
├── repository/                     # 리포지토리 테스트
├── security/                       # 보안 테스트
├── service/                        # 서비스 테스트
└── validation/                     # 유효성 검사 테스트
```

---

## 문서 버전

| 버전 | 날짜 | 작성자 | 비고 |
|------|------|--------|------|
| 1.0.0 | 2025-12-16 | - | 최초 작성 |
| 1.1.0 | 2025-12-16 | - | 배포 아키텍처 및 CI/CD 파이프라인 추가 |
| 1.2.0 | 2025-12-17 | - | AuthService 분리 리팩토링 완료 (SRP 적용) |
| 1.3.0 | 2025-12-20 | - | 최종 명세 동기화 및 누락 클래스(MemberCacheService 등) 추가 |
| 1.4.0 | 2026-01-03 | - | Redis Stream 메시지 큐 시스템 추가 |
| 1.5.0 | 2026-01-12 | - | 프로젝트 구조 현행화 (Kotlin 소스, alert 패키지, 신규 Config 반영) |
| 1.6.0 | 2026-11-29 | - | 서버 푸시(FCM)·Redis Stream 큐·알림 스케줄러 제거, 알림 설정을 기기 로컬 알림용으로 재구성 |
| 1.7.0 | 2026-11-29 | - | 운영을 AWS Lightsail + GHCR + SSH 배포로 이전, Flyway 운영 적용, 실제 MySQL 마이그레이션 검증 추가 |
| 1.8.0 | 2026-11-29 | - | 동작 없는 인프라 제거: 도메인 이벤트 저장소·로그용 이벤트 핸들러, CachingAspect·MemberCacheService·BusinessAuditAspect, BI·JVM·보안 모니터·트랜잭션 메트릭 스케줄러, QueryDSL, Kotlin |
| 1.9.0 | 2026-12-01 | - | 리소스 소유권 Aspect(`@RequireResourceOwnership`·`ResourceOwnershipAspect`·`ResourceOwnershipValidator`) 제거 → 서비스의 회원 범위 조회, ArchUnit `MemberScopedLookupRulesTest` |

---

## 변경 이력 (Changelog)

### v1.7.0 (2026-11-29) - Lightsail 배포, Flyway 운영 적용

- 운영 서버: 홈 서버(Windows self-hosted 러너) → AWS Lightsail 서울 2 GB 한 대 + Cloudflare Tunnel
- `deploy/` (compose·nginx·mysql 설정·배포/백업 스크립트), `scripts/server-bootstrap.sh`, `docs/deploy/DEPLOY.md` 추가.
  루트 `docker-compose.yml`·`nginx-docker.conf`, `.github/scripts/`, `scripts/benchmark/` 제거
- `application-prod.properties` 저장소에 추가: Flyway 켬, `ddl-auto=validate`, 필수 비밀값 기본값 없음
- 실제 MySQL 8.4/8.0 검증(`scripts/verify-mysql-migrations.sh`, CI 잡)으로 찾은 스키마 불일치 수정 (V7·V8):
  `medication_time.version`·`mood_diary.version` 누락, `side_effect_record.created_at` 초 단위 반올림, 미사용 `side_effect_degree` 삭제

---

### v1.6.0 (2026-11-29) - 서버 푸시 제거, 기기 로컬 알림 전환

알림은 앱이 기기 로컬 알림(expo-notifications)으로 예약·발송하고 서버는 알림 설정만 저장한다 (ADR-0007 Superseded).

**제거**
- `service/notification/FcmPushService`, `NotificationSchedulerService`, `service/medication/MedicationReminderService`
- `service/queue/**` (Redis Stream Producer/Consumer/Facade, `NotificationMessage`), `config/MessageQueueConfig`·`MessageQueueProperties`, `config/FirebaseConfig`
- `domain/notification/FcmDeviceToken`·`DeviceType`·`NotificationType`, `repository/notification/FcmDeviceTokenRepository`, FCM 토큰 DTO 3개
- `/notification/token`, `/notification/devices` API, CORS `X-FCM-Token` 헤더, `fcm_device_token` 테이블 (Flyway V18)

**변경**
- `NotificationSettings`: 복용 시간 알림 전체·리마인드(30분 뒤)·약 이름 보이기·일기/증상/수면 기록 알림(켜기 + 시각) (Flyway V19)

---

### v1.5.0 (2026-01-12) - 프로젝트 구조 현행화

#### 🔄 주요 변경사항

**신규 패키지 및 클래스 반영**
- `service/alert/` 패키지 및 `DiscordAlertService.java` 추가 (Discord Webhook 알림)
- `service/notification/NotificationSettingsEventHandler.java` 추가 (이벤트 핸들러)
- `config/AlertConfig.java`, `config/AlertProperties.java` 추가 (알림 설정)

**Kotlin 소스 구조 상세화**
- `src/main/kotlin/com/Hamalog/` 디렉토리 구조 문서화
- Kotlin 유틸리티 파일 (`DateExtensions.kt`, `StringExtensions.kt`) 반영
- Kotlin DTO 디렉토리 구조 (`dto/medication/request`, `response`) 명시

---

### v1.4.0 (2026-01-20) - 미구현 컨트롤러 구현 및 보안 설정 정리

#### 🆕 구현 완료

**신규 컨트롤러 구현**
| 컨트롤러 | 기능 | 엔드포인트 |
|----------|------|-----------|
| `ExportController` | 데이터 내보내기 (JSON/CSV) | `/export/*` |
| `MedicationScheduleGroupController` | 복약 스케줄 그룹 관리 | `/medication-group/*` |

**보안 설정 개선**
- CORS 허용 헤더에 `X-CSRF-TOKEN`, `X-FCM-Token` 추가
- 벤치마크 API는 개발/테스트 환경에서만 활성화 (`@Profile`)

#### 📚 문서 정리
- 공개 API 명세서에서 벤치마크 API 제외 (내부 문서만 기록)
- 컨트롤러/서비스 목록 현행화 (**(신규)** 표시 정리)

---

### v1.3.0 (2026-01-12) - 프로젝트 정리 및 현행화

**문서 간 일관성 개선**
- API 명세서, API 참고 문서와 상호 참조 링크 검증
- 중복 정보 정리 및 상세 내역은 CHANGELOG.md 참조 안내 추가

---

### v1.2.0 (2025-12-17) - AuthService 리팩토링

#### 🔄 주요 변경사항

**AuthService 분리 (SRP 원칙 적용)**
- 기존 417줄의 `AuthService.java`를 4개의 독립적인 서비스로 분리
- 각 서비스가 단일 책임 원칙(SRP)을 준수

| 서비스 | 책임 | 비고 |
|--------|------|------|
| `MemberRegistrationService` | 회원가입, 회원 정보 검증 | ~90줄 |
| `AuthenticationService` | 로그인, 로그아웃, 토큰 관리 | ~132줄 |
| `MemberDeletionService` | 회원 탈퇴, 관련 데이터 삭제 | ~102줄 |
| `KakaoOAuth2AuthService` | 카카오 OAuth2 인증 처리 | ~290줄 |

**테스트 추가**
- `MemberRegistrationServiceTest` (208줄)
- `AuthenticationServiceTest` (369줄)
- `MemberDeletionServiceTest` 
- `KakaoOAuth2AuthServiceTest`

**코드 개선**
- deprecated 메서드 완전 제거
- 불필요한 import 문 정리
- AuthService Facade 패턴 제거 완료

---

## 참고 문서

- [API 명세서](./API-specification.md) - 프론트엔드 개발자용 REST API 엔드포인트 명세
- [API 참고 문서](../internal/API-reference.md) - 인프라 구성, DB 스키마, 변경 이력
- [README](../README.md)


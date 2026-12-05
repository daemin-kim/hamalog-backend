# Hamalog 코딩 컨벤션

> 이 문서는 Hamalog 프로젝트의 코딩 규칙을 정의합니다.
> AI 코드 생성 시 이 규칙을 따라야 합니다.

---

## 1. 네이밍 규칙

### 1.1 패키지
- 소문자만 사용
- 도메인 기반 구조
```
com.Hamalog.domain.medication
com.Hamalog.service.medication
com.Hamalog.dto.medication.request
com.Hamalog.dto.medication.response
```

### 1.2 클래스
| 유형 | 패턴 | 예시 |
|------|------|------|
| Entity | `{도메인명}` | `MedicationSchedule`, `MoodDiary` |
| DTO Request | `{동작}{도메인}Request` | `MedicationScheduleCreateRequest` |
| DTO Response | `{도메인}Response` | `MedicationScheduleResponse` |
| Service | `{도메인}Service` | `MedicationScheduleService` |
| Controller | `{도메인}Controller` | `MedicationScheduleController` |
| Repository | `{도메인}Repository` | `MedicationScheduleRepository` |
| Exception | `{예외명}Exception` | `CustomException`, `ResourceNotFoundException` |

### 1.3 메서드
| 동작 | 접두사 | 예시 |
|------|--------|------|
| 생성 | `create`, `register` | `createSchedule()` |
| 조회 (단건) | `findById`, `getById` | `findById(Long id)` |
| 조회 (목록) | `findAll`, `getList` | `findAllByMemberId()` |
| 수정 | `update`, `modify` | `updateSchedule()` |
| 삭제 | `delete`, `remove` | `deleteById()` |
| 검증 | `validate`, `check` | `validateOwnership()` |
| 변환 | `from`, `to` | `Response.from(entity)` |

### 1.4 변수
- camelCase 사용
- 의미 있는 이름 사용 (약어 지양)
- Boolean은 `is`, `has`, `can` 접두사

```java
// Good
Long memberId;
String medicationName;
boolean isActive;
boolean hasPermission;

// Bad
Long id;  // 불명확
String n;  // 약어
boolean active;  // 접두사 없음
```

---

## 2. 클래스 구조

### 2.1 Entity

```java
@Entity
@Table(name = "medication_schedule")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)  // JPA 프록시용
public class MedicationSchedule {
    
    // 1. ID 필드
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long medicationScheduleId;
    
    // 2. 일반 필드
    @Column(nullable = false, length = 20)
    private String name;
    
    @Enumerated(EnumType.STRING)
    private AlarmType alarmType;
    
    // 3. 연관관계 필드
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "member_id")
    private Member member;
    
    @OneToMany(mappedBy = "medicationSchedule", cascade = CascadeType.ALL)
    private List<MedicationTime> medicationTimes = new ArrayList<>();
    
    // 4. 낙관적 락
    @Version
    private Long version;
    
    // 5. 생성자 (필수 필드만)
    public MedicationSchedule(String name, Member member) {
        this.name = name;
        this.member = member;
    }
    
    // 6. 비즈니스 메서드
    public void updateName(String name) {
        this.name = name;
    }
    
    public void addMedicationTime(MedicationTime time) {
        this.medicationTimes.add(time);
        time.setMedicationSchedule(this);
    }
}
```

### 2.2 DTO (Java Record)

```java
// Request DTO
// 회원 ID 는 요청에 넣지 않는다 - 컨트롤러가 @CurrentMemberId 로 받아 서비스에 넘긴다
public record MedicationScheduleCreateRequest(
    @NotBlank(message = "약 이름은 필수입니다")
    @Size(max = 20, message = "약 이름은 20자 이내여야 합니다")
    String name,
    
    @NotNull(message = "알람 타입은 필수입니다")
    AlarmType alarmType
) {}

// Response DTO
public record MedicationScheduleResponse(
    Long medicationScheduleId,
    Long memberId,
    String name,
    AlarmType alarmType,
    LocalDateTime createdAt
) {
    // Entity → DTO 변환 팩토리 메서드
    public static MedicationScheduleResponse from(MedicationSchedule entity) {
        return new MedicationScheduleResponse(
            entity.getMedicationScheduleId(),
            entity.getMember().getMemberId(),
            entity.getName(),
            entity.getAlarmType(),
            entity.getCreatedAt()
        );
    }
}
```

### 2.3 Service

```java
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)  // 기본 읽기 전용
@Slf4j
public class MedicationScheduleService {
    
    // 1. 의존성 주입 (생성자 주입)
    private final MedicationScheduleRepository scheduleRepository;
    private final MemberRepository memberRepository;
    
    // 2. 조회 메서드 (읽기 전용 트랜잭션)
    public MedicationScheduleResponse findById(Long id) {
        MedicationSchedule schedule = scheduleRepository.findById(id)
            .orElseThrow(ErrorCode.SCHEDULE_NOT_FOUND::toException);
        return MedicationScheduleResponse.from(schedule);
    }
    
    // 3. 변경 메서드 (@Transactional + rollbackFor 명시)
    @Transactional(rollbackFor = {Exception.class})
    public MedicationScheduleResponse create(Long memberId, MedicationScheduleCreateRequest request) {
        Member member = memberRepository.findById(memberId)
            .orElseThrow(ErrorCode.MEMBER_NOT_FOUND::toException);
        
        MedicationSchedule schedule = new MedicationSchedule(
            request.name(),
            member
        );
        
        MedicationSchedule saved = scheduleRepository.save(schedule);
        return MedicationScheduleResponse.from(saved);
    }
    
    // 4. 삭제 메서드
    @Transactional(rollbackFor = {Exception.class})
    public void delete(Long id) {
        MedicationSchedule schedule = scheduleRepository.findById(id)
            .orElseThrow(ErrorCode.SCHEDULE_NOT_FOUND::toException);
        scheduleRepository.delete(schedule);
    }
}
```

#### 2.3.1 트랜잭션 어노테이션 규칙

| 용도 | 어노테이션 | 설명 |
|------|-----------|------|
| 읽기 전용 (클래스 기본값) | `@Transactional(readOnly = true)` | 클래스 레벨에 적용 |
| 읽기 전용 (메서드) | `@Transactional(readOnly = true)` | 조회 메서드에 적용 |
| 쓰기 작업 | `@Transactional(rollbackFor = {Exception.class})` | CUD 메서드에 적용 |
| 별도 트랜잭션 필요 | `@Transactional(propagation = Propagation.REQUIRES_NEW)` | 독립 트랜잭션 필요 시 — **커넥션을 쥔 바깥 트랜잭션 안에서 부르면 커넥션을 하나 더 잡는다** (요청마다 풀 2개). 실패해도 남길 기록은 바깥 트랜잭션 없이 부르거나 커밋 뒤에 남긴다 (예: 로그인 실패 기록) |

**✅ 쓰기 트랜잭션 필수 규칙:**
- 모든 Create, Update, Delete 메서드는 `rollbackFor = {Exception.class}` 명시
- Checked Exception 발생 시에도 롤백을 보장
- 일관성 있는 에러 처리와 데이터 무결성 유지

```java
// Good - 명시적 rollbackFor 지정
@Transactional(rollbackFor = {Exception.class})
public void createSchedule(ScheduleRequest request) { ... }

// Bad - rollbackFor 누락
@Transactional
public void createSchedule(ScheduleRequest request) { ... }
```

### 2.4 Controller

```java
@RestController
@RequestMapping("/medication-schedule")
@RequiredArgsConstructor
@Tag(name = "복약 스케줄", description = "복약 스케줄 관리 API")
public class MedicationScheduleController {
    
    private final MedicationScheduleService scheduleService;
    
    @Operation(summary = "복약 스케줄 생성")
    @ApiResponses({
        @ApiResponse(responseCode = "201", description = "생성 성공"),
        @ApiResponse(responseCode = "400", description = "유효성 검증 실패"),
        @ApiResponse(responseCode = "404", description = "회원 없음")
    })
    @PostMapping
    public ResponseEntity<MedicationScheduleResponse> create(
            @CurrentMemberId Long memberId,
            @Valid @RequestBody MedicationScheduleCreateRequest request) {
        MedicationScheduleResponse response = scheduleService.create(memberId, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }
    
    @Operation(summary = "내 복약 스케줄 목록")
    @GetMapping
    public ResponseEntity<MedicationScheduleListResponse> getMine(@CurrentMemberId Long memberId) {
        return ResponseEntity.ok(scheduleService.findAllByMember(memberId));
    }

    @Operation(summary = "복약 스케줄 상세 조회")
    @GetMapping("/{id}")
    public ResponseEntity<MedicationScheduleResponse> getById(@PathVariable Long id, @CurrentMemberId Long memberId) {
        // 소유권은 서비스가 회원 범위 조회로 본다 (없거나 남의 것 → SCHEDULE_NOT_FOUND)
        return ResponseEntity.ok(scheduleService.findById(memberId, id));
    }

    @Operation(summary = "복약 스케줄 삭제")
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id, @CurrentMemberId Long memberId) {
        scheduleService.delete(memberId, id);
        return ResponseEntity.noContent().build();
    }
}
```

#### 2.4.1 로그인한 회원 · 응답 규칙

- **누구의 데이터인지는 인증 주체가 정한다.** 컨트롤러는 `@CurrentMemberId Long memberId`(필요하면 `@CurrentSessionId String`)로 받는다.
  `@AuthenticationPrincipal`·`SecurityContextHolder` 를 직접 쓰거나 `getAuthenticatedMemberId` 같은 도우미를 복사하지 않는다.
- 회원 ID 를 **경로·쿼리·본문에 넣지 않는다**. 목록은 생성(`POST`)과 같은 컬렉션의 `GET`(`GET /mood-diary`), 목록의 변형은
  이름 붙은 하위 경로 + 쿼리(`/mood-diary/stats?startDate=`), 날짜 하나는 경로에 날짜(`/sleep-record/date/{date}`).
- 다른 리소스 ID(스케줄·일기 등)를 받는 경로는 **서비스가 회원 범위로 찾는다** (2.4.2). 컨트롤러는 `@CurrentMemberId` 를 넘기기만 한다.
- 결과 문구가 따로 없는 쓰기 API 는 `204 No Content` (`ResponseEntity<Void>`). 문자열 본문(text/plain)을 응답으로 쓰지 않는다.
- `Authorization: Bearer` 헤더가 필요하면 `BearerTokens.resolve(request)` 를 쓴다.
- 경로를 바꿔야 하면 옛 경로를 `@Deprecated` + `@Operation(deprecated = true)` 별칭으로 남기고 API 명세의 이전 표에 적은 뒤, 앱이 옮기면
  (QA·서버 요청 로그로 옛 경로 호출이 없는 것을 확인하고) 지운다. 지운 경로는 404, 이전 표에는 완료 날짜를 적는다
  (예: 회원 ID 경로 별칭 — 2026-11 추가, 2026-11-30 삭제). 요청 DTO 에서 뺀 필드는 보내도 Jackson 이 무시한다.

#### 2.4.2 리소스 소유권 (회원 범위 조회)

정책(2026-11-30): **다른 회원의 리소스 ID 는 없는 ID 와 같은 404 `*_NOT_FOUND`** (403 을 주지 않는다 — 남의 ID 가 있는지 드러나므로).

- 서비스 메서드는 `memberId` 를 받고, 회원 ID 를 조건에 넣은 저장소 메서드로 **한 번에** 찾는다. 비면 그 리소스의 NotFound 예외.
  ```java
  private MedicationSchedule findOwnedSchedule(Long memberId, Long scheduleId) {
      return medicationScheduleRepository.findByMedicationScheduleIdAndMember_MemberId(scheduleId, memberId)
              .orElseThrow(MedicationScheduleNotFoundException::new);   // 없거나 남의 것 → 같은 404
  }
  ```
  | 리소스 | 저장소 메서드 |
  |--------|---------------|
  | 복약 스케줄 | `findByMedicationScheduleIdAndMember_MemberId` · `existsBy…` · `findByIdAndMemberIdForUpdate`(잠금) · `findAllByMedicationScheduleIdInAndMember_MemberId`(여러 개) |
  | 복약 기록 | `findByMedicationRecordIdAndMedicationSchedule_Member_MemberId` · `findAllByMedicationRecordIdIn…`(일괄) |
  | 복용 시각 | `findByIdAndMemberIdWithSchedule` (스케줄·회원 JOIN), 이미 찾은 내 스케줄 아래는 `findByMedicationTimeIdAndMedicationSchedule_MedicationScheduleId` |
  | 마음 일기 · 증상 기록 | `findByIdAndMemberId` |
  | 수면 기록 · 복약 그룹 · 로그인 세션 | `findBySleepRecordIdAndMember_MemberId` · `findByMedicationScheduleGroupIdAndMember_MemberId` · `findBySessionIdAndMember_MemberId` |
- 회원 범위 메서드 이름에는 `MemberId` 를 넣는다. `findById` 로 읽고 나서 `getMember().getMemberId()` 를 비교하지 않는다
  (쿼리가 둘이 되고, 비교를 빠뜨리기 쉽다). 컨트롤러·서비스 양쪽에서 확인하지 않는다 — 서비스 한 곳, 쿼리 한 번.
- 소유권을 **본문 검증보다 먼저** 본다. 남의 ID 에 잘못된 본문을 보내도 400 이 아니라 404 (`CrossMemberAccessE2ETest`).
  사진 교체처럼 파일을 저장하는 API 도 소유권을 확인한 뒤에 저장한다.
- 일괄 API 는 대상 ID 를 IN 조회 한 번으로 찾아 개수가 모자라면(없거나 남의 것) 아무것도 바꾸기 전에 404.
- 요청에 딸린 선택 ID 가 남의 것이면 없는 ID 와 같게 다룬다 (예: 증상 기록의 `linkedMedicationScheduleId` 는 연결하지 않고 저장).
- `MemberScopedLookupRulesTest`(ArchUnit) 가 저장소 밖에서 회원 소유 엔티티 저장소의 `findById`·`existsById`·`findAllById`·
  `getReferenceById`·`deleteById` 등과 `MemberId` 없는 `findById…` 맞춤 메서드를 부르면 실패한다. 새 회원 소유 엔티티의 저장소는 그 목록에 더한다.
- 새 API 는 `CrossMemberAccessE2ETest` 에 "다른 회원 → 없는 ID 와 같은 404, 데이터 그대로" 테스트를 더한다.
- 예전 `@RequireResourceOwnership` + `ResourceOwnershipAspect`(컨트롤러·서비스 이중 검사)는 2026-12 에 없앴다.

### 2.5 현재 시각 읽기 (업무 시각 vs 인프라 시각)

| 구분 | 무엇 | 어떻게 |
|------|------|--------|
| **업무 시각** | 오늘·04:00 논리적 날짜, 회차 상태, 기록·등록·동의·탈퇴 접수 시각, 탈퇴 예정일, 미션·코인, 리포트·통계 기간, 내보내기 생성 시각, 엔티티 `createdAt`·`updatedAt` | 서비스·컨트롤러는 `Clock` 주입 → `LocalDateTime.now(clock)`. 엔티티(`@PrePersist`·생성 기본값)는 `AppClock.now()`/`today()`. 호출하는 쪽이 이미 `now` 를 알면 인자로 넘긴다 (`schedule.finish(now)`) |
| **인프라 시각** | JWT iat/exp, refresh token·세션 만료, CSRF·복구 토큰 TTL, 토큰 차단 목록·종료 세션 TTL, 로그인 잠금·요청 제한, 로그인 기록 보관, 요청 로그·에러 응답 `timestamp`, 알림 제한 | 실제 시각 그대로 (`System.currentTimeMillis()`, `Instant.now()` 등). 앱 `Clock` 빈을 쓰지 않는다 |

- 앱 `Clock` 은 `ClockConfig` 하나 (시간대 `hamalog.time-zone`). 테스트는 `TestClockConfig`(고정) 를 `@Import` 하고, 엔티티의 `AppClock` 도
  테스트마다 그 컨텍스트의 Clock 으로 맞춰진다 (`AppClockTestExecutionListener`). 단위 테스트는 `@Spy Clock clock = Clock.fixed(...)`.
- `local` 프로필의 Clock 은 옮길 수 있다 (`/dev/clock`, API 명세 '로컬 개발 전용'). 업무 시각만 옮겨지므로 인프라 시각에 앱 Clock 을 쓰면
  QA 가 시계를 옮길 때 토큰·잠금이 같이 만료된다 — 인프라는 실제 시각을 쓴다.
- `BusinessClockRulesTest`(ArchUnit) 가 domain·service·controller·dto 에서 Clock 없이 현재 시각을 읽으면 실패한다.
  인프라 클래스는 그 테스트의 허용 목록에 이유와 함께 올린다 (새 업무 코드는 올리지 않는다).

---

## 3. 에러 처리

### 3.1 ErrorCode Enum 사용

```java
public enum ErrorCode {
    // 공통
    INTERNAL_SERVER_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "C001", "서버 오류가 발생했습니다"),
    INVALID_INPUT(HttpStatus.BAD_REQUEST, "C002", "잘못된 입력입니다"),
    
    // 인증
    UNAUTHORIZED(HttpStatus.UNAUTHORIZED, "A001", "인증이 필요합니다"),
    FORBIDDEN(HttpStatus.FORBIDDEN, "A002", "접근 권한이 없습니다"),
    
    // 회원
    MEMBER_NOT_FOUND(HttpStatus.NOT_FOUND, "M001", "회원을 찾을 수 없습니다"),
    DUPLICATE_MEMBER(HttpStatus.CONFLICT, "M002", "이미 존재하는 회원입니다"),
    
    // 복약
    SCHEDULE_NOT_FOUND("SCHEDULE_NOT_FOUND", "복약 스케줄을 찾을 수 없습니다");
    
    private final String code;
    private final String message;
    
    public CustomException toException() {
        return new CustomException(this);
    }
}
```

### 3.2 예외 발생

```java
// 조회 실패 시
Member member = memberRepository.findById(id)
    .orElseThrow(ErrorCode.MEMBER_NOT_FOUND::toException);

// 조건 검증 실패 시
if (!member.isActive()) {
    throw ErrorCode.MEMBER_DEACTIVATED.toException();
}
```

---

## 4. 테스트 규칙

### 4.1 테스트 클래스 구조

```java
@DisplayName("복약 스케줄 서비스 테스트")
@ExtendWith(MockitoExtension.class)
class MedicationScheduleServiceTest {
    
    @Mock
    private MedicationScheduleRepository scheduleRepository;
    
    @Mock
    private MemberRepository memberRepository;
    
    @InjectMocks
    private MedicationScheduleService scheduleService;
    
    // 공통 테스트 데이터
    private Member testMember;
    private MedicationSchedule testSchedule;
    
    @BeforeEach
    void setUp() {
        testMember = createTestMember();
        testSchedule = createTestSchedule(testMember);
    }
    
    @Nested
    @DisplayName("스케줄 생성")
    class CreateSchedule {
        
        @Test
        @DisplayName("성공: 유효한 요청으로 스케줄 생성")
        void success_withValidRequest() {
            // given
            var request = new MedicationScheduleCreateRequest("비타민", AlarmType.SOUND);
            when(memberRepository.findById(1L)).thenReturn(Optional.of(testMember));
            when(scheduleRepository.save(any())).thenReturn(testSchedule);
            
            // when
            var result = scheduleService.create(1L, request);
            
            // then
            assertThat(result).isNotNull();
            assertThat(result.name()).isEqualTo("비타민");
            verify(scheduleRepository).save(any());
        }
        
        @Test
        @DisplayName("실패: 존재하지 않는 회원")
        void fail_memberNotFound() {
            // given
            var request = new MedicationScheduleCreateRequest("비타민", AlarmType.SOUND);
            when(memberRepository.findById(999L)).thenReturn(Optional.empty());
            
            // when & then
            assertThatThrownBy(() -> scheduleService.create(999L, request))
                .isInstanceOf(CustomException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.MEMBER_NOT_FOUND);
        }
    }
}
```

### 4.2 테스트 메서드 네이밍

```java
// 패턴: {결과}_{조건}
void success_withValidRequest()
void success_whenMemberExists()
void fail_memberNotFound()
void fail_whenDuplicateEntry()
```

---

## 5. 주석 규칙

### 5.1 클래스 주석

```java
/**
 * 복약 스케줄 서비스
 * 
 * 복약 스케줄의 CRUD 및 관련 비즈니스 로직을 처리합니다.
 * 
 * @see MedicationSchedule
 * @see MedicationScheduleController
 */
@Service
public class MedicationScheduleService { }
```

### 5.2 메서드 주석 (필요 시)

```java
/**
 * 복약 스케줄 생성
 *
 * @param request 생성 요청 DTO
 * @return 생성된 스케줄 응답 DTO
 * @throws CustomException 회원이 존재하지 않는 경우 (MEMBER_NOT_FOUND)
 */
@Transactional(rollbackFor = {Exception.class})
public MedicationScheduleResponse create(MedicationScheduleCreateRequest request) { }
```

### 5.3 인라인 주석

```java
// 복약 시작일이 처방일보다 이전인지 검증
if (request.startOfAd().isBefore(request.prescriptionDate())) {
    throw ErrorCode.INVALID_DATE_RANGE.toException();
}
```

---

## 6. Git 커밋 규칙

### 6.1 Conventional Commits

```
<type>(<scope>): <subject>

<body>

<footer>
```

### 6.2 타입

| Type | 설명 |
|------|------|
| `feat` | 새로운 기능 |
| `fix` | 버그 수정 |
| `docs` | 문서 변경 |
| `style` | 코드 포맷팅 (기능 변경 없음) |
| `refactor` | 리팩토링 |
| `perf` | 성능 개선 |
| `test` | 테스트 추가/수정 |
| `chore` | 빌드, 설정 변경 |

### 6.3 예시

```bash
feat(auth): 로그인 이력 조회 API 추가

- GET /auth/login-history 엔드포인트 구현
- LoginHistory 엔티티 및 Repository 추가
- 페이지네이션 지원

Closes #123
```

---

> 📅 최종 업데이트: 2026년 11월 30일


**프로젝트 문서**

> 📖 이 문서는 프론트엔드 개발자를 위한 REST API 명세서입니다. 인프라 구성, 데이터베이스 스키마, 변경 이력 등은 API 참고 문서를 참조하세요.
> 

| **문서** | **설명** | **대상** |
| --- | --- | --- |
| [API 명세서](https://github.com/daemin-kim/hamalog-backend/blob/main/docs/shared/API-specification.md) | 현재 문서 - REST API 엔드포인트 상세 명세 | 프론트엔드 개발자 |
| [API 참고 문서](https://github.com/daemin-kim/hamalog-backend/blob/main/docs/internal/API-reference.md) | 인프라, 스키마, 변경 이력 | 백엔드/DevOps |
| [프로젝트 구조 설명서](https://github.com/daemin-kim/hamalog-backend/blob/main/docs/shared/Project-Structure.md) | 프로젝트 디렉토리 구조, 아키텍처, 배포 구성 | 전체 |
| [바이브 코딩 가이드](https://github.com/daemin-kim/hamalog-backend/blob/main/docs/ai/VIBE-CODING-GUIDE.md) | AI 협업 개발 가이드 | AI/개발자 |
| [코딩 컨벤션](https://github.com/daemin-kim/hamalog-backend/blob/main/docs/internal/CODING-CONVENTIONS.md) | 코드 스타일 및 규칙 | 개발자 |
| [README](https://github.com/daemin-kim/hamalog-backend/blob/main/docs/README.md) | 프로젝트 소개 및 시작 가이드 | 전체 |

---

**공통 사항**

⚠️ **로그인 및 회원가입을 제외한 모든 엔드포인트는 JWT 토큰 기반 인증이 필요합니다.** ⚠️

- 토큰은 요청 헤더에 포함해야 합니다. (예: `Authorization: Bearer {token}`)
- EndPoint에 파라미터가 포함되는 경우(GET 등), 구별하기 위해 파라미터는 `{}`로 감싸져 있습니다.
- 모든 API는 리소스 소유권 검증을 통해 본인의 데이터만 접근 가능하도록 보안이 강화되었습니다.
- **회원은 토큰이 정합니다.** 경로·쿼리·본문에 회원 ID 를 넣지 않습니다 (회원 ID 를 넣던 옛 경로는 2026-11-30 에 삭제 — 404, 아래 [앱 API 정리](#app-api-migration)).
- 결과 문구가 따로 없는 쓰기 API 는 `204 No Content` (본문 없음) 입니다.
- 목록 API 의 `page`(0부터)·`size`: `page < 0` 은 `400 INVALID_PAGE_NUMBER`, `size < 1` 은 `400 INVALID_PAGE_SIZE`, `size > 100` 은 100 으로 줄입니다 (`/side-effect/record`·`/mood-diary`·`/auth/login-history`·`/medication-schedule`. 예전에는 증상·일기 목록의 `size=0`·`page=-1` 이 500, 로그인 기록은 조용히 0·10 으로 바꿨다).
- `Authorization: Bearer` 로 보내는 요청(앱)은 CSRF 검사 대상이 아닙니다. CSRF 토큰(`X-CSRF-TOKEN`)은 쿠키(`auth_token`)로 인증하는 흐름에만 필요하며 (그 쿠키를 주던 웹 카카오 로그인은 2026-12 제거 — 지금은 발급하는 곳이 없다), **운영(prod)에서는 `/auth/csrf-token`·`/auth/csrf-status` 가 꺼져 있습니다 (404, 2026-11-30)**. 앱은 `EXPO_PUBLIC_CSRF_ENABLED=false`(기본)로 둡니다.
- **소셜 로그인은 Google 하나입니다 (2026-12): `POST /oauth2/google/token` `{ "idToken" }`.** 카카오·Apple 로그인은 제거했습니다 (404) — 아래 [Google 로그인](#google-login).
- **웹 앱(`X-Client: hamalog-app/{버전} (Web)`)의 refresh token 은 HttpOnly 쿠키 `hamalog_refresh` 입니다 (2026-12-05).** 본문 `refresh_token` 은 `null` 이고 JS 로 읽을 수 없습니다. 쿠키로 오는 요청은 CSRF 토큰 대신 `SameSite=Strict` + `X-Client` 헤더 필수(→ CORS preflight) + `Origin` 허용 목록으로 막습니다. 네이티브 앱은 그대로입니다 — 아래 [웹 앱 refresh 쿠키](#web-refresh-cookie).

<a id="security-2026-11-30"></a>
**보안 점검 반영 (2026-11-30) — 앱이 알아야 할 변경**

| 무엇 | 지금 | 앱 처리 |
| --- | --- | --- |
| 로그인 ID 형식 (`/auth/login`·`/auth/check-email`·`/auth/signup` 의 `loginId`) | 앞뒤 공백을 지우고 **소문자로 바꾼 뒤**, 출력 가능한 **ASCII 이메일만** 받는다 (100자 이하, 최상위 도메인은 영문 2자 이상 또는 punycode `xn--…`). 한글·전각·결합 문자·폭 없는 공백·가운데 공백이 있으면 `400 INVALID_INPUT` + `violations.loginId` "영문 이메일 주소만 쓸 수 있어요. …". 가입은 소문자로 저장한다. 100자 넘는 가입은 `400` (예전 `500`) | 앞뒤 공백 제거·소문자는 서버가 하므로 그대로 보내도 된다. `violations.loginId` 를 입력란 아래에 표시. 한글 도메인 이메일은 punycode 로 |
| 비밀번호 변경 현재 비밀번호 (`PUT /member/password`) | 회원별로 15분 안에 **5번** 틀리면 15분 동안 `429 PASSWORD_CHANGE_TEMPORARILY_LOCKED` + `details.retryAfterMinutes` + `Retry-After`(초). **잠그는 5번째 응답과 함께 그 요청의 세션이 끝난다** (그 기기의 access·refresh token 이 바로 401). 잠긴 동안은 다른 기기에서 맞는 비밀번호를 보내도 429 | 429 를 받으면 "현재 비밀번호를 너무 많이 틀렸어요" 안내 후 로그인 화면으로 (다음 요청이 401 → refresh 401). 다른 기기에서 받은 429 는 `retryAfterMinutes` 안내 |
| refresh token 로그아웃 (새 API) | `POST /auth/logout/refresh-token` 본문 `{"refreshToken": "…"}`, 인증 헤더 불필요. 그 토큰의 세션을 끝낸다 → `204`. 없는·이미 폐기된 토큰도 `204` | **로그아웃은 이 API 를 권장** — access token 이 만료됐어도 서버 세션(refresh token)이 끝난다 (`POST /auth/logout` 은 유효한 access token 이 필요해, 만료 뒤에는 401 로 끝나고 refresh token 이 7일 동안 살아 있었다). 응답과 관계없이 저장한 토큰을 지운다 |
| refresh 재사용 유예 30초 → **10초** | 갱신 응답을 못 받은 앱이 같은 refresh token 을 10초 안에 다시 보내면 **같은 새 refresh token 을 다시 준다** (`200`, 같은 클라이언트 = IP·User-Agent·`X-Client` 가 같을 때). 다른 클라이언트면 탈취로 보고 그 세션을 끝낸다 (`401 REFRESH_TOKEN_REVOKED`) | 지금처럼 갱신은 한 번에 하나 (single-flight). 타임아웃 뒤 재시도는 그대로 해도 된다 |
| 레이트 리밋 범위 | 건강 기록 4개 경로만 → **인증이 필요한 모든 경로**를 회원(토큰)당 분 120회·시간 3000회로 세고, 무거운 조회(`/export/**`·`/report`·`/medication-stats/**`·`/home/calendar`)는 분 30회·시간 300회도 함께 센다. 초과 `429 TOO_MANY_REQUESTS` + `Retry-After`(초) | 모든 API 에서 429 를 받을 수 있다 → `Retry-After` 만큼 기다렸다 다시 (자동 재시도 루프 금지) |
| `X-Correlation-Id`·`X-Request-Id` 요청 헤더 | 영문·숫자·하이픈 64자 이하(UUID 등)만 그대로 쓰고, 그 밖의 값은 서버가 새 UUID 로 바꾼다 (응답 헤더·`traceId` 도 그 값). 운영 nginx 는 요청 ID 를 자기 값으로 덮어쓴다 | 보낸다면 UUID 로 |

<a id="app-api-migration"></a>
**앱 API 정리 (2026-11) — ✅ 완료: 옛 형식은 2026-11-30 에 삭제**

출시 전 앱용 API 를 정리했습니다. 처음에는 옛 경로·옛 필드를 같은 동작·같은 소유권 검사의 `deprecated` 별칭으로 남겼고,
앱이 모두 새 형식으로 옮긴 것(QA·서버 요청 로그에서 옛 경로 호출 0건, 본문 `memberId` 0건)을 확인한 뒤 **2026-11-30 에 지웠습니다.**

- 옛 경로(아래 표 왼쪽)는 이제 **`404 RESOURCE_NOT_FOUND`** 입니다 (토큰이 없으면 먼저 `401`). OpenAPI 에도 없습니다.
- 등록 본문의 옛 `memberId`, `GET /side-effect/recent` 의 옛 `?userId=` 는 서버가 모르는 값이라 **무시**합니다
  (오류 없음, 누구의 데이터인지는 늘 토큰 회원 — 예전처럼 남의 ID 면 403 을 주지 않습니다).
- 아래 표는 옛 형식 → 새 형식 대응을 남겨 둔 기록입니다.

새 경로 규칙: **목록** = 생성(`POST`)과 같은 컬렉션의 `GET` (`GET /medication-group`·`GET /sleep-record` 처럼),
**목록의 변형**(검색·통계·캘린더) = 그 아래 이름 붙은 하위 경로 + 쿼리, **날짜 하나** = `GET /sleep-record/date/{date}` 처럼 경로에 날짜.

| 옛 형식 (2026-11-30 삭제 → 404) | 새 형식 | 요청·응답 | 앱 (`src/api`) |
| --- | --- | --- | --- |
| `GET /medication-schedule/list/{memberId}?page&size` | `GET /medication-schedule?page&size` | 응답 같음 | `medication-schedule.ts` `list` |
| `GET /medication-schedule/filter/{memberId}?active` | `GET /medication-schedule?active=true\|false` (목록과 합침, 생략 = 전체) | 응답 같음 (`page`·`size` 도 됨) | `medication-schedule.ts` `filter` |
| `GET /medication-schedule/search/{memberId}?keyword` | `GET /medication-schedule/search?keyword` | 응답 같음 | `medication-schedule.ts` `search` |
| `GET /mood-diary/list/{memberId}?page&size` | `GET /mood-diary?page&size` | 응답 같음 | `mood-diary.ts` `list` |
| `GET /mood-diary/date/{memberId}?diaryDate={date}` | `GET /mood-diary/date/{date}` (날짜를 경로에) | 응답 같음, 없으면 404 `MOOD_DIARY_NOT_FOUND` | `mood-diary.ts` `byDate` |
| `GET /mood-diary/stats/{memberId}?startDate&endDate` | `GET /mood-diary/stats?startDate&endDate` | 응답 같음 | `mood-diary.ts` `stats` |
| `GET /mood-diary/calendar/{memberId}?year&month` | `GET /mood-diary/calendar?year&month` | 응답 같음 | `mood-diary.ts` `calendar` |
| `GET /medication-stats/{memberId}/adherence?startDate&endDate` | `GET /medication-stats/adherence?startDate&endDate` | 응답 같음 | `medication-stats.ts` `adherence` |
| `GET /medication-stats/{memberId}/summary` | `GET /medication-stats/summary` | 응답 같음 | `medication-stats.ts` `summary` |
| `GET /side-effect/list/{memberId}?page&size&date\|from&to` | `GET /side-effect/record?page&size&date\|from&to` (`POST /side-effect/record` 와 같은 컬렉션) | 응답·쿼리 같음 | `side-effect.ts` `list` |
| `GET /side-effect/recent?userId=` | `GET /side-effect/recent` | `userId` 쿼리 삭제 (보내도 무시) | — |
| `POST /medication-schedule` `data.memberId` | `data` 에 `memberId` 없음 | 필드 삭제 (보내도 무시, 회원은 토큰) | `medication-schedule.ts` `useCreateMedicationSchedule` |
| `POST /mood-diary` 본문 `memberId` | 본문에 `memberId` 없음 | 위와 같음 | `mood-diary.ts` `useCreateMoodDiary` |

- 이 API 들에는 앱의 `useMemberId()`(토큰의 memberId 클레임 → 없으면 `/member/profile`)가 필요 없습니다.
- `/mood-diary/search/{memberId}` 는 그보다 먼저(2026-11) 제거됐습니다 (404).

**응답이 바뀐 API (별칭 없음, 지금 앱 코드로도 동작)** — 성공 문구(text/plain)만 주던 6개가 `204 No Content` 입니다.
앱은 문구를 쓰지 않고, `responseType: 'text'` 로 받으면 빈 본문이라 그대로 성공입니다. 앱 정리: `responseType: 'text'` 를 빼고 반환 타입을 `void` 로.

| API | 예전 | 지금 | 앱 (`src/api`) |
| --- | --- | --- | --- |
| `POST /auth/signup` | `200` "회원가입 성공" | `204` | `auth.ts` `signup` |
| `POST /auth/logout` | `200` "로그아웃 완료 - …" | `204` | `auth.ts` `logout` |
| `DELETE /auth/account` | `200` "회원 탈퇴가 예약되었습니다. …" | `204` | `auth.ts` `deleteAccount` |
| `DELETE /auth/sessions/{sessionId}` | `200` "세션이 종료되었습니다." | `204` | `auth.ts` `terminateSession` |
| `DELETE /auth/sessions` · `?exceptCurrent=true` | `200` "…세션이 종료되었습니다." | `204` | `auth.ts` `terminateAllSessions` · `terminateOtherSessions` |
| `PUT /member/password` | `200` "비밀번호가 성공적으로 변경되었습니다" | `204` | `member.ts` `changePassword` |

**입력 검증 추가 (스케줄 등록·수정)**: 처방일수 `prescriptionDays` 1~365일 (넘으면 `400 INVALID_INPUT` + `violations.prescriptionDays`
"처방일수는 1~365일로 입력해 주세요."), 복용 시작일 `startOfAd` 오늘(04:00 기준) 1년 전 ~ 1년 뒤 (넘으면 `400 INVALID_START_DATE`, 수정은 시작일을 바꿀 때만).
앱은 이미 처방일수를 1~365 로 막고 시작일 기본값이 오늘이라 바꿀 것이 없습니다.

**Base URL**

| **환경** | **URL** | **비고** |
| --- | --- | --- |
| **Production** | `https://api.hamalog.shop` | Cloudflare Tunnel을 통한 보안 연결 |
| **Local Development** | `http://localhost:8080` | Docker Compose 로컬 환경 |

**에러 응답 규칙**

모든 에러 응답은 아래와 같이 일관된 형식을 따릅니다.

```json
{
  "code": "에러 코드",
  "message": "에러 메시지",
  "path": "/요청 경로",
  "violations": null,
  "timestamp": "2025-12-17T12:34:56.789",
  "traceId": "550e8400-e29b-41d4-a716-446655440000"
}
```

- 일부 에러는 추가 정보 `details` 를 함께 보냅니다 (예: `INSUFFICIENT_COINS` 의 `details.shortfall`, `ACCOUNT_DELETION_SCHEDULED` 의 `details.deletionDueAt`·`restoreToken`, `LOGIN_TEMPORARILY_LOCKED` 의 `details.retryAfterMinutes`). 추가 정보가 없으면 `details` 필드 자체가 없습니다.
- `429`(요청 과다·로그인 잠금)와 `503`(일시 장애)은 `Retry-After` 헤더(초)를 함께 보냅니다.
- 동시 충돌은 409 입니다: 같은 리소스를 거의 동시에 고쳐 버전이 어긋나면 `OPTIMISTIC_LOCK_FAILED`, 유니크 제약에 걸리면 `RESOURCE_CONFLICT` (예: 기록이 없던 같은 복용 회차를 두 기기가 정확히 동시에 처음 기록). 다시 요청하면 됩니다.
- **409 는 "이미 있음"(유니크 충돌)일 때만** 입니다. DB 의 다른 무결성 오류(값이 컬럼보다 김·FK 등)는 서버 버그라 `500 DATABASE_ERROR` 입니다 (예전에는 409 `RESOURCE_CONFLICT` 로 보였음).
- HTTP 상태는 에러 코드마다 하나로 정해져 있습니다 (아래 **에러 코드 목록**). `5xx` 는 서버 문제(서버가 알림을 받음, 잠시 후 재시도), `4xx` 는 요청을 고쳐야 하는 오류입니다.
- 입력값 검증 실패(`400 INVALID_INPUT`) 와 JSON 형식 오류(`400 MESSAGE_NOT_READABLE`) 는 `violations` 에 `{필드: 이유}` 를 담습니다. JSON 오류 메시지는 필드 이름만 알려 주고 내부 클래스 이름·허용 값 목록은 담지 않습니다.
  예) `{"status":"EATEN"}` → `"message": "'status' 값의 형식이 올바르지 않습니다."`, `"violations": {"status": "형식이 올바르지 않습니다."}`

**입력 한도** (UX 확정. 넘으면 `400 INVALID_INPUT` + `violations.{필드}` 에 한도 메시지)

- **글자 수 = 보이는 글자(grapheme) 수** (QA-015): 한글·영문 1자, 이모지 `💊` 1자, ZWJ 이모지 `👨‍👩‍👧‍👦`·국기 `🇰🇷`·피부색 `👍🏽`·키캡 `1️⃣`·결합 문자 `é` 도 각각 1자. 앱의 글자 수 표시도 같은 기준(JS `Intl.Segmenter('ko', {granularity: 'grapheme'})`)으로 맞춘다.
- 결합 문자 남용을 막으려고 UTF-16 길이도 `한도 × 8` 까지만 받는다 (예: 20자 필드는 UTF-16 160 단위 - 가족 이모지만 20개(220)는 400). 보통 글에는 해당하지 않는다.

| 필드 | 한도 | 넘었을 때 메시지 (예) |
| --- | --- | --- |
| 약 이름 `name` · 병원 이름 `hospitalName` (스케줄 등록·수정) | 20자 | 약 이름은 20자까지 입력할 수 있어요. |
| 복약 그룹 이름 `name` | 20자 | 그룹 이름은 1~20자로 입력해 주세요. |
| 마음 일기 자유 형식 `freeContent` | 1,500자 | 일기는 1,500자까지 쓸 수 있어요. |
| 마음 일기 템플릿 답 `templateAnswer1~4` | 문항당 500자 | 답변은 문항당 500자까지 쓸 수 있어요. |
| 증상 직접 입력 `name` (`POST /side-effect/custom`) | 20자 | 증상 이름은 20자까지 입력할 수 있어요. |
| 약 메모 `memo` (스케줄 등록·수정) | 200자 (예전 500자) | 메모는 200자까지 입력할 수 있어요. |
| 복약 그룹 설명 `description` | 100자 (예전 255자) | 그룹 설명은 100자까지 입력할 수 있어요. |
| 회원 이름 `name` (가입·프로필 수정) | 15자 | 이름은 15자까지 입력할 수 있어요. |
| 닉네임 `nickName` (가입·프로필 수정) | 10자 (한글·영문·숫자만, 아래 규칙) | 닉네임은 10자까지 입력할 수 있어요. |

- 한도 안의 값은 한글·이모지여도 저장됩니다. 일기 본문은 암호화하면 길이가 4배 가까이 늘어 예전에는 한글 115자(템플릿)·365자(자유)부터 409 `RESOURCE_CONFLICT` 로 실패했습니다 — 서버 컬럼을 늘려 고쳤습니다.

**HTTP 상태 코드**

| **코드** | **의미** | **설명** |
| --- | --- | --- |
| **200** | 성공 | 요청 처리 완료 |
| **201** | 생성 성공 | 리소스 생성 완료 |
| **204** | 삭제 성공 | 본문 없음 |
| **400** | 잘못된 요청 | 클라이언트 측 오류 |
| **401** | 인증 실패 | 유효하지 않은 토큰 또는 자격 증명 |
| **403** | 권한 없음 | 약관 미동의 쓰기·탈퇴 예정 계정 등 (다른 사용자의 데이터는 403 이 아니라 **404** — 아래 규칙) |
| **404** | 리소스 없음 | 요청한 리소스를 찾을 수 없음 |
| **405** | 메서드 없음 | 지원하지 않는 HTTP 메서드 (`METHOD_NOT_ALLOWED`) |
| **409** | 충돌 | 회원가입 중복, 같은 복용 회차 중복 기록, 동시 충돌(유니크), 코인 부족, 미보유 아이템 착용, 이어받을 수 없는 소셜 계정 등 |
| **413** | 너무 큼 | 업로드 파일 5MB 초과 (`FILE_SIZE_EXCEEDED`) |
| **415** | 형식 없음 | 지원하지 않는 Content-Type (`UNSUPPORTED_MEDIA_TYPE`) |
| **429** | 요청 과다 | 레이트 리밋 초과(`TOO_MANY_REQUESTS`, 인증이 필요한 모든 API), 로그인 실패 잠금(`LOGIN_TEMPORARILY_LOCKED`), 비밀번호 변경 잠금(`PASSWORD_CHANGE_TEMPORARILY_LOCKED`), 내보내기 진행 중(`EXPORT_IN_PROGRESS`). `Retry-After` 헤더 |
| **500** | 서버 에러 | 서버 내부 문제 (`INTERNAL_ERROR`, `DATABASE_ERROR`, `FILE_SAVE_FAIL`) |
| **502 / 503 / 504** | 외부 연동 | Google 등 외부 서버 오류 / 설정 안 됨 / 시간 초과 |
| **503** | 일시 장애 | 인증 확인 중 DB·Redis 장애(`SERVICE_UNAVAILABLE`, `Retry-After: 5`), 동시 내보내기 한도(`SERVICE_UNAVAILABLE`, `Retry-After: 10`). **로그아웃시키지 말고** 잠시 뒤 다시 시도 |

> **남의 데이터 = 404 (2026-11-30)**: 다른 회원의 약·기록·일기·수면·증상·복용 시각·그룹을 id 로 요청하면, 없는 id 와 똑같이 그 리소스의 `404 *_NOT_FOUND` 를 준다 (403/404 차이로 남의 id 가 있는지 알아낼 수 없게). 다른 기기에서 지운 항목을 열 때도 같은 404 다.

---

**API 엔드포인트**

**인증 API (`/auth`, `/oauth2`)**

| **기능** | **EndPoint** | **Method** | **비고** |
| --- | --- | --- | --- |
| 회원가입 | `/auth/signup` | `POST` | 이메일 형식 필수, 필수 약관 동의 필수. `204` |
| 이메일 가입 여부 확인 | `/auth/check-email` | `POST` | 2단계 로그인용, 인증 레이트 리밋 |
| 일반 로그인 | `/auth/login` | `POST` | JWT 토큰 반환. 웹 앱은 refresh token 을 쿠키로 ([웹 앱 refresh 쿠키](#web-refresh-cookie)) |
| Google 로그인 | `/oauth2/google/token` | `POST` | Google ID 토큰 교환 ([Google 로그인](#google-login)). 처음이면 가입. 웹 앱은 refresh 쿠키 |
| 토큰 갱신 | `/auth/refresh` | `POST` | Refresh Token 로테이션 (같은 세션 유지). 웹 앱은 본문 없이 쿠키로 → 새 쿠키 |
| 로그아웃 | `/auth/logout` | `POST` | 현재 세션 종료 (refresh token 폐기 + access token 즉시 401). `204`. 웹 앱이면 refresh 쿠키도 지움 |
| 회원 탈퇴 | `/auth/account` | `DELETE` | `204`. 30일 뒤 최종 삭제 예약, 접수 즉시 모든 기기 로그아웃. **유예 중에는 로그인 불가 (403)** |
| 탈퇴 취소 (계정 복구) | `/auth/account/restore` | `POST` | 인증 불필요. 로그인 403 의 `restoreToken`(5분·1회용)으로 탈퇴 예약 취소 + 로그인 응답. 웹 앱은 refresh 쿠키 |
| refresh token 으로 로그아웃 | `/auth/logout/refresh-token` | `POST` | 인증 불필요, 본문 `{"refreshToken"}` (웹 앱은 본문 없이 쿠키로 → 쿠키 지움). 그 토큰의 세션 종료 (access token 만료 뒤에도). 항상 `204` |
| CSRF 토큰 발급 | `/auth/csrf-token` | `GET` | 60분 TTL. **운영(prod)은 꺼짐 (404)** — 쿠키(`auth_token`) 인증 흐름 전용 (그 쿠키를 주던 웹 카카오 로그인은 2026-12 제거) |
| CSRF 토큰 상태 | `/auth/csrf-status` | `GET` | 개발·디버깅용. **운영(prod)은 꺼짐 (404)** |
| 로그인 기록 조회 | `/auth/login-history?page&size` | `GET` | 최근 90일, 실패 포함, `recentFailedCount` |
| 로그인한 기기(세션) 조회 | `/auth/sessions` | `GET` | `isCurrentSession`(이 기기) 맨 위, `deviceName` |
| 세션 종료 (그 기기 로그아웃) | `/auth/sessions/{session-id}` | `DELETE` | `204`. 그 기기의 다음 요청부터 401 |
| 다른 기기에서 모두 로그아웃 | `/auth/sessions?exceptCurrent=true` | `DELETE` | `204`. **이 기기는 유지** |
| 모든 기기에서 로그아웃 | `/auth/sessions` | `DELETE` | `204`. 이 기기 포함 전부 |

> - **인증 레이트 리밋** (`/auth/signup`, `/auth/login`, `/auth/check-email`, `/oauth2/google/token`, `/auth/logout`, `/auth/logout/refresh-token`, `/auth/account/restore`): 본문에 `loginId` 가 있는 API 는 **IP + loginId 당 분 5회·시간 20회**, 그리고 모든 인증 API 를 합쳐 **IP 당 분 30회·시간 300회** (통신사 공유 IP 에서 다른 사용자와 한도를 나누지 않도록). 초과 시 `429 TOO_MANY_REQUESTS` + `Retry-After`(초).
> - **인증이 필요한 모든 API 레이트 리밋** (2026-11-30 부터, `/member/**`·`/auth/sessions` 등 포함): access token 의 **회원 당** 분 120회·시간 3000회 (토큰이 없거나 서명이 틀리면 IP 당). 여기에 더해 건강 기록 쓰기(`/medication-record`, `/medication-doses`, `/medication-schedule`, `/side-effect`)는 분 60회·시간 1000회, 무거운 조회(`/export/**`, `/report`, `/medication-stats/**`, `/home/calendar`)는 분 30회·시간 300회를 함께 센다. 응답 헤더 `X-RateLimit-Limit-Minute`·`X-RateLimit-Limit-Hour` 는 그 경로의 가장 좁은 한도. 세지 않는 경로: `/auth/refresh`, `/error`, 문서·헬스체크 (예전 웹 OAuth2 흐름 `/oauth2/authorization/**`·`/login/oauth2/**` 는 2026-12 제거 — 이제 다른 경로처럼 센다).
> - IP 로 세는 한도에서 IPv6 주소는 앞 64비트(/64)로 묶는다 (주소 끝만 바꿔 가며 새 한도를 받지 못하게). 운영 nginx 의 요청 제한도 같은 기준이다.
> - **로그인 실패 잠금** (이메일 로그인, IP 와 무관): 같은 계정으로 15분 안에 **10번** 틀리면 15분 동안 `429 LOGIN_TEMPORARILY_LOCKED` (잠그는 그 10번째 실패부터). 잠긴 동안은 맞는 비밀번호도 429. 횟수는 서버가 찾은 **회원 단위**로 세므로 대소문자·앞뒤 공백만 다른 이메일도 같은 계정이다. **없는 이메일도 같은 방식·같은 응답**이라 응답으로 가입 여부를 알 수 없다. 맞는 비밀번호로 로그인하면 실패 횟수는 0 으로.
> - **비밀번호 변경 잠금** (`PUT /member/password`): 현재 비밀번호를 회원별로 15분 안에 **5번** 틀리면 15분 동안 `429 PASSWORD_CHANGE_TEMPORARILY_LOCKED` + `details.retryAfterMinutes` + `Retry-After`. 잠그는 응답과 함께 **그 요청의 세션이 끝난다** (아래 [비밀번호 변경 요청](#password-change)).
> - 경로는 서버가 디코딩해서 판단한다. `%2F`·`%2E`·`%5C`·`%25` 처럼 구분자·점·퍼센트를 인코딩한 경로는 `400 INVALID_REQUEST_PATH` (앱은 쓸 일이 없다).
> - **카카오·Apple 로그인 제거 (2026-12, 소유자 결정 → Google 로그인)**: `POST /oauth2/kakao/token`, `POST /oauth2/apple/token`, `POST /oauth2/apple/notifications`, 웹 카카오 로그인(`/oauth2/authorization/kakao` → `/login/oauth2/code/kakao`, `auth_token` 쿠키), 예전 RN 리다이렉트(`GET /oauth2/auth/kakao…`)는 모두 없다. `/oauth2/**` 아래의 없는 경로는 `404 RESOURCE_NOT_FOUND`, `/login/oauth2/code/kakao` 는 공개 경로가 아니라 `401`. 탈퇴 때 Apple 토큰 폐기도 없앴다. 남아 있는 `KAKAO`·`APPLE` 회원(로컬·개발 DB)은 읽히고 이미 받은 세션은 만료까지 쓸 수 있지만 **새로 로그인할 수 없다** (비밀번호 로그인도 안 된다).
> - 앱은 모든 요청에 `X-Client: hamalog-app/{버전} ({iOS|Android|Web})` 헤더를 붙인다 (예: `hamalog-app/1.0 (iOS)`). 서버가 로그인한 기기 이름("iPhone · 하마로그 앱")을 만드는 데 쓴다 (CORS 허용 헤더). `Web` 이면 브라우저 · 운영체제("Chrome · Mac")로 만든다.

<a id="web-refresh-cookie"></a>
**웹 앱 refresh 쿠키 (2026-12-05) — https://hamalog.shop (Expo web) 전용**

웹 앱이 refresh token 을 localStorage 에 두면 XSS 한 번으로 7일짜리 토큰이 새어 나간다. 그래서 웹 앱에는 refresh token 을 **HttpOnly 쿠키**로만 준다 (JS 로 읽을 수 없음). 네이티브 앱(iOS·Android, SecureStore)은 바뀌지 않는다 — 본문 토큰, 쿠키 없음.

- **웹 앱으로 보는 요청**: `X-Client: hamalog-app/{버전} (Web)` (예: `hamalog-app/1.0 (Web)`, 대소문자 무시). `(iOS)`·`(Android)`·헤더 없음은 지금과 같다.
- **쿠키**: `Set-Cookie: hamalog_refresh=<64자 hex>; Path=/auth; Max-Age=604800; Expires=…; Secure; HttpOnly; SameSite=Strict`
  - `Domain` 없음 → `api.hamalog.shop` 에만 붙는 호스트 전용 쿠키. `Path=/auth` → `/auth/**` 요청에만 붙는다.
  - `Max-Age` = refresh token 수명(7일). 갱신할 때마다 새 쿠키로 다시 7일.
  - hamalog.shop 과 api.hamalog.shop 은 **같은 사이트**라 `SameSite=Strict` 여도 웹 앱의 `fetch` 에는 붙고, 다른 사이트에서 시작한 요청에는 붙지 않는다.
- **쿠키를 주는 응답** (웹 앱일 때): `POST /auth/login`, `POST /oauth2/google/token`, `POST /auth/account/restore`, `POST /auth/refresh`. 본문 형식은 같고 **`refresh_token` 만 `null`** (키는 그대로 — 파서가 깨지지 않게). `access_token`·`expires_in`·`member_id`·`terms_consent_required` 는 그대로.
- **쿠키를 읽는 요청**: `POST /auth/refresh`, `POST /auth/logout/refresh-token` — 본문에 `refreshToken` 이 **없을 때만** 쿠키를 쓴다 (본문에 있으면 예전처럼 본문 토큰).
- **쿠키를 지우는 응답** (`Set-Cookie: hamalog_refresh=; Path=/auth; Max-Age=0; …` — 같은 Path·속성): `POST /auth/logout/refresh-token`, `POST /auth/logout`, `DELETE /auth/account`, `DELETE /auth/sessions/{이 기기 sessionId}`, `DELETE /auth/sessions` (`exceptCurrent` 없이·`false`). 다른 기기 세션만 끝내는 호출(`DELETE /auth/sessions/{다른 sessionId}`, `exceptCurrent=true`)은 쿠키를 건드리지 않는다.
- **갱신이 실패해도 쿠키는 건드리지 않는다** (지우지 않음). 동시에 갱신한 다른 탭이 방금 받은 새 쿠키를 지우지 않기 위해서다. 남은 쿠키는 이미 쓸 수 없는 값이고 다음 로그인이 덮어쓴다.

**웹 앱이 지킬 것 (프론트 계약)**

1. API 서버(`https://api.hamalog.shop`) 호출은 **모두 `credentials: 'include'`** (쿠키를 받는 로그인·복구 응답 포함 — 빠지면 브라우저가 `Set-Cookie` 를 저장하지 않는다).
2. 모든 요청에 **`X-Client: hamalog-app/{버전} (Web)`** (지금처럼). 쿠키로 갱신·로그아웃할 때는 **필수**다 — 이 헤더 때문에 브라우저가 CORS preflight 를 먼저 보내고, 허용 출처가 아니면 본 요청을 보내지 않는다.
3. access token 은 **메모리에만** (localStorage·sessionStorage 금지). 다른 API 는 지금처럼 `Authorization: Bearer {access_token}`.
4. **페이지를 열 때(새로고침 포함) `POST /auth/refresh` 한 번** — 본문 없이(또는 `{}`), `credentials: 'include'`, `X-Client`:
   - `200` → 로그인 상태. 본문 `access_token` 을 메모리에, `expires_in`(초) 전에 다시 `POST /auth/refresh`. 응답의 새 쿠키는 브라우저가 알아서 저장한다.
   - `401` (코드 무관) → 로그아웃 상태 → 시작 화면. `REFRESH_TOKEN_MISSING` = 쿠키 없음(첫 방문·로그아웃 뒤·브라우저가 만료된 쿠키를 지움·`credentials` 빠짐), `INVALID_REFRESH_TOKEN` = 모르는 토큰, `REFRESH_TOKEN_EXPIRED` = 만료, `REFRESH_TOKEN_REVOKED` = 폐기(다른 곳에서 로그아웃·세션 종료·탈취 의심·동시 갱신에서 짐).
   - `403 ACCOUNT_DELETION_SCHEDULED` → 시작 화면 (다시 로그인하면 복구 안내를 받는다).
   - `403 REFRESH_COOKIE_REJECTED` → 앱 버그(`X-Client` 누락·허용되지 않은 출처). 시작 화면으로 보내고 오류를 기록.
   - 네트워크 오류·`429`·`5xx`(`503 SERVICE_UNAVAILABLE` 포함) → **로그아웃하지 말고** `Retry-After` 뒤 다시 시도.
5. **로그아웃**: `POST /auth/logout/refresh-token` — 본문 없이, `credentials: 'include'`, `X-Client`. 항상 `204` + 쿠키 지움 (access token 이 만료됐어도, 쿠키가 이미 없어도). 그 뒤 메모리의 access token 을 버린다.
6. **탭 여러 개**: 탭 사이 갱신은 `navigator.locks` 로 하나씩. 앞 탭이 끝나면 브라우저 쿠키가 이미 새 값이므로 다음 탭은 그냥 `POST /auth/refresh` 를 다시 부르면 된다. 서버도 막아 준다: 같은 브라우저(IP·User-Agent·`X-Client` 같음)가 **10초 안에 같은 옛 쿠키**로 다시 갱신하면 같은 새 refresh token 을 다시 주고 **`Set-Cookie` 도 다시 심는다** (`200`). 정말 동시에 DB 에서 겹친 쪽은 `401 REFRESH_TOKEN_REVOKED` 일 수 있다 (세션은 살아 있음, 쿠키도 그대로) → 락 안에서 한 번 더 갱신하면 된다.
7. **예전 웹 앱이 localStorage 에 둔 refresh token 옮기기** (한 번만): 시작할 때 localStorage 에 refresh token 이 있으면 `POST /auth/refresh` 본문 `{"refreshToken": "<그 값>"}` + `X-Client (Web)` + `credentials: 'include'` 로 보낸다 → `200` 이면 서버가 새 토큰을 **쿠키로** 주므로(본문은 `null`) 로그인이 그대로 이어진다. 결과와 관계없이 localStorage 의 토큰은 지운다.
8. 쿠키 요청 오류 정리: `401 REFRESH_TOKEN_MISSING`(웹 앱인데 본문·쿠키 모두 없음 — 갱신만, 로그아웃은 `204`), `403 REFRESH_COOKIE_REJECTED`(쿠키로 왔는데 `X-Client (Web)` 없음 또는 `Origin` 이 허용 목록 밖). 다른 사이트 `Origin` 은 CORS 단계에서 먼저 `403` (본문 `Invalid CORS request`, JSON 아님).

**CORS (웹 앱)**

- 허용 출처는 **정확한 값만** (`hamalog.cors.allowed-origins` / 운영 `ALLOWED_ORIGINS`, 예: `https://hamalog.shop`). `*`·`https://*.…` 같은 와일드카드는 서버가 버린다 (자격 증명 CORS 라).
- 허용 출처의 응답: `Access-Control-Allow-Origin: <그 출처>` + `Access-Control-Allow-Credentials: true`. preflight 는 `X-Client`·`Authorization`·`Content-Type` 등을 허용하고 1시간 캐시(`Access-Control-Max-Age: 3600`). 다른 출처의 preflight 는 `403`.
- 쿠키로 오는 갱신·로그아웃은 서버가 `Origin` 을 한 번 더 확인한다 (있으면 허용 출처여야 함).

**로컬 개발 (웹)**

- 웹 개발 서버 `http://localhost:8081` → API `http://localhost:8080` (`local` 프로필, 허용 출처에 `http://localhost:8081` 포함). 웹 앱의 API 주소도 **`localhost`** 로 (한쪽만 `127.0.0.1` 이면 다른 사이트가 되어 `SameSite=Strict` 쿠키가 붙지 않고 CORS 출처도 어긋난다).
- `localhost:8081` 과 `localhost:8080` 은 포트만 달라 **같은 사이트**다 → `SameSite=Strict` 쿠키가 붙는다. `credentials: 'include'` 는 운영과 같다.
- `local` 프로필의 쿠키에는 **`Secure` 가 없다** (`hamalog.security.refresh-cookie.secure=false`). Chrome·Firefox 는 http://localhost 의 `Secure` 쿠키를 받지만(MDN [Set-Cookie](https://developer.mozilla.org/en-US/docs/Web/HTTP/Reference/Headers/Set-Cookie): "The https: requirements are ignored when the Secure attribute is set by localhost"), **Safari(WebKit)는 받지 않는다** ([WebKit bug 218980](https://bugs.webkit.org/show_bug.cgi?id=218980), 아직 열림). 이 설정은 local·test 프로필에서만 쓸 수 있고 운영(prod)에서 `false` 면 서버가 뜨지 않는다.
- 브라우저 개발자 도구 Application → Cookies → `http://localhost:8080` 에서 `hamalog_refresh` 가 보이면 정상 (값은 JS 로 읽히지 않는다).

**로그인 세션 (기기별 로그아웃)**

- 로그인할 때마다(이메일·Google) **세션**이 하나 생긴다. 세션 ID(`sessionId`)는 access token 의 `sid` 클레임, 그 세션의 refresh token, 로그인 기록에 같이 남는다.
- `POST /auth/refresh` 는 **사용한 refresh token 만** 폐기하고 같은 세션의 새 토큰을 준다. 다른 기기의 세션은 영향을 받지 않는다.
  - 같은 refresh token 으로 **동시에 두 번** 갱신해도 새 토큰은 하나만 나온다: 진 쪽은 `401 REFRESH_TOKEN_REVOKED`(세션은 유지, 이긴 쪽이 받은 새 토큰으로 계속)이거나, 이긴 쪽이 끝난 뒤에 처리됐으면 **같은 새 토큰**을 `200` 으로 받는다. 앱은 갱신을 한 번에 하나만 보내는 것을 권장 (single-flight).
  - **10초 재사용 유예** (2026-11-30, 예전 30초): 갱신한 지 10초 안에 같은 옛 refresh token 이 **같은 클라이언트**(IP — IPv6 는 /64 — · User-Agent · `X-Client`)에서 다시 오면 그때 준 새 refresh token 을 그대로 다시 준다 (응답을 못 받고 재시도한 앱이 로그아웃되지 않게). **다른 클라이언트**에서 오면 탈취로 보고 그 세션을 끝낸다. 서버를 다시 띄운 직후 등 기록이 없으면 `401 REFRESH_TOKEN_REVOKED`(세션 유지).
  - 폐기된 지 10초가 넘은 refresh token 이 다시 오면 탈취로 보고 **그 세션만** 끝낸다 (그 기기 로그아웃, 다른 기기는 유지).
  - 갱신 오류: `401 INVALID_REFRESH_TOKEN`(없는 토큰) · `401 REFRESH_TOKEN_EXPIRED` · `401 REFRESH_TOKEN_REVOKED`(폐기·종료된 세션) · 웹 앱만 `401 REFRESH_TOKEN_MISSING`(쿠키 없음)·`403 REFRESH_COOKIE_REJECTED`. 어느 것이든 앱은 시작 화면으로 간다.
  - 탈퇴 유예 중인 회원의 refresh 는 `403 ACCOUNT_DELETION_SCHEDULED`(`details.deletionDueAt` 만, 복구 토큰 없음) 이고 그 세션은 끝난다. 앱은 시작 화면 → 로그인하면 복구 안내를 받는다.
  - 서버는 refresh token 원문을 저장하지 않는다 (SHA-256 해시만). 앱이 받은 값만 유효하다.
- **refresh token 으로 로그아웃** (`POST /auth/logout/refresh-token`, 인증 헤더 불필요): `{"refreshToken": "…"}` 의 세션을 끝낸다 (웹 앱은 본문 없이 쿠키로, 응답이 쿠키를 지운다). access token 이 만료돼 `POST /auth/logout` 이 401 이 되는 경우에도 서버 세션이 끝나므로 **앱 로그아웃은 이 API 를 권장**한다. 로테이션으로 이미 폐기된 같은 세션의 옛 토큰이어도 그 세션을 끝낸다. 없는·이미 끝난 토큰도 `204` (토큰이 유효한지 알려 주지 않음), `refreshToken` 누락은 `400`. 인증 레이트 리밋(IP 당) 대상.
- 세션을 끝내면(그 기기 로그아웃, 다른 기기 모두 로그아웃, 로그아웃, 회원 탈퇴 접수, 비밀번호 변경 잠금) 그 세션의 refresh token 이 폐기되고, **이미 발급된 access token 도 다음 요청부터 `401 INVALID_TOKEN`** 이다 (만료를 기다리지 않음). 앱은 401 → refresh 시도 → 401 이면 시작 화면으로 간다.
- 세션은 마지막 refresh token 만료(7일, 갱신할 때마다 연장) 후 목록에서 빠진다.
- **비밀번호를 바꾸면**(`PUT /member/password`) 이 기기만 남기고 다른 기기의 세션은 모두 끝난다 (그 기기들은 다음 요청부터 401).
- access token 은 모두 세션(`sid`)에 묶인다. `sid` 없는 토큰은 받지 않는다 (401). 토큰의 `memberId` 가 subject(로그인 ID)로 찾은 회원과 다르면(탈퇴 뒤 같은 이메일로 다시 가입한 회원 등) 역시 401.
- 인증 확인 중 서버의 DB·Redis 장애는 401 이 아니라 `503 SERVICE_UNAVAILABLE` 이다 → 앱은 **토큰을 지우거나 로그아웃하지 말고** `Retry-After` 뒤 다시 시도한다.

**인증 API 데이터 구조**

**비밀번호·닉네임 규칙 (회원가입·비밀번호 변경·프로필 수정 공통)**

| **항목** | **규칙** | **위반 시 메시지 (`violations.<필드>`)** |
| --- | --- | --- |
| 비밀번호 | 8~20자, 영문·숫자·특수문자 각 1자 이상. 특수문자 = 공백을 뺀 ASCII 기호 `` !"#$%&'()*+,-./:;<=>?@[\]^_`{\|}~ ``. 한글·공백 불가 | 비밀번호는 영문, 숫자, 특수문자를 섞어 8~20자로 입력해 주세요. |
| 닉네임 | 한글(완성형)·영문·숫자 1~10자 (`하마2` 가능), 공백·특수문자 불가 | 닉네임은 한글, 영문, 숫자 1~10자로 입력해 주세요. |

> 로그인(`/auth/login`)은 규칙 변경 전 가입자를 위해 6자 이상이면 받는다.

**회원가입 요청** (`POST /auth/signup`)

```json
{
  "loginId": "user@example.com",
  "password": "Hamalog123!",
  "name": "홍길동",
  "nickName": "하마2",
  "phoneNumber": "01012345678",
  "birth": "1990-01-01",
  "agreements": {
    "required": { "ageOver14": true, "termsOfService": true, "privacyPolicy": true, "sensitiveInfo": true },
    "optional": { "nightNotification": true, "marketing": false, "marketingThirdParty": false },
    "version": "v2"
  }
}
```

- 응답: `204` 본문 없음 (2026-11 전에는 `200` + 안내 문구). 가입 후 앱이 `/auth/login` 으로 자동 로그인한다.
- `agreements` (약관 동의 객체, `POST /member/terms` 와 같은 모양)
  - `required` 4개(`ageOver14`·`termsOfService`·`privacyPolicy`·`sensitiveInfo`)는 **모두 true** 여야 한다. 하나라도 false 거나 **빠지면** `400 INVALID_INPUT` + `violations["agreements.required.<항목>"]` (항목마다 하나씩, 빠진 항목도 false 와 같은 메시지 — 예전에는 빠진 항목만 violations 없는 `TERMS_REQUIRED_NOT_AGREED` 였다).
  - `optional` 3개(야간 알림 수신·홍보 및 마케팅 이용·마케팅 개인정보 제3자 제공)는 생략하면 모두 미동의.
  - `version` 은 서버의 현재 약관 버전(`hamalog.terms.version`, 현재 `v2` — 건강 정보 처리 동의 추가, D42)과 같아야 한다. 다르면 `400 TERMS_VERSION_MISMATCH` (가입도 되지 않음). 약관을 개정하면 서버 설정과 앱 상수를 함께 올린다.
- `loginId` 는 앞뒤 공백을 지우고 소문자로 바꿔 저장한다. 출력 가능한 **ASCII 이메일만** (100자 이하, 최상위 도메인 영문 2자 이상 또는 punycode `xn--…`, 한글 도메인은 punycode 로). 아니면 `400 INVALID_INPUT` + `violations.loginId` "영문 이메일 주소만 쓸 수 있어요. 공백이나 한글·전각 문자가 들어 있지 않은지 확인해 주세요. (한글 도메인은 xn-- 로 시작하는 주소로)" (100자 초과는 "Login ID must be no more than 100 characters.", 예전에는 500).
- 이미 가입된 이메일: `409 DUPLICATE_MEMBER`.
- 소셜 로그인 내부 주소(`…@oauth2.internal` 과 그 하위 도메인, 대소문자 변형 포함): `400 RESERVED_EMAIL_DOMAIN` (`POST /auth/check-email` 도 같음). 서버는 DB 가 그 소셜 내부 ID 와 같다고 보는 주소도 거절한다.

```json
{
  "code": "INVALID_INPUT",
  "message": "Request data validation failed",
  "path": "/auth/signup",
  "violations": {
    "password": "비밀번호는 영문, 숫자, 특수문자를 섞어 8~20자로 입력해 주세요.",
    "agreements.required.ageOver14": "만 14세 이상만 가입할 수 있어요. 만 14세 이상 항목에 동의해 주세요."
  },
  "timestamp": "2026-11-29T10:00:00",
  "traceId": "..."
}
```

**로그인 응답** (`/auth/login`, `/oauth2/google/token`, `/auth/account/restore` 공통)

```json
{
  "access_token": "eyJhbGciOiJIUzI1NiJ9...",
  "refresh_token": "3f2b...",
  "expires_in": 1800,
  "token_type": "Bearer",
  "member_id": 1,
  "terms_consent_required": false,
  "email_account_exists": false
}
```

- `email_account_exists`: **Google 로그인 전용** ([Google 로그인](#google-login) 의 '같은 이메일 계정 안내'). 그 밖의 로그인은 늘 `false`.
- `terms_consent_required: true` = 약관 동의 기록이 없거나(Google 첫 가입, 이전 회원) 약관이 개정됨 → 앱은 홈 대신 약관 화면을 띄우고 `POST /member/terms` 를 보낸다. 프로필의 `termsConsentRequired` 와 같은 값이다.
- 웹 앱(`X-Client: hamalog-app/… (Web)`)은 `"refresh_token": null` 이고 refresh token 은 `Set-Cookie: hamalog_refresh` 로 온다 ([웹 앱 refresh 쿠키](#web-refresh-cookie)). `/auth/account/restore`·`/auth/refresh` 응답도 같다.

**로그인 오류 (이메일·Google 공통)**

| 상황 | 응답 | 앱 처리 |
| --- | --- | --- |
| 이메일 형식 아님 (공백·한글·전각·결합 문자 등 ASCII 아닌 글자, 2026-11-30) | `400 INVALID_INPUT` + `violations.loginId` | 입력란 아래 메시지 표시 |
| 이메일·비밀번호 불일치 (없는 이메일 포함) | `401 UNAUTHORIZED` "아이디 또는 비밀번호가 올바르지 않습니다." | 다시 입력 |
| 같은 계정으로 15분 안에 10번 실패 | `429 LOGIN_TEMPORARILY_LOCKED` + `details.retryAfterMinutes` + `Retry-After`(초) | "N분 뒤 다시 시도해 주세요" |
| 탈퇴 유예 중 (본인 확인은 성공) | `403 ACCOUNT_DELETION_SCHEDULED` + `details.{deletionDueAt, restoreToken, restoreTokenExpiresIn}` | "탈퇴를 취소할까요?" → 예: `POST /auth/account/restore` |
| 소셜 계정이 같은 내부 ID 의 다른 계정과 겹침 (Google) | `409 SOCIAL_ACCOUNT_CONFLICT` | 고객센터 안내 |

```json
{
  "code": "LOGIN_TEMPORARILY_LOCKED",
  "message": "로그인 시도가 너무 많아요. 잠시 후 다시 시도해 주세요.",
  "path": "/auth/login",
  "violations": null,
  "details": { "retryAfterMinutes": 15 },
  "timestamp": "2026-11-29T10:00:00",
  "traceId": "..."
}
```

```json
{
  "code": "ACCOUNT_DELETION_SCHEDULED",
  "message": "탈퇴를 신청한 계정이에요. 탈퇴를 취소하면 다시 이용할 수 있어요.",
  "path": "/auth/login",
  "violations": null,
  "details": {
    "deletionDueAt": "2026-12-29T10:00:00",
    "restoreToken": "q3P9mJx0r8kV2bL7cY5wN1tH6sD4fG8aZ0eU2iO9pQ4",
    "restoreTokenExpiresIn": 300
  },
  "timestamp": "2026-11-29T10:00:00",
  "traceId": "..."
}
```

- 이메일은 **비밀번호가 맞을 때만** 403 이다 (틀리면 계속 401 → 비밀번호를 모르면 탈퇴 여부를 알 수 없다). Google 은 ID 토큰 검증이 끝난 뒤 403.
- `refresh`·기존 access token 으로 오는 요청에는 `restoreToken` 이 없다 (`details.deletionDueAt` 만). 복구는 다시 로그인해서 받은 토큰으로 한다.

**탈퇴 취소 (계정 복구)** (`POST /auth/account/restore`, 인증 불필요)

```json
{ "restoreToken": "q3P9mJx0r8kV2bL7cY5wN1tH6sD4fG8aZ0eU2iO9pQ4" }
```

- 성공: `200` + **로그인 응답**과 같은 본문 (새 세션). 탈퇴 예약이 취소되어 30일 뒤 삭제되지 않는다.
- `restoreToken` 은 로그인 403 을 받은 뒤 **5분 동안 한 번만** 쓸 수 있고, 그 회원에게만 묶인다. 만료·이미 사용·위조, 또는 이미 복구한 계정(같은 회원의 다른 복구 토큰): `401 RESTORE_TOKEN_INVALID` → 앱은 "다시 로그인해 주세요" (다시 로그인하면 새 토큰이 나온다). 누락: `400`.
- 복구한 계정은 예정 시각이 지났어도 최종 삭제되지 않는다 (서버가 삭제 직전에 탈퇴 예약을 다시 확인한다).
- 인증 레이트 리밋 대상 (IP 당 분 30회).

**이메일 가입 여부 확인** (`POST /auth/check-email`, 인증 불필요)

```json
{ "loginId": "user@example.com" }
```

```json
{ "exists": true }
```

- 이메일 형식이 아니면 `400` (`violations.loginId`). 로그인·가입과 같은 규칙 (앞뒤 공백 제거·소문자 후 ASCII 이메일만).
- 소셜 로그인 내부 주소(`…@oauth2.internal`)는 `400 RESERVED_EMAIL_DOMAIN`.
- **계정 존재 노출에 대해**: 이 API 는 이메일이 가입돼 있는지 알려 주지만, `/auth/signup` 이 이미 중복 이메일에 `409 DUPLICATE_MEMBER` 를 주므로 새로 드러나는 정보는 없다. 대신 인증 레이트 리밋(IP + loginId 당 분 5회·시간 20회, IP 당 분 30회)으로 대량 조회를 막는다. 로그인 실패 메시지·로그인 잠금은 계속 "이메일 또는 비밀번호" 를 구분하지 않는다 (없는 이메일도 같은 응답).

<a id="google-login"></a>
**Google 로그인** (`POST /oauth2/google/token`, 인증 불필요, 2026-12)

```json
{ "idToken": "eyJhbGciOiJSUzI1NiIsImtpZCI6Ij..." }
```

- `idToken`: 클라이언트가 Google 에서 받은 **ID 토큰(JWT)** 원문. 필수, 4096자 이하 (누락·빈 값·초과는 `400 INVALID_INPUT` + `violations.idToken`). 다른 필드는 없다 (이름·이메일은 서버가 토큰에서 읽는다).
- 응답: 위 **로그인 응답**과 같다 (`200`). **웹 앱**(`X-Client: hamalog-app/… (Web)`)이면 `"refresh_token": null` + `Set-Cookie: hamalog_refresh=…` ([웹 앱 refresh 쿠키](#web-refresh-cookie), `/auth/login` 과 같은 계약 — `credentials: 'include'` 필수). 그 밖의 클라이언트는 본문에 `refresh_token`.
- **ID 토큰 받는 법 (클라이언트)**:
  - 웹: [Google Identity Services](https://developers.google.com/identity/gsi/web/guides/overview) 의 "Google 계정으로 로그인" 버튼·One Tap. `google.accounts.id.initialize({ client_id: <웹 클라이언트 ID>, callback })` 의 콜백 응답 `credential` 이 ID 토큰이다. 웹 클라이언트의 **승인된 JavaScript 원본**에 `https://hamalog.shop` (로컬은 `http://localhost`, `http://localhost:8081`) 이 있어야 한다. 웹 CSP 는 GIS 경로를 연다 (`deploy/nginx/web.conf`).
  - 네이티브(iOS·Android): 나중 (지금은 웹만 운영). 붙일 때 그 클라이언트 ID(또는 ID 토큰의 `aud`)를 `GOOGLE_CLIENT_IDS` 에 더한다.
- **서버 검증** (Google 문서 [Verify the Google ID token on your server side](https://developers.google.com/identity/gsi/web/guides/verify-google-id-token) 그대로, Google 의 tokeninfo API 는 부르지 않는다):
  - 서명: Google 공개키 `https://www.googleapis.com/oauth2/v3/certs` (JWK) 의 RSA 키, `alg = RS256`, 헤더 `kid` 로 고름. 공개키는 응답 `Cache-Control: max-age` 동안 캐시(헤더가 없으면 1시간, 최소 1분·최대 1일)하고, 모르는 `kid` 가 오면 한 번 다시 받는다(1분에 한 번까지).
  - `iss` = `accounts.google.com` 또는 `https://accounts.google.com`.
  - `aud`: 모든 값이 서버 설정 `GOOGLE_CLIENT_IDS`(쉼표 구분) 중 하나 — 지금은 **웹 클라이언트 ID**. 다른 앱용으로 발급된 토큰·믿지 않는 `aud` 가 섞인 토큰은 거부.
  - `exp`·`iat` 필수, 서버 시계와 60초 허용 오차 (만료·미래 발급 거부).
  - `email_verified == true` (`"true"` 문자열도 받음). 아니면 거부.
- **회원 식별 = `sub`** (Google: 바뀌지 않고 재사용되지 않는 계정 ID — 이메일은 바뀔 수 있어 식별에 쓰지 않는다). 내부 로그인 ID 는 `google_<sub>@oauth2.internal` (화면에 보여주지 않는다, 이메일 가입·`check-email` 에는 `400 RESERVED_EMAIL_DOMAIN`).
- **처음이면 가입** (`terms_consent_required: true` → 약관 화면 → `POST /member/terms`): `accountType: "GOOGLE"`, 닉네임 **`"구글유저"`** (앱은 이 값이면 닉네임 화면 — 기본값으로 `name` 을 제안), `name` = 토큰의 `name`(공백 정리·15자), `email` = 토큰의 `email`, 휴대폰·생년월일 `null` (받지 않는다, 이메일 가입의 '본인 정보' 단계는 없다 — 카카오·Apple 과 같음). 다음 로그인부터 이름·이메일은 **비어 있을 때만** 채운다 (앱에서 고친 이름을 덮지 않는다).
- **계정 연결 규칙 (이메일로 잇지 않는다)**: Google 이메일이 기존 **이메일 가입 계정과 같아도 그 계정으로 로그인되지 않고 별도의 GOOGLE 회원**이 생긴다 (`200`, 다른 `member_id`). 기존 계정은 그대로 비밀번호로 로그인한다. 이메일만 같다는 이유로 남의 계정에 들어가거나, 남이 미리 만들어 둔 계정을 떠안지 않기 위해서다 (카카오·Apple 때와 같은 규칙). 같은 내부 ID(`google_<sub>@oauth2.internal`)에 비밀번호 계정·다른 종류 계정이 있으면 `409 SOCIAL_ACCOUNT_CONFLICT` (이어받지 않음).
- **같은 이메일 계정 안내 (`email_account_exists`)**: 약관 동의가 필요한 Google 로그인(`terms_consent_required: true` — 첫 가입, 또는 약관 개정 뒤 아직 동의 전)이고, Google 이 확인한 이메일(앞뒤 공백 제거·소문자)로 가입한 **이메일 계정(`accountType: EMAIL`)** 이 따로 있으면 `true`. 그 밖엔 `false`. 앱은 약관 화면 맨 위에 "이 이메일로 가입한 계정이 따로 있어요 / 그 계정의 기록을 보려면 이메일과 비밀번호로 로그인해 주세요." + [이메일로 로그인] 을 띄운다 (막지 않는다 — 계정을 잇지도 않는다). Google 이 주인임을 확인한 주소에만 알리므로 남의 가입 여부를 묻는 통로가 되지 않는다.
- 같은 Google 계정의 첫 로그인이 동시에 여러 번 와도 모두 `200` 이고 회원은 하나만 생긴다.
- 탈퇴 유예 중이면 토큰 검증 뒤 `403 ACCOUNT_DELETION_SCHEDULED` + `restoreToken` (위 **로그인 오류**, 복구는 `POST /auth/account/restore`).
- 인증 레이트 리밋 대상 (IP 당 분 30회·시간 300회, 운영 nginx `auth_limit`).

| 상황 | 응답 |
| --- | --- |
| `idToken` 누락·빈 값·4096자 초과 | `400 INVALID_INPUT` + `violations.idToken` |
| 서명·`kid`·`alg`·`iss`·`aud`·`exp`·`iat`·`email_verified`·`sub` 검증 실패 | `401 GOOGLE_TOKEN_INVALID` → 다시 Google 로그인 |
| 탈퇴 유예 중 | `403 ACCOUNT_DELETION_SCHEDULED` + `details.restoreToken` |
| 같은 내부 ID 의 이어받을 수 없는 계정 | `409 SOCIAL_ACCOUNT_CONFLICT` → 고객센터 안내 |
| Google 공개키 조회 실패 | `502 GOOGLE_API_ERROR` · 연결 시간 초과 `504 EXTERNAL_API_TIMEOUT` → 잠시 뒤 다시 |
| 서버에 `GOOGLE_CLIENT_IDS` 가 없음 | `503 GOOGLE_LOGIN_NOT_CONFIGURED` (토큰을 보지 않는다) → Google 버튼 숨김·안내 |

**로그인 기록 응답** (`GET /auth/login-history?page=0&size=20`)

```json
{
  "histories": [
    {
      "loginHistoryId": 42,
      "loginTime": "2026-11-29T13:30:00",
      "ipAddress": "123.45.67.89",
      "userAgent": "Hamalog/1 CFNetwork/1494.0.7 Darwin/23.4.0",
      "deviceType": "MOBILE",
      "deviceName": "iPhone · 하마로그 앱",
      "loginStatus": "SUCCESS",
      "isActive": true,
      "logoutTime": null
    },
    {
      "loginHistoryId": 41,
      "loginTime": "2026-11-29T13:29:10",
      "ipAddress": "98.76.54.32",
      "userAgent": "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) ... Chrome/120.0.0.0 Safari/537.36",
      "deviceType": "DESKTOP",
      "deviceName": "Chrome · Mac",
      "loginStatus": "FAILED",
      "isActive": false,
      "logoutTime": null
    }
  ],
  "totalPages": 1,
  "totalElements": 2,
  "currentPage": 0,
  "pageSize": 20,
  "hasNext": false,
  "hasPrevious": false,
  "recentFailedCount": 1,
  "retentionDays": 90
}
```

- 최신순, **최근 90일**(`retentionDays`)만 보여 주고 그보다 오래된 기록은 매일 지운다 (아직 로그인돼 있는 세션의 기록은 남김).
- 실패 기록 = 이메일 로그인에서 비밀번호가 틀린 경우 (없는 이메일은 남기지 않음). Google 로그인은 실패 기록이 생기지 않는다.
- `recentFailedCount` = 최근 7일 실패 횟수. 앱은 3 이상이면 "최근 7일 동안 로그인 실패가 N번 있었어요" 배너를 띄운다.
- `deviceType` = 아이콘용 `MOBILE`·`TABLET`·`DESKTOP`·`UNKNOWN`, `deviceName` = 서버가 User-Agent·`X-Client` 로 만든 이름 ("iPhone · 하마로그 앱", "Android · 하마로그 앱", "Chrome · Mac", 못 읽으면 "알 수 없는 기기"). IP 는 화면에 표시하지 않는다.
- `isActive` = 아직 로그인된 세션인지, `logoutTime` = 그 세션이 끝난 시각.

**로그인한 기기(활성 세션) 응답** (`GET /auth/sessions`)

```json
{
  "totalActiveSessions": 2,
  "sessions": [
    {
      "loginHistoryId": 42,
      "sessionId": "3f9c2a1e-7b1d-4c55-9a7e-2d4b8f0c6a11",
      "loginTime": "2026-11-29T13:30:00",
      "lastActiveAt": "2026-11-29T15:02:11",
      "ipAddress": "123.45.67.89",
      "deviceType": "MOBILE",
      "deviceName": "iPhone · 하마로그 앱",
      "userAgent": "Hamalog/1 CFNetwork/1494.0.7 Darwin/23.4.0",
      "isCurrentSession": true
    },
    {
      "loginHistoryId": 37,
      "sessionId": "8a0d3b6f-1e2c-4f9a-b7d8-5c6e4a3b2f10",
      "loginTime": "2026-11-27T09:12:40",
      "lastActiveAt": "2026-11-28T21:40:03",
      "ipAddress": "98.76.54.32",
      "deviceType": "DESKTOP",
      "deviceName": "Chrome · Mac",
      "userAgent": "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) ...",
      "isCurrentSession": false
    }
  ]
}
```

- `isCurrentSession: true` = 이 요청을 보낸 기기("이 기기"). 항상 맨 위, 나머지는 최근 로그인 순.
- `lastActiveAt` = 그 세션이 마지막으로 토큰을 갱신한 시각 (없으면 로그인 시각).
- `totalActiveSessions` 는 이 기기를 포함한 수 ("로그인한 기기 2대").

**세션 종료**

| 요청 | 결과 |
| --- | --- |
| `DELETE /auth/sessions/{sessionId}` | `204` — 그 세션의 refresh token 폐기, 그 기기의 access token 은 다음 요청부터 `401 INVALID_TOKEN`. 이미 끝난 내 세션도 `204`. 없는 세션·다른 회원의 세션은 `404 SESSION_NOT_FOUND` |
| `DELETE /auth/sessions?exceptCurrent=true` | `204` — **이 기기만 남기고** 모두 종료 (비밀번호 변경 후 "다른 기기에서도 로그아웃" 도 이것) |
| `DELETE /auth/sessions` | `204` — 이 기기까지 모두 종료 |
| `POST /auth/logout` | `204` — 이 기기 세션만 종료 |

모두 본문이 없다 (2026-11 전에는 `200` + 안내 문구).

---

**회원 프로필 API (`/member`)**

| **기능** | **EndPoint** | **Method** | **비고** |
| --- | --- | --- | --- |
| 내 정보 조회 | `/member/profile` | `GET` | 계정 종류·약관 동의 상태 포함 |
| 프로필 수정 | `/member/profile` | `PUT` | 변경할 필드만 전송 (생략·null = 그대로). 휴대폰 번호는 빈 문자열 `""` 이면 지운다 |
| 비밀번호 변경 | `/member/password` | `PUT` | 이메일 계정만, 현재 비밀번호 확인 필요. `204` |
| 약관 동의 | `/member/terms` | `POST` | Google 가입 후, 약관 개정 후 |
| 선택 동의 변경 | `/member/consents` | `PUT` | 야간 알림·마케팅 동의 켜기/끄기 |

**회원 프로필 데이터 구조**

**프로필 응답** (`GET /member/profile`, `PUT /member/profile` 응답도 같음)

```json
{
  "memberId": 1,
  "loginId": "user@example.com",
  "accountType": "EMAIL",
  "email": "user@example.com",
  "name": "홍길동",
  "nickName": "길동이",
  "phoneNumber": "01012345678",
  "birth": "1990-01-01",
  "createdAt": "2025-01-01T12:00:00",
  "termsVersion": "v2",
  "termsAgreedAt": "2026-11-29T10:00:00",
  "termsConsentRequired": false, "currentTermsVersion": "v2", "missingConsents": [],
  "optionalConsents": {
    "nightNotification": { "agreed": true, "agreedAt": "2026-11-29T10:00:00" },
    "marketing": { "agreed": false, "agreedAt": null },
    "marketingThirdParty": { "agreed": false, "agreedAt": null }
  }
}
```

| **필드** | **설명** |
| --- | --- |
| `accountType` | `EMAIL` · `GOOGLE` (2026-12 추가) · `KAKAO` · `APPLE`(제거된 예전 소셜 로그인 — 옛 회원 행만, 새로 생기지 않음). 마이 > 로그인 정보의 계정 종류, 비밀번호 변경 행은 `EMAIL` 만 |
| `loginId` | 이메일 계정은 이메일. 소셜 계정은 내부 식별자(`google_…@oauth2.internal`, 예전 `kakao_…`·`apple_…`)라 화면에 보여주지 않는다 |
| `email` | `EMAIL` = loginId, `GOOGLE` = Google 계정 이메일(가입 때 값, `email_verified` 확인), `APPLE` = Apple 이 준 이메일(없으면 null), `KAKAO` = null |
| `name` · `phoneNumber` · `birth` | 이메일 가입은 필수값. `GOOGLE` 은 이름만 Google 이 준 값(없으면 null)이고 휴대폰·생년월일은 null (예전 카카오는 셋 다 null, Apple 은 이름만) |
| `termsAgreedAt` | 필수 약관 동의 시각. **null 이면 동의한 적 없음** → 앱이 첫 진입 때 약관 화면을 띄운다 |
| `termsConsentRequired` | 동의한 적 없거나 약관이 개정됨(동의한 버전 ≠ 서버 현재 버전) → 약관 화면 필요 |
| `currentTermsVersion` | 서버 현재 필수 약관 버전 — 동의 요청의 `version` 에 그대로 쓴다 |
| `missingConsents` | 새로 동의받아야 하는 필수 항목(`ageOver14`·`termsOfService`·`privacyPolicy`·`sensitiveInfo`). 동의한 적 없으면 4개 전부, v1 회원이면 `["sensitiveInfo"]`, 최신이면 `[]`. 재동의 화면은 이 항목만 보여주고, `POST /member/terms` 의 `required` 에는 **이 항목만 true 로** 보내면 된다(나머지는 생략 가능 — 보내도 기존 동의 시각을 유지). 항목별 동의 시각은 실제로 체크한 시점만 남는다. 재동의 전 API 접근은 약관 가드와 같다(조회·삭제·로그아웃 허용, 기록 저장 차단) |
| `optionalConsents` | 선택 동의 3개, 항목마다 동의 여부와 동의 시각 (광고성 정보 수신 동의 일시 기록) |

Google 계정 예 (가입 직후, 약관 동의 전):

```json
{
  "memberId": 7,
  "loginId": "google_109876543210987654321@oauth2.internal",
  "accountType": "GOOGLE",
  "email": "hama@gmail.com",
  "name": "김하마",
  "nickName": "구글유저",
  "phoneNumber": null,
  "birth": null,
  "createdAt": "2026-11-29T10:00:00",
  "termsVersion": null,
  "termsAgreedAt": null,
  "termsConsentRequired": true, "currentTermsVersion": "v2",
  "missingConsents": ["ageOver14", "termsOfService", "privacyPolicy", "sensitiveInfo"],
  "optionalConsents": {
    "nightNotification": { "agreed": false, "agreedAt": null },
    "marketing": { "agreed": false, "agreedAt": null },
    "marketingThirdParty": { "agreed": false, "agreedAt": null }
  }
}
```

<a id="password-change"></a>
**비밀번호 변경 요청** (새 비밀번호는 가입과 같은 규칙. 성공하면 `204` 본문 없음, 이 기기만 남기고 다른 기기의 세션이 모두 끝난다)

```json
{
  "currentPassword": "currentPassword123",
  "newPassword": "newPassword456!",
  "confirmPassword": "newPassword456!"
}
```

| 상황 | 응답 | 앱 처리 |
| --- | --- | --- |
| 새 비밀번호와 확인이 다름 | `400 PASSWORD_CONFIRM_MISMATCH` (시도 횟수에 들어가지 않음) | 입력 수정 |
| 현재 비밀번호 틀림 (15분 안 1~4번째) | `400 INVALID_CURRENT_PASSWORD` | 다시 입력 |
| 현재 비밀번호 5번째 틀림 (2026-11-30) | `429 PASSWORD_CHANGE_TEMPORARILY_LOCKED` + `details.retryAfterMinutes`(15) + `Retry-After`(초). **이 기기의 세션도 끝난다** (access·refresh token 바로 401) | "현재 비밀번호를 너무 많이 틀렸어요" 안내 → 로그인 화면 |
| 잠긴 동안 (다른 기기 포함, 맞는 비밀번호여도) | `429 PASSWORD_CHANGE_TEMPORARILY_LOCKED` (세션은 그대로) | "N분 뒤 다시 시도해 주세요" |
| 새 비밀번호가 현재와 같음 | `400 SAME_AS_CURRENT_PASSWORD` | 입력 수정 |

- 맞는 현재 비밀번호를 보내면 실패 횟수는 0 으로. 로그인 잠금(10회)과는 따로 센다.

**약관 동의 요청** (`POST /member/terms`)

```json
{
  "required": { "ageOver14": true, "termsOfService": true, "privacyPolicy": true, "sensitiveInfo": true },
  "optional": { "nightNotification": false, "marketing": true, "marketingThirdParty": false },
  "version": "v2"
}
```

- 회원가입의 `agreements` 와 같은 모양·규칙 (`version` = 서버 현재 버전). 단 `required` 는 **새로 동의받아야 하는 항목(`missingConsents`)만** 있으면 된다 — 동의한 적 없는 회원(Google 첫 가입)은 4개 모두, v1 회원의 재동의는 `{"sensitiveInfo": true}` 만. 그 항목이 false 거나 빠지면 `400 INVALID_INPUT` + `violations["required.<항목>"]` (예: `"required.sensitiveInfo": "건강 정보 처리에 동의해 주세요."`, 예전에는 빠진 항목이 violations 없는 `TERMS_REQUIRED_NOT_AGREED` 였다). 이미 동의한 항목을 false 로 보내도 `400 INVALID_INPUT`(요청 검증).
- `optional` 을 생략하면 기존 선택 동의를 그대로 둔다 (처음 동의면 모두 미동의). 보내면 그 값으로 바꾼다.
- 여러 번 보내도 된다 (약관 개정 후 재동의 시 버전·동의 시각이 갱신됨).

**약관 동의 전 건강 기록 저장 차단** (G3 — 개인정보 수집·이용 동의 없이 건강정보를 저장하지 않음)

`termsConsentRequired: true` 인 회원(Google 첫 가입, 예전 회원, 약관 개정 후)이 아래 경로에 **POST·PUT·PATCH** 를 보내면 저장하지 않고 `403 TERMS_CONSENT_REQUIRED` 를 준다. `POST /member/terms` 가 성공하면 바로 풀린다.

| 막는 경로 (하위 경로 포함) | 막지 않는 것 |
| --- | --- |
| `/medication-schedule` (시각 추가·이미지·`active`·`group` 포함), `/medication-time`, `/medication-record`, `/medication-doses`, `/medication-group`, `/side-effect`, `/sleep-record`, `/mood-diary` | 같은 경로의 `GET`(내 기록 보기)·`DELETE`(내 기록 지우기), `/member/**`(프로필·약관·동의), `/auth/**`·`/oauth2/**`(로그아웃 포함), `/notification/**`, `/export/**`, `/home/**`·`/daily-log`·`/report`, `/hama/**` |

```json
{
  "code": "TERMS_CONSENT_REQUIRED",
  "message": "약관에 동의한 뒤 건강 기록을 저장할 수 있어요.",
  "path": "/mood-diary",
  "violations": null,
  "timestamp": "2026-11-29T12:00:00",
  "traceId": "550e8400-e29b-41d4-a716-446655440000"
}
```

- 앱은 로그인 응답·프로필의 `termsConsentRequired` 로 먼저 약관 화면을 띄우므로 정상 흐름에서는 볼 일이 없다. 받으면 약관 화면으로 보낸다.

**약관 동의 응답** (`POST /member/terms`, `PUT /member/consents` 공통)

```json
{
  "termsVersion": "v2",
  "termsAgreedAt": "2026-11-29T10:00:00",
  "termsConsentRequired": false, "currentTermsVersion": "v2", "missingConsents": [],
  "optionalConsents": {
    "nightNotification": { "agreed": false, "agreedAt": null },
    "marketing": { "agreed": true, "agreedAt": "2026-11-29T10:00:00" },
    "marketingThirdParty": { "agreed": false, "agreedAt": null }
  }
}
```

**선택 동의 변경 요청** (`PUT /member/consents`) — 바꿀 항목만 보낸다

```json
{ "nightNotification": true }
```

- 이미 동의한 항목을 다시 true 로 보내도 처음 동의 시각을 유지한다. false 로 보내면 동의 시각이 null 이 된다.
- 필수 약관에 동의한 적 없는 회원은 `409 TERMS_NOT_AGREED` (먼저 `POST /member/terms`), 바꿀 항목이 없으면 `400 NO_CONSENT_UPDATE_DATA`.

---

**복약 스케줄 API (`/medication-schedule`)**

| **기능** | **EndPoint** | **Method** | **비고** |
| --- | --- | --- | --- |
| 내 목록 조회 | `/medication-schedule?active&page&size` | `GET` | 페이지네이션 (최대 100). `active=true` 복용 중 · `false` 복용 끝 · 생략 전체 |
| 내 약 검색 | `/medication-schedule/search?keyword&page&size` | `GET` | 약 이름 검색 |
| 상세 조회 | `/medication-schedule/{id}` | `GET` | - |
| 등록 | `/medication-schedule` | `POST` | multipart/form-data, 이미지 최대 5MB |
| 수정 | `/medication-schedule/{id}` | `PUT` | - |
| 삭제 | `/medication-schedule/{id}` | `DELETE` | 204 No Content |
| 이미지 조회 | `/medication-schedule/{id}/image?v={imageVersion}` | `GET` | 없으면 404. `v` 가 현재 사진 버전(스케줄·회차 응답의 `imageVersion`)과 같으면 `Cache-Control: private, max-age=31536000, immutable`(사진을 바꾸면 버전·주소가 바뀜), 없거나 다르면 `private, no-cache` + `ETag` — `If-None-Match` 가 같으면 304 |
| 이미지 수정 | `/medication-schedule/{id}/image` | `PUT` | 이미지 교체 |
| 이미지 삭제 | `/medication-schedule/{id}/image` | `DELETE` | 이미지만 삭제 |
| 알림 시간 목록 | `/medication-schedule/{id}/times` | `GET` | 시간순 정렬 (삭제한 시각 제외) |
| 알림 시간 추가 | `/medication-schedule/{id}/times` | `POST` | 201. 같은 시각 409 `DUPLICATE_MEDICATION_TIME`, 시각 20개 넘으면 400 `TOO_MANY_MEDICATION_TIMES` (아래 알림 시간 API) |
| 복용 중/복용 끝 전환 | `/medication-schedule/{id}/active` | `PATCH` | `{"active": false}` = 복용 끝내기(기록 보존), `{"active": true}` = 다시 복용 (쉰 기간에는 회차 없음, 아래) |
| 복약 그룹 지정 | `/medication-schedule/{id}/group` | `PUT` | `{"groupId": 3}` 넣기·옮기기, `{"groupId": null}` 빼기 |

- **사진 파일 정리**: 스케줄 삭제·사진 삭제·회원 최종 삭제 때 서버의 사진 파일도 지운다 (DB 변경이 커밋된 뒤).
- **사진 교체**(`PUT .../image`)는 새 파일을 먼저 검증·저장하고 DB 를 바꾼 뒤 이전 파일을 지운다. 새 파일이 거절되면
  (`400 INVALID_FILE_TYPE`·`413 FILE_SIZE_EXCEEDED`) 이전 사진이 그대로 남는다 (예전에는 이전 파일부터 지워 사진이 사라졌다).
- 사진 조회에서 파일이 없으면 `404` (`FILE_NOT_FOUND`).

**다시 복용 (`PATCH .../active` `{"active": true}`)** — 쉰 기간(끝낸 시각 ~ 다시 복용한 날 전)에는 **회차가 없습니다** (놓침·이행률·리포트·캘린더·CSV 에 생기지 않음). 예전에는 끝낸 시각만 지워 쉰 기간 전체가 '놓침'으로 되살아났습니다.

- **끝낸 날(04:00 기준) 다시 복용**: 시각 ID 그대로, 끝낸 시각만 지웁니다 — 그날 끝낸 뒤 예정이던 회차가 그대로 돌아옵니다.
- **다음 날 이후 다시 복용**: 시각 수정과 같은 방식입니다. 복용 중이던 시각은 끝낸 시각에서 끝나고(끝내기 전에 미리 기록한 끝낸 날 회차는 남음), **같은 시각이 다시 복용한 날부터 새 ID 로** 생깁니다 (`effectiveFrom` = 그날). 지난 회차·기록·`doseIndex` 는 그대로, `totalCount` 는 끝내기 전 회차 + 다시 복용한 날부터의 회차입니다. 새 시각의 오늘 회차 중 다시 복용하기 전 시각은 `BEFORE_REGISTRATION`(기록 가능, 놓침 아님). 쉬는 동안 지운 시각도 끝낸 시각까지로 줄이고, 쉬는 동안 새로 넣은(다시 복용한 날부터 적용되는) 시각은 그대로 둡니다.
- 앱: 다시 복용 뒤에는 시각 목록(`GET .../times`)을 다시 받아 복용 알림의 시각 ID 를 바꿔야 합니다 (옛 ID 는 지난 날짜 회차에만 남음).

**복약 스케줄 데이터 구조**

**스케줄 응답 추가 필드**: `isActive`(복용 중 여부), `hasImage`(사진 등록 여부), `endDate`(startOfAd + prescriptionDays − 1), `createdAt`(등록 일시, 예전 데이터는 null), `imageVersion`(사진이 바뀔 때마다 달라지는 값 — 이미지 캐시 키, 사진 없으면 null)

**기존 약에서 가져오기 (사진 복사)**: 등록 `data` 에 `"copyImageFromScheduleId": 12` 를 넣으면 내 스케줄 12 의 사진을 새 파일로 복사해 붙인다(`image` 파트를 함께 보내면 `image` 우선). 남의 스케줄이면 없는 것과 같게 `404 SCHEDULE_NOT_FOUND`, 원본에 사진이 없으면 사진 없이 등록. 그룹에 든 스케줄도 바로 삭제된다(그룹 연결을 함께 끊음).,
`groupId`·`groupName`·`groupColor`(속한 복약 그룹, 없으면 모두 `null` — 상세·목록·검색·필터·수정 응답 모두. 목록은 그룹을 한 번에 조회)

**등록 요청 (multipart/form-data)**

> - `data` 파트는 `Content-Type: application/json` 으로 보내야 합니다 (없으면 415).
> - `image` 파트(선택, 최대 5MB)는 등록과 함께 저장되며 `/medication-schedule/{id}/image` 로 바로 조회됩니다.
> - `hospitalName`, `prescriptionDate` 는 **선택값**입니다 (영양제·자가 복용 약). 처방일이 있으면 `startOfAd` 는 그 이후여야 합니다.
> - 회원은 토큰으로 정합니다. `data` 에 `memberId` 필드는 없습니다 (옛 앱처럼 보내도 모르는 필드라 무시).
> - `prescriptionDays` 1~365일 (넘으면 `400 INVALID_INPUT` + `violations.prescriptionDays`), `perDay` 1~10.
> - 회원당 스케줄 **200개**까지 (복용을 끝낸 약 포함). 넘으면 `400 TOO_MANY_MEDICATION_SCHEDULES` (예전에는 무제한).
> - `startOfAd` 는 오늘(04:00 기준) **1년 전 ~ 1년 뒤** (넘으면 `400 INVALID_START_DATE`). 수정(`PUT`)은 시작일을 **바꿀 때만** 이 범위를 본다 — 오래 먹어 온 약의 이름·메모는 그대로 고칠 수 있다.

```jsx
const formData = new FormData();
formData.append('data', JSON.stringify({
  name: "종합 비타민",
  hospitalName: "자가 처방",
  prescriptionDate: "2025-08-10",
  memo: "매일 아침 1정",
  startOfAd: "2025-08-11",
  prescriptionDays: 90,
  perDay: 1,
  alarmType: "VIBE"
}));
formData.append('image', imageFile); // 선택
```

**목록 응답** (`GET /medication-schedule`, `GET /medication-schedule/search` 공통)

```json
{
  "schedules": [
    {
      "medicationScheduleId": 101,
      "memberId": 1,
      "name": "혈압약",
      "hospitalName": "서울병원",
      "prescriptionDate": "2025-08-01",
      "memo": "식후 30분",
      "startOfAd": "2025-08-02",
      "prescriptionDays": 30,
      "perDay": 1,
      "alarmType": "VIBE",
      "isActive": true,
      "hasImage": false,
      "endDate": "2025-08-31",
      "groupId": 3,
      "groupName": "병원 처방약",
      "groupColor": "blue"
    }
  ],
  "totalCount": 10,
  "currentPage": 0,
  "pageSize": 20,
  "hasNext": false,
  "hasPrevious": false
}
```

**복약 그룹 지정** (`PUT /medication-schedule/{id}/group`)

```json
{ "groupId": 3 }
```

- 한 약은 그룹 **0~1개**. 다른 그룹에 있던 약은 이 그룹으로 옮겨진다. `{"groupId": null}` 이면 그룹에서 뺀다 (`{}` 도 같음).
- 응답: `200` + 위 스케줄 응답 (`groupId`·`groupName`·`groupColor` 반영).
- 내 약만 내 그룹에: 다른 회원의 약·없는 약 모두 `404 SCHEDULE_NOT_FOUND`, 없거나 다른 회원의 그룹 `404 MEDICATION_GROUP_NOT_FOUND`.
- 약관 미동의 회원은 `403 TERMS_CONSENT_REQUIRED` (G3).

---

**복약 알림 시간 API (`/medication-time`)**

| **기능** | **EndPoint** | **Method** | **비고** |
| --- | --- | --- | --- |
| 수정 | `/medication-time/{time-id}` | `PUT` | 200, **새 시각 ID** 로 응답 (아래 참고) |
| 삭제 | `/medication-time/{time-id}` | `DELETE` | 204 No Content, soft delete (아래 참고) |

- 삭제는 **soft delete** 입니다. 삭제한 날(04:00 기준 논리일) **전** 회차와 그 복약 기록·통계는 그대로 남습니다.
  **삭제한 날**의 회차는 기록(먹음·안 먹음)이 있으면 남고, 없으면 사라집니다. 다음 날부터는 회차가 없습니다.
  (예전에는 삭제한 순간부터 지워 오늘 이미 '안 먹음'으로 남긴 회차가 사라져 복용률이 바뀌었습니다 - QA-019)
- **수정 = 옛 시각 끝내기 + 새 시각 만들기** 입니다 (2026-11 변경). 예전에는 시각을 그 자리에서 바꿔 지난 회차의 예정 시각·늦게 먹음 판정까지 바뀌었습니다.
  - 응답의 `medicationTimeId` 는 **새 시각 ID** 입니다 (요청 경로의 ID 와 다름). 앱은 복용 알림·화면의 시각 ID 를 새 ID 로 바꿔야 하고, 옛 ID 는 목록·조회·수정·삭제에서 404 입니다.
  - 옛 시각의 회차는 삭제와 같은 규칙으로 남습니다 (지난 회차 그대로, 오늘 회차는 기록이 있으면 남음). 지난 날짜의 회차·기록은 옛 시각 ID 로 조회됩니다.
  - 새 시각은 오늘 옛 시각에 기록이 있으면 **내일부터**, 없으면 **오늘부터** 적용됩니다 (`effectiveFrom`). 같은 날 회차가 둘이 되지 않습니다.
    옛 시각이 아직 적용 전이면(오늘 한 번 바꿔 내일부터인 시각을 또 바꿈) 그 적용일을 이어받습니다 — 08:00 을 기록한 날 20:00 → 21:00 으로
    두 번 바꿔도 오늘 회차는 기록한 08:00 하나, 21:00 은 내일부터 (예전에는 두 번째 수정이 오늘부터라 오늘 회차가 둘이었습니다).
  - 새 시각의 오늘 회차가 이미 지난 시각이면 `BEFORE_REGISTRATION` (등록 전 회차, 기록 가능) 입니다.
  - 같은 시각으로 보내면 아무것도 바뀌지 않고 같은 ID 를 돌려줍니다.
- 삭제된 시간은 목록·단건 조회·수정·재삭제에서 404 입니다.
- **같은 시각 중복 금지**: 복용 중인(삭제 안 된) 다른 시각과 같은 시각으로 추가·수정하면 `409 DUPLICATE_MEDICATION_TIME`. 지운 시각과 같은 시각은 다시 넣을 수 있다.
- **시각 개수 상한**: 약 하나에 복용 중인 시각 **20개**까지 (1일 복용 횟수 최대 10의 두 배 — 앱이 시각을 바꿀 때 새 시각을 먼저 더하고 옛 시각을 지우므로 잠깐 늘어나도 되게). 넘게 추가하면 `400 TOO_MANY_MEDICATION_TIMES`. (예전에는 무제한)
- **추가한 시각의 적용일**: 스케줄을 **만든 날**(04:00 기준) 추가한 시각은 처음부터 있던 시각이라 `effectiveFrom: null`(복용 시작일부터) — 나중에 시작일을 앞당기면 앞당긴 날짜에도 회차가 생기고 소급 기록·`totalCount` 가 맞습니다 (예전에는 그때의 시작일을 적용일로 저장해 앞당긴 날짜의 회차가 없고 소급 기록이 400 이었습니다. 이미 저장된 행은 V36 이 고칩니다). 그 뒤에 추가한 시각은 **추가한 날부터**.
- **오늘 지운 시각을 다시 넣기**: 오늘 기록이 있어 회차가 남은 시각(예: 기록한 08:00 을 지움)과 같은 시각을 다시 넣으면 새 시각은 **내일부터** (오늘 08:00 회차가 둘이 되지 않게). 아직 적용 전이던 시각을 지우고 다시 넣으면 그 적용일부터.

**알림 시간 생성/수정 요청**

```json
{
  "takeTime": "09:00"
}
```

**알림 시간 응답**

```json
{
  "medicationTimeId": 1,
  "medicationScheduleId": 101,
  "takeTime": "09:00:00",
  "effectiveFrom": "2026-11-29"
}
```

- `effectiveFrom`: 이 시각이 적용되기 시작하는 날짜 (`null` 이면 복용 시작일부터 — 스케줄을 만든 날 추가한 시각, 시작일을 바꾸면 따라간다). 복용 중에 추가하거나 수정한 시각에 있다.

---

**복약 기록 API (`/medication-record`)**

| **기능** | **EndPoint** | **Method** | **비고** |
| --- | --- | --- | --- |
| 목록 조회 | `/medication-record/list/{schedule-id}` | `GET` | 특정 스케줄의 기록 |
| 상세 조회 | `/medication-record/{id}` | `GET` | - |
| 생성 | `/medication-record` | `POST` | 같은 회차 중복 시 409 |
| 수정 | `/medication-record/{id}` | `PUT` | - |
| 삭제 | `/medication-record/{id}` | `DELETE` | 204 No Content |
| 일괄 생성 | `/medication-record/batch` | `POST` | 최대 100개, 같은 회차 중복 시 409 |
| 일괄 수정 | `/medication-record/batch` | `PUT` | 최대 100개 |

> 💡 앱의 복용 체크는 아래 **복용 회차 API (`/medication-doses`)** 사용을 권장합니다. 이 API 는 하위 호환을 위해 유지됩니다.

**복약 기록 데이터 구조**

복약 기록은 **복용 회차** = (복약 시간 `medicationTimeId`, 회차 날짜 `scheduledDate`) 에 대한 기록이며, 회차당 1건만 저장됩니다.
회차 날짜는 **04:00 ~ 다음날 04:00 기준의 논리적 날짜**입니다 (예: 11-30 01:00 복용 회차의 `scheduledDate` 는 11-29).

**생성 요청**

```json
{
  "medicationScheduleId": 101,
  "medicationTimeId": 2,
  "isTakeMedication": true,
  "realTakeTime": "2025-08-11T20:00:15",
  "scheduledDate": "2025-08-11"
}
```

- `scheduledDate` (선택): 생략하면 `realTakeTime` 의 논리적 날짜, 그것도 없으면 오늘.
- 미래 `scheduledDate`(오늘 이후)·미래 `realTakeTime` 은 `400 INVALID_PARAMETER`.
- 기록 규칙은 `PUT /medication-doses` 와 같다: **오늘 포함 최근 7일**(오늘−6일 ~ 오늘)만, 그리고 회차가 있는 날짜만 (기간 밖·복용을 끝낸 뒤(끝낸 날 제외)·시각 적용 전은 `400 INVALID_DOSE_DATE`). 예전에는 이 API 만 7일 제한이 없었다.
- 같은 `medicationTimeId` + `scheduledDate` 기록이 이미 있으면 **409 `DUPLICATE_MEDICATION_RECORD`** (덮어쓰려면 `PUT /medication-record/{id}` 또는 `PUT /medication-doses/...`).
- 삭제된 복약 시간은 삭제 전에 예정됐던 회차만 기록할 수 있습니다 (이후 회차는 404).
- 그 스케줄 소속이 아닌 `medicationTimeId`(다른 스케줄·다른 회원의 시각)는 없는 시각과 같은 `404 TIME_NOT_FOUND` (예전 `400 INVALID_SCHEDULE`).
- 앱(`hamalog-app/src/api`)은 이 쓰기 API(생성·수정·삭제·일괄)를 쓰지 않는다 — 복용 체크는 `/medication-doses`.

**수정 요청** (`scheduledDate` 는 바뀌지 않음)

```json
{
  "isTakeMedication": true,
  "realTakeTime": "2025-08-11T20:00:15"
}
```

- 단건·일괄 수정 모두 미래 `realTakeTime` 은 `400 INVALID_PARAMETER`, 기록 가능 기간(오늘 포함 7일) 밖이거나 회차가 없는 기록(날짜를 모르는 예전 기록 포함)은 `400 INVALID_DOSE_DATE`. 일괄 수정은 하나라도 실패하면 전체 취소.

**응답**

```json
{
  "medicationRecordId": 503,
  "medicationScheduleId": 101,
  "medicationTimeId": 2,
  "isTakeMedication": true,
  "realTakeTime": "2025-08-11T20:00:15",
  "scheduledDate": "2025-08-11"
}
```

> V6 마이그레이션 이전 기록 중 `realTakeTime` 이 없던 것(미복용)은 날짜를 알 수 없어 `scheduledDate: null` 이며, 회차·통계 계산에서 제외됩니다.

**배치 생성 요청** (단건 생성과 같은 검증, 하나라도 실패하면 전체 취소)

```json
{
  "records": [
    {
      "medicationScheduleId": 1,
      "medicationTimeId": 1,
      "isTakeMedication": true,
      "realTakeTime": "2025-12-23T09:00:00",
      "scheduledDate": "2025-12-23"
    }
  ]
}
```

**배치 응답**

```json
{
  "totalRequested": 5,
  "successCount": 5,
  "failedCount": 0,
  "successRecords": [...],
  "failedItems": []
}
```

---

**복용 회차 API (`/medication-doses`)**

홈 화면의 "오늘 먹어야 할 약" 목록과 체크를 위한 API 입니다. 회원은 JWT 토큰으로 식별하므로 경로에 회원 ID 가 없습니다.

| **기능** | **EndPoint** | **Method** | **비고** |
| --- | --- | --- | --- |
| 하루 회차 조회 | `/medication-doses?date={yyyy-MM-dd}` | `GET` | `date` 생략 시 오늘 |
| 회차 기록 (upsert) | `/medication-doses/{schedule-id}/{time-id}/{date}` | `PUT` | 같은 회차 여러 번 → 1건 |
| 회차 기록 취소 | `/medication-doses/{schedule-id}/{time-id}/{date}` | `DELETE` | 204, 기록 없어도 204 |
| 일괄 기록 | `/medication-doses/batch` | `POST` | 전체 복약 완료, 최대 100개 |

**회차와 날짜 규칙**

- **회차(dose)** = (스케줄, 복용 시각, 날짜) 1개. 서버가 스케줄·복용 시각으로 계산하며 따로 만들 필요가 없습니다.
- **하루(논리적 날짜 D)** = `[D 04:00, D+1 04:00)`. 04:00 이전 복용 시각은 **전날 저녁** 회차입니다.
  예) 01:00 복용 시각의 11-29 회차는 `plannedAt: "2026-11-30T01:00:00"`, `slot: EVENING`, 기록의 `scheduledDate` 는 `2026-11-29`.
  `date` 를 생략하면 오늘(새벽 04:00 전이면 전날)입니다.
- 포함 대상 (회차 조회·기록 검증·`totalCount`·`takenCount` 가 모두 같은 규칙):
  복용 중이거나 복용을 끝낸 스케줄 && `startOfAd ≤ date ≤ startOfAd + prescriptionDays − 1` && 복용 시각의 적용일(나중에 추가한 시각은 추가한 날) 이후 &&
  예정 일시가 시각 삭제·복용 끝내기 **전**. 삭제·변경된 복용 시각과 복용을 끝낸 스케줄은 그 전에 예정됐던 회차만 남습니다.
- **시간대(slot)**: `MORNING` 04:00–10:59 / `LUNCH` 11:00–16:59 / `EVENING` 17:00–03:59. 응답의 `slots` 는 항상 이 순서로 3개이며 회차가 없으면 `doses: []` (그때도 `summary` 는 있고 모두 0).
- slot 안 정렬: `plannedAt` 오름차순 → 같은 시각이면 약 이름순.

**회차 상태 (서버 계산, 저장되는 값은 복용/안 먹음과 복용 시각뿐)**

| **상태** | **정의** | **이행률** |
| --- | --- | --- |
| `UPCOMING` | 예정 시각 전, 기록 없음 | 분모 제외 |
| `DUE` | 예정 시각 ~ 예정 + 2시간, 기록 없음 | 분모 제외 |
| `TAKEN` | 복용 기록, `takenAt` ≤ 예정 + 2시간 (미리 먹은 경우 포함) | 분모·분자 |
| `TAKEN_LATE` | 복용 기록, `takenAt` > 예정 + 2시간 | 분모·분자 |
| `SKIPPED` | "안 먹음" 기록 | 분모 |
| `MISSED` | 기록 없이 예정 + 2시간 경과 (지난 날짜는 전부) | 분모 |
| `BEFORE_REGISTRATION` | 기록 없음, 스케줄(또는 그 복용 시각)을 **등록하기 전**에 예정됐던 회차 (UX D44). 놓침이 아닌 중립 - 기록할 수 있고, 기록하면 위 상태(TAKEN·SKIPPED 등)가 된다. 시작일을 과거로 잡은 경우의 지난 회차도 같다 | **제외** (복용률 분모·`scheduled`·놓침·'오늘 약 기록' 미션·홈 캘린더·통계·리포트). 단 `doseIndex`·`totalCount`('(n/전체)', D22 - 기록 여부와 무관)에는 **포함** |

- **등록 전 회차 (D44)**: 등록 시각 = 스케줄 등록 시각과 그 복용 시각이 생긴 시각(나중에 추가·변경한 시각) 중 늦은 쪽. 예) 밤 21:20 에 등록하면 그날 09:00·13:00 은 `BEFORE_REGISTRATION`, 22:00 은 `UPCOMING`. 등록 시각을 모르는 예전 데이터는 적용일(`effectiveFrom`) 규칙만 쓴다.
- 경계값: 정확히 예정 + 2시간은 아직 `DUE`, 그 시각의 복용은 `TAKEN`. 2시간은 서버 설정값 `hamalog.medication.dose-grace-period` (기본 `2h`).
- 이행률 `rate` = (TAKEN + TAKEN_LATE) / (TAKEN + TAKEN_LATE + SKIPPED + MISSED) × 100, 소수 첫째 자리, 분모 0 이면 `0.0`.

**하루 회차 조회 응답** (`GET /medication-doses?date=2026-11-29`, 현재 12:00 기준)

```json
{
  "date": "2026-11-29",
  "summary": { "scheduled": 4, "taken": 1, "skipped": 0, "missed": 1, "rate": 50.0, "beforeRegistration": 0 },
  "slots": [
    {
      "slot": "MORNING",
      "summary": { "scheduled": 2, "taken": 1, "skipped": 0, "missed": 1, "rate": 50.0, "beforeRegistration": 0 },
      "doses": [
        {
          "scheduleId": 102, "timeId": 21, "name": "비타민", "memo": null, "hasImage": false,
          "plannedAt": "2026-11-29T09:00:00", "status": "MISSED", "beforeRegistration": false,
          "recordId": null, "takenAt": null, "takenCount": 9, "doseIndex": 10, "totalCount": 90,
          "group": { "groupId": 7, "name": "영양제", "color": "green" }
        },
        {
          "scheduleId": 101, "timeId": 2, "name": "혈압약", "memo": "식후 30분", "hasImage": true,
          "plannedAt": "2026-11-29T09:00:00", "status": "TAKEN",
          "recordId": 503, "takenAt": "2026-11-29T09:10:00", "takenCount": 12,
          "doseIndex": 13, "totalCount": 28,
          "group": { "groupId": 3, "name": "병원 처방약", "color": "blue" }
        }
      ]
    },
    { "slot": "LUNCH", "summary": { "scheduled": 0, "taken": 0, "skipped": 0, "missed": 0, "rate": 0.0, "beforeRegistration": 0 }, "doses": [] },
    {
      "slot": "EVENING",
      "summary": { "scheduled": 2, "taken": 0, "skipped": 0, "missed": 0, "rate": 0.0, "beforeRegistration": 0 },
      "doses": [
        {
          "scheduleId": 101, "timeId": 3, "name": "혈압약", "memo": "식후 30분", "hasImage": true,
          "plannedAt": "2026-11-29T21:00:00", "status": "UPCOMING",
          "recordId": null, "takenAt": null, "takenCount": 12,
          "doseIndex": 14, "totalCount": 28,
          "group": { "groupId": 3, "name": "병원 처방약", "color": "blue" }
        },
        {
          "scheduleId": 103, "timeId": 7, "name": "수면제", "memo": null, "hasImage": false,
          "plannedAt": "2026-11-30T01:00:00", "status": "UPCOMING",
          "recordId": null, "takenAt": null, "takenCount": 0, "doseIndex": 1, "totalCount": 14,
          "group": null
        }
      ]
    }
  ]
}
```

| **필드** | **설명** |
| --- | --- |
| `summary.scheduled` | 그날 전체 회차 수 (UPCOMING·DUE 포함, 기록하지 않은 `BEFORE_REGISTRATION` 제외, "1/4" 표시용) |
| `summary.beforeRegistration` | 기록하지 않은 등록 전 회차 수 (D44, 다른 summary 수에 들어가지 않음). 회차 자체는 `slots` 에 그대로 있어 기록할 수 있다 |
| `slots[].summary` | 그 시간대만의 요약 (위 `summary` 와 같은 필드·같은 규칙). 시간대 카드 진행("아침 1/2")은 이 값을 쓴다 - 기록하지 않은 등록 전 회차는 `scheduled` 에서 빠지므로 미션·하루 요약과 어긋나지 않는다 (QA-027). `scheduled` 가 0 이면 진행을 숨긴다 |
| `summary.taken` | TAKEN + TAKEN_LATE |
| `summary.skipped` / `summary.missed` | SKIPPED / MISSED 회차 수 |
| `summary.rate` | 위 이행률 (UPCOMING·DUE 제외) |
| `plannedAt` | 예정 일시 (04:00 이전 시각은 다음 날짜) |
| `imageVersion` | 약 사진 버전 (스케줄 응답의 `imageVersion` 과 같은 값, 사진을 바꿀 때마다 달라짐) — 홈·복약 모달 이미지 캐시 키. 사진 없으면 `null` |
| `beforeRegistration` | 등록하기 전에 예정됐던 회차인지 (D44, **기록 여부와 무관**). `true` 이고 기록이 없으면 `status` 는 `BEFORE_REGISTRATION` - 기록을 지우면(취소) 이 상태로 돌아가므로, 앱이 낙관적 갱신할 때 MISSED 대신 이 값을 쓴다 |
| `recordId` / `takenAt` | 기록이 없으면 null. `takenAt` 은 TAKEN·TAKEN_LATE 일 때만 |
| `takenCount` | 그 스케줄의 누적 복용 횟수 (조회 날짜와 무관하게 현재까지). 위 포함 대상 회차의 복용 기록만 센다 (기간 밖 기록 등은 빠짐) → 항상 `takenCount ≤ totalCount` |
| `doseIndex` | 이 회차의 순번 (1부터, 기록과 무관). `totalCount` 의 회차들을 예정 일시 순(04:00 전 시각은 하루의 마지막)으로 셈. 홈 `(doseIndex/totalCount)` |
| `totalCount` | 처방 전체 회차 수 = 복약 기간에 **실제로 있는(있을) 회차 수** (기록 여부와 무관 - 등록 전 회차도 포함, D22). 나중에 추가한 시각은 추가한 날부터, 삭제·변경 전 시각은 그 전까지, 복용을 끝냈으면 끝낸 시각 전까지 (예전: 처방 일수 × 현재 시각 수 - 시각을 바꾸면 지난 기록이 `takenCount` 에 남아 `n/전체` 가 맞지 않았음) |
| `group` | 약이 속한 복약 그룹 `{groupId, name, color}` (홈 약 줄의 색 점·그룹 이름), 그룹이 없으면 `null`. `color` 는 팔레트 키 소문자. PUT·batch 응답의 회차에도 있다 |

**회차 기록 요청** (`PUT /medication-doses/101/2/2026-11-29`)

```json
{ "status": "TAKEN", "takenAt": "2026-11-29T09:10:00" }
```

- `status`: `TAKEN` 또는 `SKIPPED` (그 외 값은 400).
- `takenAt` (선택): `TAKEN` 일 때만 사용, 생략하면 현재 시각. 미래 시각은 400. `SKIPPED` 는 `takenAt` 을 비웁니다. 초 아래는 버리고 저장합니다 (`09:10:00.789` → `09:10:00`, 응답과 다시 읽은 값이 같음 — 복용을 끝낸 시각도 같음).
- 같은 회차에 다시 보내면 기존 기록을 덮어씁니다 (기록은 항상 1건).
- 기록 가능 날짜: 복약 기간 안에서 **오늘을 포함한 최근 7일** (논리적 날짜 기준 `오늘−6일 ~ 오늘`, 예: 오늘 11-29 → 11-23 ~ 11-29), 그리고 위 **포함 대상 회차**일 때만. 그 밖(미래·`오늘−7일` 이전·기간 밖·복용을 끝낸 뒤·나중에 추가한 시각의 적용일 전)은 400 `INVALID_DOSE_DATE` (기록 취소도 같음). 단 **복용을 끝내기 전에 미리 기록한, 끝낸 뒤 예정 회차**는 그대로 남아 회차 목록·요약·캘린더·리포트·내보내기에 보이고, 그 기록의 수정·취소도 된다 (R4-001 - 저녁 약을 미리 먹고 낮에 복용 끝내기). **끝낸 날(04:00 기준)에는** 끝낸 뒤 회차도 새로 기록할 수 있다 — 미리 기록한 회차를 취소한 뒤 [되돌리기]로 다시 기록하는 경우 (R4-008, 예전에는 400). 목록에는 여전히 기록한 회차만 보인다. **다음 날부터는** 기록 없는 끝낸 뒤 회차에 새로 기록할 수 없다 (400 `INVALID_DOSE_DATE`). 예정 시각 전인 오늘 회차도 미리 기록할 수 있습니다. 예전 `POST /medication-record` 도 같은 회차 규칙을 따릅니다.
- 다른 회원의 스케줄은 없는 것과 같게 404, 스케줄 소속이 아닌 `time-id`·그 회차 전에 삭제된 복용 시각은 404.
- **지우거나 바꾼 시각의 오늘 회차** (UX D50): 오늘 기록이 있던 시각을 지우거나 바꾸면 그 오늘 회차는 기록이 있는 동안 남고, 기록을
  취소하면 사라집니다 (놓침 아님). 취소한 **그날 안에는** 같은 PUT 으로 [되돌리기]가 됩니다 (예: 기록한 08:00 지움 → 취소 → 되돌리기,
  기록한 08:00 을 09:00 으로 바꿈(09:00 은 내일부터) → 08:00 취소 → 되돌리기). 다음은 받지 않고 **404 `TIME_NOT_FOUND`** 입니다
  (단건·일괄·예전 `POST /medication-record` 모두 같음 — 앱은 '목록이 바뀌었어요' 로 다시 읽는다):
  지우거나 바꿀 때 오늘 기록이 **없던** 시각(예: 기록 없던 08:00 을 지우고 08:00 을 다시 넣은 뒤 옛 08:00, 08:00 기록 → 취소 → 09:00 으로
  바꾼 뒤 옛 08:00), **같은 시각을 다시 넣어** 새 시각이 오늘 회차를 맡는 경우(08:00 기록 → 지움 → 취소 → 08:00 다시 넣음 → 옛 08:00),
  지운 날이 지난 뒤, 그리고 오늘 날짜가 아닌 회차 (끝낸 날 예외 R4-008 도 오늘 회차만 — 이틀 전에 지운 시각이 오늘 복용을 끝냈다고
  그날 회차로 기록되지 않는다). 2026-12 변경: 예전에는 오늘 끝난 시각이면 기록이 없었어도 받아 같은 날 같은 약 회차가 둘이 될 수 있었다.
- 같은 회차에 요청이 거의 동시에 와도(두 기기·연타) 차례로 덮어쓰며 409 로 실패하지 않습니다. 기록이 없던 회차를 정확히 동시에 처음 기록한 경우에만 한쪽이 409 `RESOURCE_CONFLICT` 입니다.
- 응답: 하루 회차 조회의 `doses[]` 항목과 같은 형식의 회차 1개 + **`rewards`** (이번 기록으로 지급된 미션 보상, 없으면 `[]`). 하마씨 미션 규칙은 아래 **하마씨 API** 참고.

**회차 기록 응답** (`PUT /medication-doses/101/3/2026-11-29` — 오늘 마지막 회차를 기록해 '오늘 약 기록' 달성)

```json
{
  "scheduleId": 101, "timeId": 3, "name": "혈압약", "memo": "식후 30분", "hasImage": true,
  "plannedAt": "2026-11-29T21:00:00", "status": "SKIPPED",
  "recordId": 504, "takenAt": null, "takenCount": 12, "doseIndex": 14, "totalCount": 28,
  "group": { "groupId": 3, "name": "병원 처방약", "color": "blue" },
  "rewards": [
    { "missionCode": "DOSE_ALL_RECORDED", "title": "오늘 약 기록", "amount": 10, "balanceAfter": 25 }
  ]
}
```

- `rewards` 는 기록(PUT)·일괄 기록(POST /batch) 응답에만 있습니다. 하루 회차 조회(GET)의 회차에는 없습니다.
- 기록 취소(DELETE) 는 코인을 회수하지 않고, 같은 날 다시 기록해도 다시 지급하지 않습니다 (`rewards: []`).

**일괄 기록 요청** (`POST /medication-doses/batch`)

```json
{
  "date": "2026-11-29",
  "doses": [
    { "scheduleId": 101, "timeId": 2 },
    { "scheduleId": 102, "timeId": 21 }
  ],
  "takenAt": "PLANNED"
}
```

- 모든 회차를 `TAKEN` 으로 기록합니다. `takenAt: "PLANNED"` 면 각 회차의 예정 시각(아직 오지 않은 회차는 현재 시각), 생략하면 현재 시각.
- 검증은 단건 기록과 같고, 하나라도 실패하면 전체가 취소됩니다.
- 응답: 기록 후 그날의 **하루 회차 조회 응답** 전체 + **`rewards`** (없으면 `[]`).

```json
{
  "date": "2026-11-29",
  "summary": { "scheduled": 2, "taken": 2, "skipped": 0, "missed": 0, "rate": 100.0, "beforeRegistration": 0 },
  "slots": [
    { "slot": "MORNING", "summary": { "scheduled": 2, "taken": 2, "skipped": 0, "missed": 0, "rate": 100.0, "beforeRegistration": 0 }, "doses": [ … ] },
    { "slot": "LUNCH", "summary": { "scheduled": 0, "taken": 0, "skipped": 0, "missed": 0, "rate": 0.0, "beforeRegistration": 0 }, "doses": [] },
    { "slot": "EVENING", "summary": { "scheduled": 0, "taken": 0, "skipped": 0, "missed": 0, "rate": 0.0, "beforeRegistration": 0 }, "doses": [] }
  ],
  "rewards": [
    { "missionCode": "DOSE_ALL_RECORDED", "title": "오늘 약 기록", "amount": 10, "balanceAfter": 15 }
  ]
}
```

---

**복약 통계 API (`/medication-stats`)**

| **기능** | **EndPoint** | **Method** | **비고** |
| --- | --- | --- | --- |
| 내 이행률 조회 | `/medication-stats/adherence?startDate&endDate` | `GET` | 기간별 통계, 최대 366일 |
| 내 현황 요약 | `/medication-stats/summary` | `GET` | 오늘/주간/월간 |

**집계 기준 (회차 상태 기준)** — 오늘·주간·월간·이행률은 복용 중인 약 + 복용을 끝낸 약의 끝내기 전 회차를 모두 센다

복약 기록이 아니라 위 **복용 회차**를 기준으로 셉니다. 기록이 없는 지난 회차(MISSED)와 안 먹음(SKIPPED)도 분모에 들어가므로 이행률은 100% 를 넘지 않습니다.

- 분모 = 시간이 지난 회차 = TAKEN + TAKEN_LATE + SKIPPED + MISSED (UPCOMING·DUE·미래 날짜 제외)
- 분자 = TAKEN + TAKEN_LATE
- 이행률 조회 기간은 양 끝 포함 최대 **366일**. `startDate > endDate` 또는 366일 초과는 `400 INVALID_QUERY_RANGE`.

| **필드** | **의미** |
| --- | --- |
| `adherence.totalScheduled` / `totalTaken` | 기간 내 분모 / 분자 |
| `adherence.dailyStats[].scheduled` / `taken` | 그날의 분모 / 분자 (미래 날짜는 0) |
| `adherence.missedDates` | 분모 > 0 인데 분자 = 0 인 날짜 |
| `summary.totalActiveSchedules` | 지금 먹고 있는 약 수 = 복용 중(`isActive`) && 오늘이 복용 기간 안 (리포트의 '먹고 있는 약'과 같은 기준). 복용을 끝냈거나 기간이 지났거나 아직 시작 전인 약은 빠진다 (예전에는 끝낸 약도 셌다) |
| `summary.todayScheduled` | 오늘 **전체** 회차 수 (아직 시간이 안 된 회차 포함, "3/5" 표시용) |
| `summary.todayTaken` | 오늘 복용 회차 수 (TAKEN + TAKEN_LATE) |
| `summary.todayAdherenceRate` | 오늘 이행률 (분모는 시간이 지난 회차) |
| `summary.weeklyAdherenceRate` / `monthlyAdherenceRate` | 이번 주(월요일~오늘) / 이번 달(1일~오늘) 이행률 |
| `summary.scheduleSummaries[]` | 위 '지금 먹고 있는 약'만, 스케줄 ID 순 |
| `summary.scheduleSummaries[].totalRecords` | 복약 시작일(366일보다 오래되면 최근 366일) ~ 오늘 시간이 지난 회차 수 (기록 없는 회차 포함) |
| `summary.scheduleSummaries[].takenCount` | 그중 복용한 회차 수 |

**복약 통계 데이터 구조**

**이행률 응답**

```json
{
  "startDate": "2025-12-01",
  "endDate": "2025-12-31",
  "totalScheduled": 90,
  "totalTaken": 82,
  "adherenceRate": 91.1,
  "missedDates": ["2025-12-15", "2025-12-22"],
  "dailyStats": [...]
}
```

**현황 요약 응답**

```json
{
  "totalActiveSchedules": 5,
  "todayScheduled": 12,
  "todayTaken": 8,
  "todayAdherenceRate": 88.9,
  "weeklyAdherenceRate": 85.5,
  "monthlyAdherenceRate": 91.2,
  "scheduleSummaries": [...]
}
```

> 예시: 오늘 회차 12개 중 시간이 지난 9개에서 8개 복용 → `todayTaken: 8`, `todayAdherenceRate: 88.9` (남은 3개는 아직 UPCOMING/DUE).

---

**복약 스케줄 그룹 API (`/medication-group`)**

그룹 = 사용자가 약에 붙이는 이름표 ("정신과 약", "영양제"). 한 약은 그룹 **0~1개**. 홈은 계속 시간대로 묶고, 그룹은 색 점·이름으로만 보인다.

| **기능** | **EndPoint** | **Method** | **비고** |
| --- | --- | --- | --- |
| 그룹 목록 조회 | `/medication-group` | `GET` | 최근 만든 순, `scheduleCount` 포함 |
| 그룹 상세 조회 | `/medication-group/{group-id}` | `GET` | 다른 회원·없는 그룹 404 |
| 그룹 생성 | `/medication-group` | `POST` | 201, `scheduleIds` 로 약까지 한 번에 |
| 그룹 수정 | `/medication-group/{group-id}` | `PUT` | 보낸 필드만, `scheduleIds` 는 약 구성 교체 |
| 그룹 삭제 | `/medication-group/{group-id}` | `DELETE` | 204, 약은 남고 그룹만 없어짐 |
| 약 하나의 그룹 지정 | `/medication-schedule/{id}/group` | `PUT` | 위 **복약 그룹 지정** 참고 |

**그룹 색 (팔레트 키 8개)**: `red` · `orange` · `yellow` · `green` · `teal` · `blue` · `purple` · `pink` — 디자인 범주 색 `category.{key}` 와 같은 키(소문자). 서버는 키만 저장하고 실제 색·다크 모드·대비는 앱 토큰이 맡는다. 요청은 대소문자를 가리지 않고(`"BLUE"` 도 됨), 응답은 항상 소문자. 팔레트 밖 값(예전 `#RRGGBB`)은 `400`. 예전에 저장된 hex 는 가장 가까운 키로 옮겨졌다.

**그룹 생성 요청**

```json
{
  "name": "영양제",
  "description": "아침 식후",
  "color": "green",
  "scheduleIds": [101, 102]
}
```

- `name` 필수 1~20자 (같은 이름 `409 DUPLICATE_GROUP_NAME`), `description` 선택 0~**100자** (UX 확정 한도, 예전 255자).
  같은 이름은 대소문자·악센트를 무시하고 비교하며(`Vitamin` = `vitamin`), 서로 다른 이모지는 다른 이름입니다.
  같은 이름으로 동시에 만들거나 바꿔도 하나만 성공하고 나머지는 `409 DUPLICATE_GROUP_NAME` 입니다 (DB 유니크 제약).
  이름을 대소문자·악센트만 바꾸는 수정(`vitamin` → `Vitamin`)은 자기 자신과 겹치지 않아 `200` 입니다 (예전에는 409).
- `color` 생략 시 아직 안 쓴(가장 적게 쓴) 색을 위 순서대로 자동 배정 (등록 화면의 인라인 "+ 새 그룹").
- `scheduleIds` 선택: 이 그룹에 넣을 **내** 약. 다른 그룹에 있던 약은 옮겨진다. 다른 회원의 약·없는 약 모두 `404 SCHEDULE_NOT_FOUND`.

**그룹 수정 요청** — 바꿀 필드만

```json
{ "name": "병원 처방약", "color": "blue", "scheduleIds": [101, 103] }
```

- `scheduleIds` 를 보내면 그룹의 약 구성을 **이 목록으로 바꾼다** (빠진 약은 그룹에서 빠지고, 다른 그룹 약은 옮겨 옴). 생략(`null`)하면 그대로, `[]` 면 모두 뺀다.

**그룹 응답** (생성 201 · 조회 · 수정 200, 목록은 이 객체의 배열)

```json
{
  "groupId": 3,
  "memberId": 1,
  "name": "병원 처방약",
  "description": null,
  "color": "blue",
  "scheduleCount": 2,
  "activeScheduleCount": 1,
  "createdAt": "2026-11-29T10:00:00"
}
```

- `scheduleCount` = 그룹에 넣은 약 수 (복용을 끝낸 약 포함), `activeScheduleCount` = 그중 복용 중(`isActive`)인 약 수 ("약 3개" 표시는 화면에서 고른다).
- 오류: 없는 그룹·다른 회원의 그룹 `404 MEDICATION_GROUP_NOT_FOUND`, 이름 중복 `409 DUPLICATE_GROUP_NAME`, 약관 미동의 회원의 생성·수정 `403 TERMS_CONSENT_REQUIRED`.

---

**증상(부작용) API (`/side-effect`)**

> 화면 용어는 "증상". 회원은 모두 **JWT 토큰**으로 식별하며 경로·쿼리·바디에 memberId 를 넣지 않는다 (옛 `/list/{member-id}` 는 2026-11-30 삭제 → 404, 옛 `?userId=` 는 보내도 무시).

| **기능** | **EndPoint** | **Method** | **비고** |
| --- | --- | --- | --- |
| 증상 목록(카탈로그) | `/side-effect/catalog` | `GET` | 시스템 증상 19개(그룹 4개) + 내 직접 입력 증상 |
| 직접 입력 증상 추가 | `/side-effect/custom` | `POST` | 새로 만들면 201, 같은 이름이 있으면 200 + 기존 증상 |
| 최근 & MY 증상 | `/side-effect/recent` | `GET` | 오늘 포함 최근 14일, 최신순 배열 (쿼리 없음) |
| 최근에서 숨기기 | `/side-effect/recent/{side-effect-id}` | `DELETE` | 204. 기록은 유지, 다시 기록하면 다시 보임. 여러 번·동시에 보내도 204 (예전에는 동시 첫 숨기기 한쪽이 409) |
| 증상 기록 생성 | `/side-effect/record` | `POST` | 201 + 기록 본문. 기록 시각 = 서버 저장 시각 |
| 내 기록 목록 조회 | `/side-effect/record?page&size` | `GET` | 페이지네이션, 선택 필터 `date` 또는 `from`·`to` |
| 상세 조회 | `/side-effect/{record-id}` | `GET` | 본인 기록만 (남의 기록은 없는 것과 같게 404) |
| 삭제 | `/side-effect/{record-id}` | `DELETE` | 204 No Content |

**증상 데이터 구조**

**증상 그룹 (`category`)**

| **값** | **왼쪽 탭 라벨 (`tabLabel`)** | **섹션 제목 (`sectionTitle`)** |
| --- | --- | --- |
| `EMOTION` | 감정 변화 | 감정 관련 증상 |
| `PHYSICAL` | 신체 | 신체 증상 |
| `PHYSIOLOGICAL` | 생리적 | 생리적 변화 |
| `COGNITIVE` | 인지&집중 | 인지 & 집중 문제 |

**시스템 증상 (`code`, `sortOrder` 순)** — 표시 이름은 바뀔 수 있으니 앱은 `code` 를 키로 쓴다.

| **sortOrder** | **group** | **code** | **name** |
| --- | --- | --- | --- |
| 1 | EMOTION | `DEPRESSED` | 우울감 |
| 2 | EMOTION | `ANXIOUS` | 불안/초조함 |
| 3 | EMOTION | `IRRITABLE` | 짜증 |
| 4 | EMOTION | `APATHY` | 무감정 |
| 5 | EMOTION | `LETHARGY` | 무기력 |
| 6 | EMOTION | `MOOD_SWING` | 감정기복 심함 |
| 7 | PHYSICAL | `NAUSEA` | 메스꺼움 |
| 8 | PHYSICAL | `HEARTBURN` | 속쓰림 |
| 9 | PHYSICAL | `HEADACHE` | 두통 |
| 10 | PHYSICAL | `DIZZINESS` | 어지러움 |
| 11 | PHYSICAL | `BOWEL` | 설사/변비 |
| 12 | PHYSICAL | `TREMOR` | 손발 떨림 |
| 13 | PHYSICAL | `DRY_MOUTH` | 입 마름 |
| 14 | PHYSIOLOGICAL | `WEIGHT_CHANGE` | 급격한 체중변화 |
| 15 | PHYSIOLOGICAL | `APPETITE_CHANGE` | 급격한 식욕 변화 |
| 16 | PHYSIOLOGICAL | `LOW_LIBIDO` | 성욕 저하 |
| 17 | COGNITIVE | `INATTENTION` | 주의력 저하(멍함) |
| 18 | COGNITIVE | `MEMORY_LOSS` | 기억력 감소 |
| 19 | COGNITIVE | `CONCENTRATION` | 집중 어려움 |

> `sideEffectId` 는 DB 마다 다를 수 있으니 하드코딩하지 말고 카탈로그 응답에서 code → id 로 찾는다.

**증상 목록 응답 (`GET /side-effect/catalog`)**

```json
{
  "groups": [
    {
      "group": "EMOTION",
      "tabLabel": "감정 변화",
      "sectionTitle": "감정 관련 증상",
      "items": [
        { "sideEffectId": 1, "code": "DEPRESSED", "name": "우울감", "category": "EMOTION", "sortOrder": 1, "isCustom": false }
      ]
    },
    {
      "group": "PHYSICAL",
      "tabLabel": "신체",
      "sectionTitle": "신체 증상",
      "items": [
        { "sideEffectId": 7, "code": "NAUSEA", "name": "메스꺼움", "category": "PHYSICAL", "sortOrder": 7, "isCustom": false },
        { "sideEffectId": 8, "code": "HEARTBURN", "name": "속쓰림", "category": "PHYSICAL", "sortOrder": 8, "isCustom": false }
      ]
    }
  ],
  "customItems": [
    { "sideEffectId": 41, "code": null, "name": "충동 조절 안됨", "category": null, "sortOrder": 0, "isCustom": true }
  ]
}
```

- `groups` 는 항상 4개, 위 순서. 각 `items` 는 `sortOrder` 순 (위 예시는 일부 생략).
- `customItems` 는 내가 직접 추가한 증상 전체(최신순). 화면 노출은 "최근 & MY" 규칙(`/side-effect/recent`)을 따른다.

**직접 입력 증상 추가 (`POST /side-effect/custom`)**

```json
{ "name": "충동 조절 안됨" }
```

- 이름: 앞뒤 공백 제외 1–20자 (위반 시 400 `INVALID_INPUT`).
- 이름이 같은(공백·대소문자 무시, 예: "입마름" = "입 마름") 시스템 증상 또는 내 증상이 있으면 새로 만들지 않고 그 증상을 **200** 으로 돌려준다 (`created: false`). 새로 만들면 **201**.
  내 증상은 서버 DB 의 이름 비교 규칙(대소문자·**악센트** 무시, 서로 다른 이모지는 다름)으로도 같은지 본다 — "Cafe" 가 있으면 "Café" 도 그 증상(200). 예전에는 이 경우 409 였다.
- 같은 이름을 거의 동시에 두 번 보내도(연타·두 기기) 409 없이 둘 다 같은 증상을 받는다 (하나만 `created: true`).

```json
{
  "sideEffectId": 41,
  "code": null,
  "name": "충동 조절 안됨",
  "category": null,
  "sortOrder": 0,
  "isCustom": true,
  "created": true
}
```

**최근 & MY 응답 (`GET /side-effect/recent`)** — 배열, `lastUsedAt` 최신순

```json
[
  { "sideEffectId": 9, "code": "HEADACHE", "name": "두통", "category": "PHYSICAL", "isCustom": false, "lastUsedAt": "2026-11-29T09:10:00" },
  { "sideEffectId": 41, "code": null, "name": "충동 조절 안됨", "category": null, "isCustom": true, "lastUsedAt": "2026-11-28T21:03:12" }
]
```

- 포함: 오늘(04:00 기준) 포함 최근 14일(13일 전 날 **04:00** 이후 — 앱의 하루 경계, 예전에는 달력 자정) 안에 기록한 증상 + 그 기간에 직접 추가한 내 증상.
- `lastUsedAt` = 마지막 기록 시각 (직접 추가한 증상은 추가 시각과 기록 시각 중 늦은 쪽).
- 숨긴 증상은 숨긴 시각 이후 다시 기록하기 전까지 빠진다.
- 예전 클라이언트가 보내던 `?userId=` 는 받지 않는다 (보내도 무시, 늘 토큰 회원 기준 — 2026-11-30 까지는 남의 ID 면 403 이었다).

**증상 기록 생성 요청 (`POST /side-effect/record`)**

```json
{
  "sideEffects": [
    { "sideEffectId": 9, "degree": 3 },
    { "sideEffectId": 41, "degree": 2 }
  ]
}
```

- `degree`: **1 약함 · 2 불편함 · 3 심각함** (1–3 밖이면 400).
- 같은 `sideEffectId` 를 두 번 넣으면 400 `DUPLICATE_SIDE_EFFECT_IN_RECORD`. 최대 50개.
- 없는 증상·다른 회원의 직접 입력 증상이면 404 `SIDE_EFFECT_NOT_FOUND`.
- 기록 시각은 서버 저장 시각. 예전 필드 `memberId`·`createdAt` 은 보내도 무시된다.
- `linkedMedicationScheduleId` (선택): 본인 복약 스케줄이면 연결, 아니면 무시.

**기록 응답 (생성 201 / 상세 조회 200)**

```json
{
  "sideEffectRecordId": 100,
  "memberId": 1,
  "createdAt": "2026-11-29T09:10:00",
  "sideEffects": [
    { "sideEffectId": 9, "name": "두통", "degree": 3, "code": "HEADACHE", "isCustom": false },
    { "sideEffectId": 41, "name": "충동 조절 안됨", "degree": 2, "code": null, "isCustom": true }
  ]
}
```

**목록 조회 (`GET /side-effect/record?page=0&size=20`)** — 최신순, 응답은 `records[]`(위 기록 응답) + 페이지 정보

| **쿼리** | **설명** |
| --- | --- |
| `page`, `size` | 페이지 번호(0부터), 크기(최대 100) |
| `date` (선택) | 그날 기록만. 하루 = `[date 04:00, 다음날 04:00)` (복용 회차와 같은 기준) |
| `from`, `to` (선택) | 기간 기록만 (양 끝 포함, 최대 366일, 같은 04:00 기준). 둘 다 보내야 함 |

- `date` 와 `from`·`to` 를 함께 보내거나, `from`·`to` 중 하나만 보내거나, `from > to`·366일 초과면 400 `INVALID_QUERY_RANGE`.
- 필터가 없으면 전체 기록.

---

**수면 기록 API (`/sleep-record`)**

> 기록 날짜(`recordDate`) = **기상 시각이 속한 논리적 날짜**(04:00 기준 — 04:00 전 기상은 전날, D39), 회원·날짜당 1건. 모두 토큰 회원 기준.
> 기록 날짜가 오늘(04:00 기준)보다 뒤인 기상 시각은 `400 INVALID_INPUT` + `violations.wakeAt` (생성·수정, 예전에는 저장됐다).

| **기능** | **EndPoint** | **Method** | **비고** |
| --- | --- | --- | --- |
| 생성 | `/sleep-record` | `POST` | 201. 같은 날짜가 있으면 409 → 앱이 확인 후 PUT |
| 날짜별 조회 | `/sleep-record/date/{record-date}` | `GET` | `yyyy-MM-dd`, 없으면 404 |
| 기간 조회 | `/sleep-record?from={yyyy-MM-dd}&to={yyyy-MM-dd}` | `GET` | 양 끝 포함, 최대 366일, 날짜 오름차순 배열 |
| 수정 | `/sleep-record/{sleep-record-id}` | `PUT` | 전체 교체. 남의 기록은 404 |
| 삭제 | `/sleep-record/{sleep-record-id}` | `DELETE` | 204. 남의 기록은 404 |

**생성/수정 요청**

```json
{
  "sleepAt": "2026-11-28T23:40",
  "wakeAt": "2026-11-29T07:30",
  "refreshed": true
}
```

- `sleepAt`·`wakeAt` 필수. 초는 버리고 분 단위로 저장.
- `wakeAt` 은 `sleepAt` 보다 늦고, 수면 시간 1분 이상 24시간(1440분) 이하 — 위반 시 400 `INVALID_SLEEP_PERIOD`.
- `refreshed`: 개운했나요? `true` 👍 / `false` 👎 / `null` 선택 안 함. PUT 에서 생략하면 `null` 로 지워진다.
- 수정으로 기상 날짜가 바뀌어 다른 기록과 겹치면 409 `SLEEP_RECORD_ALREADY_EXISTS`.

**수면 기록 응답 (생성 201 / 조회·수정 200, 기간 조회는 이 객체의 배열)**

```json
{
  "sleepRecordId": 1,
  "memberId": 1,
  "recordDate": "2026-11-29",
  "sleepAt": "2026-11-28T23:40:00",
  "wakeAt": "2026-11-29T07:30:00",
  "durationMinutes": 470,
  "evaluation": "GOOD",
  "refreshed": true,
  "createdAt": "2026-11-29T07:35:12",
  "updatedAt": null
}
```

**수면 평가 (`evaluation`)**

| **값** | **라벨** | **기준 (`durationMinutes`)** |
| --- | --- | --- |
| `SHORT` | 부족 | ≤ 300 (5시간 이하) |
| `GOOD` | 최적 | 301 – 509 |
| `LONG` | 과다 | ≥ 510 (8시간 30분 이상) |

---

**마음 일기 API (`/mood-diary`)**

| **기능** | **EndPoint** | **Method** | **비고** |
| --- | --- | --- | --- |
| 생성 | `/mood-diary` | `POST` | 하루 1회 제한 (같은 날짜 두 번째는 동시에 보내도 409 `DIARY_ALREADY_EXISTS`, 예전에는 동시 요청이 일반 409 `RESOURCE_CONFLICT`) |
| 상세 조회 | `/mood-diary/{id}` | `GET` | 소유자만 접근 |
| 내 목록 조회 | `/mood-diary?page&size` | `GET` | 최신순, 페이지네이션 |
| 날짜별 조회 | `/mood-diary/date/{diary-date}` | `GET` | yyyy-MM-dd, 없으면 404 `MOOD_DIARY_NOT_FOUND` |
| 수정 | `/mood-diary/{id}` | `PUT` | 날짜 변경 불가 |
| 삭제 | `/mood-diary/{id}` | `DELETE` | 소유자만 삭제 |
| 통계 조회 | `/mood-diary/stats?startDate&endDate` | `GET` | 기분 분포, 연속 작성일(`consecutiveDays`, 아래). 최대 366일, 역순·초과는 400 `INVALID_QUERY_RANGE` |
| 캘린더 조회 | `/mood-diary/calendar?year&month` | `GET` | 월별 작성 현황. `month` 1~12·`year` 1900~2999 밖은 400 `INVALID_QUERY_RANGE` |

- 생성 본문에 `memberId` 필드는 없다 (회원은 토큰으로 정함, 옛 앱처럼 보내도 모르는 필드라 무시).
- `diaryDate` 는 오늘(04:00 기준 논리적 날짜)까지. 미래 날짜는 `400 INVALID_INPUT` + `violations.diaryDate` "오늘 이후 날짜에는 일기를 쓸 수 없어요." (예전에는 저장됐다)
- 통계의 `consecutiveDays` = 홈 `streakDays` 와 같은 규칙으로 일기만 센 연속 작성일: 오늘(오늘 일기가 아직 없으면 어제)부터 거꾸로 일기를 쓴 날이 끊기지 않은 일수, 조회 기간 앞으로 이어지면 그 앞도 센다. 지난 기간(`endDate` < 오늘)은 `endDate`(그날 없으면 그 전날)부터. (예전에는 `endDate` 부터라 이번 달처럼 미래가 포함된 기간이면 늘 0)
- 날짜별 조회의 경로 변수는 날짜 모양만 받는다 — 회원 ID 를 넣던 옛 `/mood-diary/date/{member-id}?diaryDate=` 같은 숫자 경로는 404.

- **검색(`GET /mood-diary/search/{member-id}`)은 제거됨 → 404** (2026-11). 일기 본문은 암호화해 저장하므로 서버에서 내용을 검색할 수 없어 항상 빈 결과였고, 앱 설계에도 없다. 검색이 필요해지면 기기에서 받은 일기로 앱이 검색한다.

**마음 일기 데이터 구조**

**생성 요청 (템플릿 형식)**

```json
{
  "diaryDate": "2025-12-01",
  "moodType": "HAPPY",
  "diaryType": "TEMPLATE",
  "templateAnswer1": "오늘 친구와 만났습니다.",
  "templateAnswer2": "행복한 감정을 느꼈어요.",
  "templateAnswer3": "친구가 잘 들어줘서요.",
  "templateAnswer4": "자주 이런 날이 있었으면."
}
```

**생성 요청 (자유 형식)**

```json
{
  "diaryDate": "2025-12-01",
  "moodType": "PEACEFUL",
  "diaryType": "FREE_FORM",
  "freeContent": "오늘은 전반적으로 평온한 하루였다..."
}
```

**기분만 기록 (오늘은 간단히)**

```json
{
  "diaryDate": "2026-11-29",
  "moodType": "PEACEFUL",
  "diaryType": "MOOD_ONLY"
}
```

`diaryType`: `TEMPLATE`(질문 4개 모두 필수) · `FREE_FORM`(`freeContent` 필수) · `MOOD_ONLY`(본문 없음, 보내도 무시).

**생성 응답** (201) — 오늘(04:00 기준 논리적 날짜) 일기면 '기분 기록' 미션 보상이 `rewards` 에 담깁니다. 지난 날짜 일기나 이미 받은 날은 `[]`. 조회·수정 응답에는 `rewards` 가 없습니다.

```json
{
  "moodDiaryId": 31,
  "memberId": 1,
  "diaryDate": "2026-11-29",
  "moodType": "PEACEFUL",
  "diaryType": "MOOD_ONLY",
  "templateAnswer1": null,
  "templateAnswer2": null,
  "templateAnswer3": null,
  "templateAnswer4": null,
  "freeContent": null,
  "createdAt": "2026-11-29T21:30:00",
  "rewards": [
    { "missionCode": "MOOD_RECORDED", "title": "기분 기록", "amount": 5, "balanceAfter": 30 }
  ]
}
```

**기분 타입 (MoodType):**

| **값** | **의미** |
| --- | --- |
| `HAPPY` | 행복 |
| `EXCITED` | 신남 |
| `PEACEFUL` | 평온 |
| `ANXIOUS` | 불안&긴장 |
| `LETHARGIC` | 무기력 |
| `ANGRY` | 분노 |
| `SAD` | 슬픔 |

**통계 응답**

```json
{
  "startDate": "2025-12-01",
  "endDate": "2025-12-31",
  "totalWrittenDays": 25,
  "totalDays": 31,
  "writingRate": 80.6,
  "consecutiveDays": 12,
  "moodDistribution": {
    "HAPPY": 8,
    "PEACEFUL": 5,
    "EXCITED": 4
  },
  "mostFrequentMood": "HAPPY"
}
```

**캘린더 응답**

```json
{
  "year": 2025,
  "month": 12,
  "totalDays": 31,
  "writtenDays": 25,
  "writingRate": 80.6,
  "records": [
    {
      "day": 1,
      "date": "2025-12-01",
      "hasEntry": true,
      "moodType": "HAPPY",
      "moodDiaryId": 123
    }
  ]
}
```

---

**홈 캘린더 API (`/home/calendar`)**

> 홈 주간 캘린더(날짜별 복약 이행률·증상 표시)와 인사 문구용 연속 기록일을 한 번에 돌려준다. 회원은 토큰 기준(경로에 회원 ID 없음).

| **기능** | **EndPoint** | **Method** | **비고** |
| --- | --- | --- | --- |
| 홈 캘린더 | `/home/calendar?from={yyyy-MM-dd}&to={yyyy-MM-dd}` | `GET` | 양 끝 포함, 최대 62일 (월간 6주 42일 포함) |

**응답** (`GET /home/calendar?from=2026-11-23&to=2026-11-30`, 현재 2026-11-29 12:00)

```json
{
  "from": "2026-11-23",
  "to": "2026-11-30",
  "today": "2026-11-29",
  "streakDays": 11,
  "hasAnyRecord": true,
  "days": [
    { "date": "2026-11-23", "doseRate": 50.0, "hasSymptom": false, "hasSleep": false, "hasDiary": false, "isFuture": false },
    { "date": "2026-11-24", "doseRate": 50.0, "hasSymptom": false, "hasSleep": false, "hasDiary": true, "isFuture": false },
    { "date": "2026-11-25", "doseRate": 100.0, "hasSymptom": true, "hasSleep": true, "hasDiary": false, "isFuture": false },
    { "date": "2026-11-26", "doseRate": 33.3, "hasSymptom": false, "hasSleep": true, "hasDiary": true, "isFuture": false },
    { "date": "2026-11-27", "doseRate": 100.0, "hasSymptom": true, "hasSleep": true, "hasDiary": false, "isFuture": false },
    { "date": "2026-11-28", "doseRate": 33.3, "hasSymptom": true, "hasSleep": true, "hasDiary": true, "isFuture": false },
    { "date": "2026-11-29", "doseRate": 100.0, "hasSymptom": true, "hasSleep": true, "hasDiary": true, "isFuture": false },
    { "date": "2026-11-30", "doseRate": 0.0, "hasSymptom": false, "hasSleep": false, "hasDiary": false, "isFuture": true }
  ]
}
```

| **필드** | **설명** |
| --- | --- |
| `today` | 오늘 (04:00 기준 논리적 날짜). 새벽 04:00 전에는 전날 |
| `streakDays` | 연속 기록일 = 오늘(오늘 기록이 아직 없으면 어제)부터 거꾸로 "기록한 날"이 끊기지 않은 일수. 오늘·어제 모두 없으면 `0` |
| `hasAnyRecord` | 기록이 한 번이라도 있는지 (기간과 무관) |
| `days[].doseRate` | `GET /medication-doses?date=` 의 `summary.rate` 와 **같은 계산** (UPCOMING·DUE 제외). 그날 예정 회차가 없으면 `null`. 미래 날짜는 예정 회차가 있으면 `0.0` 이므로 `isFuture` 로 구분 |
| `days[].hasSymptom` | 증상 기록 시각이 `[D 04:00, D+1 04:00)` 안 |
| `days[].hasSleep` | 수면 기록 날짜(= 기상 시각의 04:00 기준 날짜)가 D |
| `days[].hasDiary` | 마음 일기 날짜가 D |
| `days[].isFuture` | D > `today` |

- **기록한 날** = 복약 체크(먹음·안 먹음, 회차 날짜 기준) · 증상(기록 시각 04:00 기준) · 수면(기상 날짜) · 마음 일기(일기 날짜) 중 하나라도 있는 날. 지난 회차를 소급 기록하면(최근 7일) 그 날짜도 기록한 날이 된다.
- 홈 인사 문구 고르기 (ux home.md): `hasAnyRecord=false` → 첫 방문 / `streakDays ≥ 2` → "연속으로 N일째" / `streakDays = 1` → 시작 / `streakDays = 0 && hasAnyRecord` → 복귀 5종.
- `from > to` 또는 62일 초과는 400 `INVALID_QUERY_RANGE`.

---

**하루 로그 API (`/daily-log`)**

> 홈 [하루 로그] 탭용. 그날의 증상·수면·마음 일기 기록을 한 번에 돌려준다. 회원은 토큰 기준.

| **기능** | **EndPoint** | **Method** | **비고** |
| --- | --- | --- | --- |
| 하루 로그 | `/daily-log?date={yyyy-MM-dd}` | `GET` | `date` 생략 시 오늘 (04:00 기준) |

**응답** (`GET /daily-log?date=2026-11-29`)

```json
{
  "date": "2026-11-29",
  "symptoms": [
    {
      "recordId": 4,
      "createdAt": "2026-11-29T09:12:00",
      "items": [
        { "sideEffectId": 9, "name": "두통", "degree": 3, "code": "HEADACHE", "isCustom": false },
        { "sideEffectId": 10, "name": "어지러움", "degree": 2, "code": "DIZZINESS", "isCustom": false }
      ]
    },
    {
      "recordId": 5,
      "createdAt": "2026-11-30T01:30:00",
      "items": [
        { "sideEffectId": 1, "name": "우울감", "degree": 1, "code": "DEPRESSED", "isCustom": false }
      ]
    }
  ],
  "sleep": {
    "sleepRecordId": 5,
    "memberId": 1,
    "recordDate": "2026-11-29",
    "sleepAt": "2026-11-28T23:40:00",
    "wakeAt": "2026-11-29T07:30:00",
    "durationMinutes": 470,
    "evaluation": "GOOD",
    "refreshed": true,
    "createdAt": "2026-11-29T07:35:12",
    "updatedAt": null
  },
  "diary": {
    "moodDiaryId": 4,
    "moodType": "PEACEFUL",
    "diaryType": "FREE_FORM",
    "preview": "산책하고 와서 기분이 좋아졌다"
  }
}
```

| **필드** | **설명** |
| --- | --- |
| `symptoms` | 기록 시각이 `[date 04:00, 다음날 04:00)` 인 증상 기록 (기록 시각 오름차순). 새벽 01:30 기록은 전날 하루에 들어간다. 없으면 `[]` |
| `symptoms[].items` | 증상 기록 응답의 `sideEffects` 와 같은 형식. 심각도 높은 순 → 증상 ID 순 |
| `sleep` | 그날(기상 날짜) 수면 기록 = 수면 기록 응답과 같은 형식. 없으면 `null` |
| `diary` | 그날 마음 일기 요약. 없으면 `null` |
| `diary.preview` | 본문 첫 줄(앞뒤 공백 제거, 템플릿 형식은 처음으로 답한 문항), 최대 40자 넘으면 40자 + `…`. 기분만 기록(`MOOD_ONLY`)이면 `null` → 앱이 "기분만 기록했어요" |

---

**리포트 API (`/report`)**

> 리포트 탭의 [종합 · 수면 · 증상 · 마음] 세그먼트를 **한 번의 응답**으로 돌려준다. 기간은 오늘(04:00 기준)로 끝나는 7·30·60일. 변화 문장을 위해 바로 앞의 같은 길이 기간과 비교한다. 회원은 토큰 기준.

| **기능** | **EndPoint** | **Method** | **비고** |
| --- | --- | --- | --- |
| 리포트 | `/report?days={7\|30\|60}` | `GET` | `days` 생략 시 7. 그 밖의 값은 400 `INVALID_REPORT_PERIOD` |

**응답** (`GET /report?days=7`, 현재 2026-11-29 12:00 — `symptom.daily` 는 7일 중 일부만 표시)

```json
{
  "from": "2026-11-23",
  "to": "2026-11-29",
  "days": 7,
  "recordDays": 7,
  "hasEnoughData": true,
  "medication": {
    "activeNames": ["비타민D", "혈압약"],
    "counted": 17, "taken": 11, "takenLate": 0, "skipped": 2, "missed": 4,
    "rate": 64.7,
    "previousRate": 33.3,
    "recordDays": 7,
    "previousRecordDays": 6,
    "schedules": [
      { "scheduleId": 2, "name": "비타민D", "counted": 4, "taken": 2, "skipped": 0, "missed": 2, "rate": 50.0 },
      { "scheduleId": 1, "name": "혈압약", "counted": 13, "taken": 9, "skipped": 2, "missed": 2, "rate": 69.2 }
    ],
    "feedback": [
      "그 전 7일(33.3%)보다 먹은 비율이 늘었어요."
    ]
  },
  "sleep": {
    "recordDays": 5,
    "hasEnoughData": true,
    "averageDurationMinutes": 430,
    "averageSleepTime": "23:46:00",
    "averageWakeTime": "06:56:00",
    "evaluationCounts": { "SHORT": 0, "GOOD": 5, "LONG": 0 },
    "longest": { "date": "2026-11-29", "durationMinutes": 470 },
    "shortest": { "date": "2026-11-27", "durationMinutes": 340 },
    "previousAverageDurationMinutes": 510,
    "previousRecordDays": 4,
    "records": [
      { "date": "2026-11-25", "sleepAt": "2026-11-24T23:50:00", "wakeAt": "2026-11-25T07:10:00", "durationMinutes": 440, "evaluation": "GOOD", "refreshed": true },
      { "date": "2026-11-26", "sleepAt": "2026-11-25T23:10:00", "wakeAt": "2026-11-26T06:40:00", "durationMinutes": 450, "evaluation": "GOOD", "refreshed": true },
      { "date": "2026-11-27", "sleepAt": "2026-11-27T00:40:00", "wakeAt": "2026-11-27T06:20:00", "durationMinutes": 340, "evaluation": "GOOD", "refreshed": true },
      { "date": "2026-11-28", "sleepAt": "2026-11-27T23:30:00", "wakeAt": "2026-11-28T07:00:00", "durationMinutes": 450, "evaluation": "GOOD", "refreshed": true },
      { "date": "2026-11-29", "sleepAt": "2026-11-28T23:40:00", "wakeAt": "2026-11-29T07:30:00", "durationMinutes": 470, "evaluation": "GOOD", "refreshed": true }
    ],
    "feedback": [
      "지난 7일 중 기록한 5일 동안 하루 평균 7시간 10분 잤고, 대체로 오후 11시 46분에 잠들어 오전 6시 56분에 일어났어요."
    ]
  },
  "symptom": {
    "recordDays": 4,
    "hasEnoughData": true,
    "totalScore": 11,
    "averageScore": 2.8,
    "peak": {
      "date": "2026-11-29", "score": 6,
      "items": [
        { "sideEffectId": 9, "name": "두통", "degree": 3 },
        { "sideEffectId": 10, "name": "어지러움", "degree": 2 },
        { "sideEffectId": 1, "name": "우울감", "degree": 1 }
      ]
    },
    "rising": { "from": "2026-11-27", "to": "2026-11-29" },
    "mainCategory": { "category": "PHYSICAL", "tabLabel": "신체", "sectionTitle": "신체 증상" },
    "categories": [
      { "category": "PHYSICAL", "tabLabel": "신체", "sectionTitle": "신체 증상", "count": 6, "totalScore": 12, "ratio": 75.0 },
      { "category": "EMOTION", "tabLabel": "감정 변화", "sectionTitle": "감정 관련 증상", "count": 2, "totalScore": 3, "ratio": 25.0 }
    ],
    "previousRecordDays": 3,
    "previousAverageScore": 4.0,
    "top": [
      { "sideEffectId": 9, "code": "HEADACHE", "name": "두통", "category": "PHYSICAL", "count": 3, "totalScore": 6 },
      { "sideEffectId": 10, "code": "DIZZINESS", "name": "어지러움", "category": "PHYSICAL", "count": 2, "totalScore": 3 },
      { "sideEffectId": 1, "code": "DEPRESSED", "name": "우울감", "category": "EMOTION", "count": 1, "totalScore": 1 },
      { "sideEffectId": 7, "code": "NAUSEA", "name": "메스꺼움", "category": "PHYSICAL", "count": 1, "totalScore": 1 }
    ],
    "daily": [
      { "date": "2026-11-23", "score": 0, "items": [] },
      { "date": "2026-11-27", "score": 1, "items": [{ "sideEffectId": 9, "name": "두통", "degree": 1 }] },
      { "date": "2026-11-28", "score": 3, "items": [{ "sideEffectId": 9, "name": "두통", "degree": 2 }, { "sideEffectId": 10, "name": "어지러움", "degree": 1 }] }
    ],
    "feedback": [
      "지난 7일 중 증상을 기록한 4일의 평균 점수는 2.8점이에요.",
      "가장 자주 기록한 증상은 두통이에요. 3번 기록했어요.",
      "11월 27일부터 증상 점수가 계속 높아졌어요. 증상이 이어지면 의사나 약사와 상담해 보세요."
    ]
  },
  "mood": {
    "recordDays": 4,
    "hasEnoughData": true,
    "leaders": ["PEACEFUL", "LETHARGIC"], "evenlyDistributed": false,
    "distribution": { "HAPPY": 0, "EXCITED": 0, "PEACEFUL": 2, "ANXIOUS": 0, "LETHARGIC": 2, "ANGRY": 0, "SAD": 0 },
    "previousRecordDays": 3,
    "top": [
      { "moodType": "PEACEFUL", "days": 2, "lastDate": "2026-11-29" },
      { "moodType": "LETHARGIC", "days": 2, "lastDate": "2026-11-28" }
    ],
    "daily": [
      { "date": "2026-11-24", "moodType": "PEACEFUL" },
      { "date": "2026-11-26", "moodType": "LETHARGIC" },
      { "date": "2026-11-28", "moodType": "LETHARGIC" },
      { "date": "2026-11-29", "moodType": "PEACEFUL" }
    ],
    "feedback": [
      "지난 7일 동안 가장 많이 기록한 기분은 2일씩 기록된 평온, 무기력이에요.",
      "그 전 7일에는 슬픔이 가장 많았어요."
    ]
  }
}
```

**공통**

| **필드** | **설명** |
| --- | --- |
| `from` / `to` / `days` | 기간 `[오늘 − (days−1), 오늘]` |
| `recordDays` | 기간 안에 무엇이든(복약 체크·증상·수면·일기) 기록한 날 수 → 종합 세그먼트 데이터 부족 판단 |
| `hasEnoughData` (최상위·sleep·symptom·mood) | 그 영역 `recordDays ≥ 3` (D15). `false` 면 "아직 기록이 충분하지 않아요" 화면 |
| `*.feedback` | 하마씨의 리포트 문장 (규칙 기반, 최대 3문장 - writing 4-11). 데이터 부족이면 `[]` |
| `*.previousRecordDays` (medication·sleep·symptom·mood) | 이전 같은 길이 기간에 그 영역을 기록한 날 수 — 비교 문장·비교 표시의 3일 규칙용 (앱이 어림잡지 않게) |

**복약 (`medication`, 종합 카드)** — 집계 기준은 `/medication-doses`·`/medication-stats` 와 같은 회차 상태

| **필드** | **설명** |
| --- | --- |
| `activeNames` | 지금 복용 중인 약 이름 (활성 && 오늘이 복약 기간 안, 이름순). "외 n개" 는 앱이 표시 |
| `counted` / `taken` | "n번 중 m번" — `counted` = TAKEN·TAKEN_LATE·SKIPPED·MISSED, `taken` = TAKEN + TAKEN_LATE. 오늘 아직 시간이 안 된 회차 제외 |
| `takenLate` / `skipped` / `missed` | 늦게 먹음 / 안 먹음 / 기록 없는 지난 회차 |
| `rate` | `taken / counted` (%), `counted = 0` 이면 `0.0` |
| `previousRate` | 이전 같은 길이 기간의 이행률. 그 기간에 센 회차가 없으면 `null` |
| `recordDays` / `previousRecordDays` | 복약 기록(먹음·안 먹음)을 남긴 날 수 (이번 / 이전 기간) |
| `schedules` | 약별 이행 (센 회차가 있는 약만, 이름순). 복용을 끝낸 약도 끝내기 전 회차가 있으면 포함 |

**수면 (`sleep`)** — 기록 날짜 = 기상 시각의 04:00 기준 날짜

| **필드** | **설명** |
| --- | --- |
| `averageDurationMinutes` | 평균 수면 시간(분, 반올림) |
| `averageSleepTime` / `averageWakeTime` | 평균 취침·기상 시각. **자정 넘김 보정** (23:00 과 01:00 의 평균 = 00:00) |
| `evaluationCounts` | 평가별 일수 (`SHORT`·`GOOD`·`LONG` 모두 포함) |
| `longest` / `shortest` | 가장 길게·짧게 잔 날 (같으면 최근) — 접근성 요약 라벨용 |
| `previousAverageDurationMinutes` | 이전 기간 평균 (기록 없으면 `null`) |
| `records` | 기록한 날의 취침~기상 (날짜 오름차순, 기록 없는 날은 빠짐) — 일별 막대 그래프용 |

**증상 (`symptom`)** — 하루 점수 = 그날 기록한 심각도 합 (D5), 날짜는 기록 시각 04:00 기준

| **필드** | **설명** |
| --- | --- |
| `totalScore` / `averageScore` | 기간 점수 합 / **기록한 날의** 하루 점수 평균 (소수 첫째 자리, 기록 없으면 `null`) |
| `peak` | 하루 점수가 가장 높은 날 (같으면 최근) — "최고 점수" 라벨 |
| `rising` | `peak` 까지 하루 점수가 날마다 높아진 구간 (전날 점수 > 0, 2일 이상). 없으면 `null` |
| `mainCategory` | 가장 많이 기록된 증상 그룹 ("주로 ○○ 증상이 있어요"). 기록 횟수 → 점수 합 → 그룹 순서. 직접 입력 증상은 제외 |
| `categories` | 증상 그룹별 `{category, tabLabel, sectionTitle, count, totalScore, ratio}` (많은 순, `mainCategory` 와 같은 계산 = 첫 항목). `count` = 기록한 증상 항목 수(같은 날 같은 증상을 두 번 기록하면 2), `ratio` = 그룹 증상 전체 중 % (소수 첫째 자리, 합이 100.0 이 아닐 수 있음). 직접 입력 증상은 빠짐 |
| `previousAverageScore` | 이전 같은 길이 기간의 하루 점수 평균 (기록한 날 기준, 기록 없으면 `null`) |
| `top` | 자주 기록한 증상 최대 5개 (횟수 → 점수 합 → 최근 기록 → 이름 순). `count` = 기록한 횟수 |
| `daily` | **기간의 모든 날짜** (기록 없는 날 `score: 0`, `items: []`). `items` 는 그날 증상(같은 증상은 가장 높은 심각도 하나, 심각도 높은 순) — 점 탭 말풍선용 |

**마음 (`mood`)**

| **필드** | **설명** |
| --- | --- |
| `distribution` | 기분 7가지 모두의 일수 |
| `top` | 주요 기분 최대 3개 (일수 많은 순 → 같으면 최근 기록 우선) |
| `leaders` | 1위 기분 (동률이면 모두, 최근 기록 순) — 종합 카드 얼굴 표시용 |
| `evenlyDistributed` | 1위가 1일뿐이거나 4개 이상 동률이면 true — 이름 대신 '여러 기분이 고르게' 표시 (문장과 같은 판정) |
| `daily` | 기록한 날의 기분 (날짜 오름차순) — 요일 그리드용, 빈 날은 회색 점 |

**하마씨의 리포트 문장 규칙 (D15 규칙 기반, 서버 `ReportFeedbackRules`, 문구 정본 = ux/writing.md 4-11)**

사실 → 변화 → (있으면) 다음 행동 순서. 평가·훈계·원인 추정·진단 표현 없음, 정보는 해요체(시스템 목소리), 느낌표 없음. 비교 기간은 '그 전 N일'. 이름 뒤 조사(이에요/예요, 이고/고, 이/가, 과/와)는 받침에 맞춘다.

| **영역** | **1문장 (사실)** | **이어지는 문장** |
| --- | --- | --- |
| 복약 | 횟수 문장은 없음 — 종합 복약 카드에 "예정된 N번 중 M번 먹었어요" 숫자 줄이 이미 있다 (UX, QA R3R-002). 아래 하나만 (센 회차 0 이면 없음) | ① 그 전 기간과 먹은 비율 차이(반올림 전 값) ≥ 10%p → "그 전 7일(33.3%)보다 먹은 비율이 늘었어요/줄었어요." (차이 대신 그 전 값을 괄호로. 늘어난 쪽·줄어든 쪽 같은 기준 — 예전에는 반올림 탓에 +9.5 는 문장, −9.5 는 없음) ② 최근 7일 안에 기록 없는 회차 → "아직 기록이 없는 약은 7일 안이라면 홈 달력에서 날짜를 골라 기록할 수 있어요." |
| 수면 | 매일 기록 → "지난 7일 동안 하루 평균 7시간 10분 잤고, 대체로 오후 11시 46분에 잠들어 오전 6시 56분에 일어났어요." · 일부만 → "지난 7일 중 기록한 5일 동안 하루 평균 …" | 그 전 기간도 3일 이상 기록 → 평균 차이 ≥ 15분이면 "그 전 7일(7시간)보다 평균 1시간 짧게/길게 잤어요.", 15분 미만이면 "그 전 7일(6시간 50분)과 비슷하게 잤어요." |
| 증상 | 매일 기록 → "지난 7일 동안 하루 평균 증상 점수는 6점이에요." · 일부만 → "지난 7일 중 증상을 기록한 4일의 평균 점수는 2.8점이에요." | "가장 자주 기록한 증상은 두통이에요. 3번 기록했어요." (순위 = 횟수, 같으면 점수 합) + `rising` 있음 → "11월 27일부터 증상 점수가 계속 높아졌어요." (3일 이상 오르면 " 증상이 이어지면 의사나 약사와 상담해 보세요." 덧붙임) |
| 기분 | 1개 → "지난 7일 동안 가장 많이 기록한 기분은 무기력이에요. 4일 기록했어요." · 2개 동률(2일↑) → "지난 7일 동안 평온과 무기력이 2일씩 가장 많았어요." · 3개 동률(2일↑) → "… 평온·무기력·분노가 2일씩 가장 많았어요." · 4개↑ 동률 또는 1위가 1일 → "지난 7일 동안 여러 기분이 고르게 기록됐어요." | 그 전 기간도 3일 이상 && 그 전 최다 기분(1개)이 이번 최다에 없음 → "그 전 7일에는 슬픔이 가장 많았어요." |

- 숫자·시각 표기: 길이 "7시간 10분"(0분 생략). 문장 속 시각은 '밤 12시 10분'(0시대)·'새벽 2시 30분'(1~4시)·'오전 7시'·'오후 11시 20분'(0분이면 '시'까지) — 화면 표기 "오전/오후 h:mm" 과 다름. 날짜 "11월 27일"(올해가 아니면 연도), 점수 소수 첫째 자리(.0 생략).
- 리포트 하단 고지 "하마로그 리포트는 기록을 정리한 것으로, 진단이나 처방을 대신하지 않아요." 는 앱 고정 문구.

---

**하마씨 꾸미기 · 코인 · 미션 API (`/hama`)**

회원은 JWT 토큰으로 식별하므로 경로에 회원 ID 가 없습니다. 코인·미션·구매는 **서버가 판단**하고 앱은 표시와 요청만 합니다. 코인은 현금 가치가 없습니다.

| **기능** | **EndPoint** | **Method** | **비고** |
| --- | --- | --- | --- |
| 하마씨 화면 | `/hama` | `GET` | 잔액 · 착용 · 오늘의 미션 |
| 출석 | `/hama/attendance` | `POST` | 멱등, 앱 포그라운드 진입 때 호출 |
| 하마씨 화면 봄 | `/hama/seen` | `POST` | 204, 점 배지(`hasUnseenReward`) 끄기. 본문(선택) `{"upToLedgerId": 31}` = 연출한 마지막 보상 id 까지만 봤음 (그 뒤 보상은 다음 GET 에 남음). 봤음 표시는 앞으로만 움직인다 |
| 코인 내역 | `/hama/coins?cursor={id}&size={n}` | `GET` | 최신순, 커서 페이지 (기본 30, 최대 100) |
| 상점 아이템 | `/hama/items?slot={slot}` | `GET` | `slot` 생략 시 전체 |
| 착용 저장 | `/hama/avatar` | `PUT` | 보유 아이템만, 미보유 409 |
| 구매 (+ 착용) | `/hama/purchase` | `POST` | `Idempotency-Key` 헤더 필수 |

**미션 규칙 (매일, 04:00 에 바뀌는 논리적 날짜 기준)**

| **미션 코드** | **이름** | **코인** | **달성 조건 · 판정 시점** | **미완료 시 이동 (`target`)** |
| --- | --- | --- | --- | --- |
| `ATTENDANCE` | 출석 | 5 | `POST /hama/attendance` 그날 첫 호출 | `null` (자동 달성) |
| `DOSE_ALL_RECORDED` | 오늘 약 기록 | 10 | 오늘 예정된 회차가 **모두 기록**됨 — 먹었어요(`TAKEN`)·안 먹었어요(`SKIPPED`) 모두 기록으로 침. 기록하지 않은 등록 전 회차(`BEFORE_REGISTRATION`)는 기록할 회차로 치지 않음. `PUT /medication-doses/…` · `POST /medication-doses/batch` 에서 판정. 오늘 예정이 0 이면 미션이 목록에서 빠짐 | `HOME_DOSES` |
| `MOOD_RECORDED` | 기분 기록 | 5 | 오늘 날짜 마음 일기 생성 (`MOOD_ONLY` 포함). `POST /mood-diary` 에서 판정 | `MOOD_DIARY` |

- **자동 지급**: 조건을 채운 기록 요청이 저장될 때 같은 트랜잭션에서 지급하고, 그 응답의 `rewards` 에 담습니다 (없으면 `[]`). 앱은 이걸로 축하 토스트를 띄웁니다.
- **하루 1번**: 미션마다 하루 1번만 지급합니다. **오늘** 기간만 지급하며 지난 날짜를 소급 기록해도 지급하지 않습니다.
- **회수·재지급 없음**: 기록을 지워도 코인을 회수하지 않고, 같은 날 다시 채워도 다시 지급하지 않습니다.
- **하루 최대 20코인**: 정의 보상 합이 20을 넘으면 마지막 미션은 남은 만큼만 지급합니다 (`amount` 가 정의 보상보다 작을 수 있음).
- 보상(`reward`)·이름·노출은 서버의 미션 정의(`mission_definition`)에서 바꿉니다 (앱 배포 없이).

**보상 항목 (`rewards[]`, 모든 지급 응답 공통)**

| **필드** | **설명** |
| --- | --- |
| `missionCode` | `ATTENDANCE` / `DOSE_ALL_RECORDED` / `MOOD_RECORDED` |
| `title` | 미션 이름 (토스트 문구용) |
| `amount` | 이번에 지급한 코인 |
| `balanceAfter` | 지급 후 잔액 |

**하마씨 화면 응답** (`GET /hama`)

```json
{
  "today": "2026-11-29",
  "balance": 45,
  "earnedToday": 15,
  "dailyCap": 20,
  "hasUnseenReward": true,
  "unseenRewards": [
    { "id": 29, "amount": 5, "type": "MISSION", "title": "출석", "balanceAfter": 35, "createdAt": "2026-11-29T08:10:00", "date": "2026-11-29" }
  ],
  "avatar": {
    "CLOTHES": { "itemId": 16, "code": "clothes_raincoat", "name": "노란 우비", "assetKey": "clothes/clothes-raincoat.svg" },
    "ACCESSORY": { "itemId": 7, "code": "acc_sprout", "name": "새싹", "assetKey": "accessory/acc-sprout.svg" },
    "FACE": { "itemId": 2, "code": "face_smile", "name": "웃는 얼굴", "assetKey": "face/face-smile.svg" },
    "BACKGROUND": { "itemId": 19, "code": "bg_sky", "name": "하늘", "assetKey": "background/bg-sky.svg" }
  },
  "missions": [
    { "code": "ATTENDANCE", "title": "출석", "reward": 5, "status": "DONE", "target": null },
    { "code": "DOSE_ALL_RECORDED", "title": "오늘 약 기록", "reward": 10, "status": "DONE", "target": "HOME_DOSES" },
    { "code": "MOOD_RECORDED", "title": "기분 기록", "reward": 5, "status": "TODO", "target": "MOOD_DIARY" }
  ]
}
```

| **필드** | **설명** |
| --- | --- |
| `today` | 미션 기준 날짜 (새벽 04:00 전이면 전날) |
| `earnedToday` / `dailyCap` | 오늘 받은 코인 / 하루 최대 코인 |
| `hasUnseenReward` | 마지막 `POST /hama/seen` 이후 지급된 미션 보상이 있으면 `true` (홈 하마씨 아이콘 점 배지) |
| `unseenRewards` | 그 보상들 (오래된 순, 최대 20개, 코인 내역 한 줄과 같은 모양) — 보상 '+n' 연출용. 하마씨 화면을 **한 번도 본 적 없으면**(`POST /hama/seen` 기록 없음) 오늘(04:00 기준) 지급된 보상만 (예전에는 가장 오래된 20개라 몇 달 전 보상이 한꺼번에 연출됐다). 연출한 뒤 마지막 `id` 를 `POST /hama/seen` 의 `upToLedgerId` 로 보내면, 앱을 다시 켜도 본 보상이 다시 나오지 않고 그 사이 새 보상은 남는다 |
| `avatar` | 슬롯 → 착용 아이템. 4개 슬롯(`CLOTHES`·`ACCESSORY`·`FACE`·`BACKGROUND`) 항상 포함, 처음엔 슬롯별 기본 아이템. 그림은 `code`/`assetKey` 로 앱 번들에서 찾습니다 |
| `missions[].status` | `TODO` 미완료 / `DONE` 오늘 달성 |
| `missions[].target` | 미완료 미션을 눌렀을 때 이동할 화면 키 (`null` = 이동 없음) |

**출석 응답** (`POST /hama/attendance`, 항상 200)

```json
{
  "awarded": true,
  "reward": 5,
  "balance": 50,
  "rewards": [
    { "missionCode": "ATTENDANCE", "title": "출석", "amount": 5, "balanceAfter": 50 }
  ]
}
```

이미 출석한 날 다시 호출하면 `{"awarded": false, "reward": 0, "balance": 50, "rewards": []}`.

**코인 내역 응답** (`GET /hama/coins?size=30`, 다음 페이지는 `?cursor={nextCursor}`)

```json
{
  "balance": 25,
  "items": [
    { "id": 31, "amount": -20, "type": "PURCHASE", "title": "잠옷 세트 구매", "balanceAfter": 25, "createdAt": "2026-11-29T21:40:00", "date": "2026-11-29" },
    { "id": 30, "amount": 10, "type": "MISSION", "title": "오늘 약 기록", "balanceAfter": 45, "createdAt": "2026-11-29T21:00:00", "date": "2026-11-29" },
    { "id": 29, "amount": 5, "type": "MISSION", "title": "출석", "balanceAfter": 35, "createdAt": "2026-11-29T08:10:00", "date": "2026-11-29" }
  ],
  "nextCursor": 29,
  "hasNext": true
}
```

- `type`: `MISSION`(+ 적립) · `PURCHASE`(− 사용) · `ADJUST`(운영 조정). 날짜별 묶음은 앱에서 `createdAt` 으로 합니다.
- 구매 문구: 1개면 `"잠옷 세트 구매"`, 여러 개면 `"잠옷 세트 외 1개 구매"`.
- 마지막 페이지는 `"nextCursor": null, "hasNext": false`.
- `date` = 04:00 기준 하루 (`createdAt` 이 새벽 3시면 전날) — 내역을 날짜로 묶을 때 앱이 다시 계산하지 않게.

**상점 아이템 응답** (`GET /hama/items?slot=CLOTHES`)

```json
[
  {
    "itemId": 13, "code": "clothes_tshirt", "name": "기본 티셔츠", "slot": "CLOTHES", "slotName": "옷",
    "price": 0, "assetKey": "clothes/clothes-tshirt.svg", "isDefault": true, "sortOrder": 0,
    "owned": true, "equipped": false
  },
  {
    "itemId": 14, "code": "clothes_pajama", "name": "잠옷 세트", "slot": "CLOTHES", "slotName": "옷",
    "price": 20, "assetKey": "clothes/clothes-pajama.svg", "isDefault": false, "sortOrder": 1,
    "owned": false, "equipped": false
  }
]
```

- 정렬: 슬롯(옷 → 액세서리 → 얼굴 → 배경) → `sortOrder`. `slot` 값은 `CLOTHES`·`ACCESSORY`·`FACE`·`BACKGROUND` (그 밖은 400).
- 카탈로그 v1: 슬롯마다 기본 1개(0코인, 모든 회원이 처음부터 보유) + 유료 5개. 가격 얼굴 10 · 액세서리 15 · 옷 20 · 배경 30. `code` 는 바뀌지 않는 키입니다 (원본: hamalog-app `design/assets/hama-items/items.json`).
- `itemId` 는 서버(DB)마다 다를 수 있으니 앱은 `code` 로 그림을 찾고, 요청에는 응답의 `itemId` 를 씁니다.

**착용 저장 요청** (`PUT /hama/avatar`) — 보낸 슬롯만 바뀌고 나머지는 그대로

```json
{ "equip": { "CLOTHES": 14, "FACE": 1 } }
```

**착용 저장 응답** (200)

```json
{
  "avatar": {
    "CLOTHES": { "itemId": 14, "code": "clothes_pajama", "name": "잠옷 세트", "assetKey": "clothes/clothes-pajama.svg" },
    "ACCESSORY": { "itemId": 7, "code": "acc_sprout", "name": "새싹", "assetKey": "accessory/acc-sprout.svg" },
    "FACE": { "itemId": 1, "code": "face_basic", "name": "기본 얼굴", "assetKey": "face/face-basic.svg" },
    "BACKGROUND": { "itemId": 19, "code": "bg_sky", "name": "하늘", "assetKey": "background/bg-sky.svg" }
  }
}
```

- 보유하지 않은 아이템 → 409 `ITEM_NOT_OWNED`, 다른 슬롯의 아이템 → 400 `ITEM_SLOT_MISMATCH`, 없는 아이템 → 404 `AVATAR_ITEM_NOT_FOUND`. 기본 아이템으로 되돌리기("없음")는 기본 아이템 ID 를 보냅니다.

**구매 요청** (`POST /hama/purchase`)

헤더: `Idempotency-Key: 8f14e45f-ceea-467f-a0e6-1c2d3e4f5a6b` (구매 시도마다 새 UUID, 재시도에는 같은 값. 1~100자 영문·숫자·`-`·`_`·`.`·`:`, **대소문자 구분** — `Key-A` 와 `key-a` 는 다른 키. 예전 MySQL 은 같은 키로 봤다, V36)

```json
{
  "itemIds": [14, 8],
  "equip": { "CLOTHES": 14, "ACCESSORY": 8 }
}
```

- `itemIds` (필수, 최대 50): 살 아이템. 이미 보유한 아이템은 결제하지 않고 무시합니다.
- `equip` (선택): 구매와 함께 착용할 슬롯 → 아이템 ID (이번에 산 아이템 포함 보유 아이템만).
- 차감 · 지급 · 착용을 한 번에 처리하며 하나라도 실패하면 모두 취소됩니다.

**구매 응답** (200)

```json
{
  "purchasedItemIds": [14, 8],
  "totalPrice": 35,
  "balance": 10,
  "avatar": {
    "CLOTHES": { "itemId": 14, "code": "clothes_pajama", "name": "잠옷 세트", "assetKey": "clothes/clothes-pajama.svg" },
    "ACCESSORY": { "itemId": 8, "code": "acc_ribbon", "name": "리본", "assetKey": "accessory/acc-ribbon.svg" },
    "FACE": { "itemId": 1, "code": "face_basic", "name": "기본 얼굴", "assetKey": "face/face-basic.svg" },
    "BACKGROUND": { "itemId": 19, "code": "bg_sky", "name": "하늘", "assetKey": "background/bg-sky.svg" }
  }
}
```

- **같은 `Idempotency-Key` 로 다시 보내면** 결제하지 않고 첫 결과(`purchasedItemIds`·`totalPrice`·결제 직후 `balance`)를 그대로 돌려줍니다. `avatar` 는 현재 착용 상태입니다. 두 번 눌러도 1번만 차감됩니다.
- 모두 이미 보유한 아이템이면 `purchasedItemIds: []`, `totalPrice: 0` (착용만 적용).

**코인 부족 응답** (409 `INSUFFICIENT_COINS`) — 아무것도 저장하지 않으며, 앱은 `details.shortfall` 로 "코인이 15개 부족해요" 를 띄웁니다.

```json
{
  "code": "INSUFFICIENT_COINS",
  "message": "코인이 부족합니다.",
  "path": "/hama/purchase",
  "violations": null,
  "details": { "shortfall": 15, "balance": 15, "required": 30 },
  "timestamp": "2026-11-29T21:40:00.123",
  "traceId": "550e8400-e29b-41d4-a716-446655440000"
}
```

**동시 요청**: 같은 회원의 코인 요청(미션 지급·구매·착용)은 서버에서 한 줄로 처리됩니다. 동시에 여러 구매가 와도 잔액이 음수가 되지 않고, 같은 미션·같은 멱등 키는 한 번만 반영됩니다.

---

**데이터 내보내기 API (`/export`)**

| **기능** | **EndPoint** | **Method** | **비고** |
| --- | --- | --- | --- |
| 내 데이터 내보내기 | `/export/my-data` | `GET` | JSON 객체 |
| JSON 파일 다운로드 | `/export/my-data/download` | `GET` | 파일 첨부 |
| 복약 기록 CSV | `/export/medication-records` | `GET` | 의사 상담용 |

**내려받기 파일 이름** (G-I7 — 영문, 회원 번호 등 개인정보 없음)

| 요청 | `Content-Disposition` |
| --- | --- |
| `GET /export/my-data/download` | `attachment; filename="hamalog-all-records_2026-11-29.json"` (오늘 날짜, Asia/Seoul 04:00 기준 — 새벽 1시면 전날) |
| `GET /export/medication-records?startDate=2026-09-01&endDate=2026-11-29` | `attachment; filename="hamalog-medication-records_2026-09-01_2026-11-29.csv"` (기간 생략 시 끝 = 오늘(04:00 기준), 시작 = 그 3개월 전. 기간은 양 끝 포함 **최대 366일** — 넘거나 시작 > 끝이면 `400 INVALID_QUERY_RANGE`, 예전에는 무제한) |

- 파일은 인증 헤더를 붙여 받아 기기에 저장한 뒤 공유 시트로 연다 (브라우저 URL 로 열지 않음).

<a id="export-streaming"></a>
**스트리밍 응답 · 동시 실행 제한** (2026-12-01)

세 경로 모두 본문을 만들면서 바로 보낸다 (서버가 전체를 메모리에 올리지 않음 — 큰 기록도 서버 메모리가 거의 늘지 않는다).
**본문 내용·필드 순서·헤더(`Content-Type`·`Content-Disposition`)·CSV BOM 은 예전과 바이트까지 같다.** 달라진 점:

| 항목 | 내용 | 앱 |
| --- | --- | --- |
| `Content-Length` | **없다** (`Transfer-Encoding: chunked`). 상태·헤더가 먼저 오고 본문이 이어서 온다. 진행률을 길이로 계산하지 않는다 | 본문을 끝까지 읽어(`text()`) 쓰면 그대로 |
| 같은 회원 동시 내보내기 | 회원당 **1개**. 진행 중에 또 요청하면 `429 EXPORT_IN_PROGRESS` + `Retry-After: 5` (JSON·CSV 공통) | 실패 다이얼로그 [다시 시도] — 자동 재시도 루프 금지 |
| 서버 전체 동시 내보내기 | 서버 전체 **3개**까지 (설정 `hamalog.export.max-concurrent`). 넘으면 `503 SERVICE_UNAVAILABLE` + `Retry-After: 10` | 위와 같음 (로그아웃하지 않는다) |
| 본문 도중 서버 실패 | 상태 `200` 이 이미 나갔으므로 **연결을 끊는다** (chunked 마지막 조각 없음 → 클라이언트는 본문 읽기 실패). 받다 만 파일이 완성본처럼 오지 않는다 | `res.text()` 가 실패하면 **네트워크 오류로 처리** (빈 문자열·성공으로 바꾸지 않는다, 파일을 저장하지 않음) |
| 헤더를 보내기 전 서버 실패 | 회원·동의·스케줄·그룹(작은 앞부분)은 헤더를 보내기 전에 읽으므로, 여기서 나는 DB 장애 등은 표준 에러 JSON (`500 INTERNAL_ERROR` 등, 파일 헤더 없음) | 기존 에러 처리 |
| 시간 제한 | 요청 하나 2분 (보통 몇 초). 넘으면 보내기 전이면 `503`, 보내는 중이면 연결을 끊는다 | 앱 시간 제한 60초면 충분 |

- 클라이언트가 받다가 끊어도(앱 종료·화면 이동) 서버는 바로 그 내보내기를 멈추고 자리를 돌려준다 → 곧바로 다시 요청할 수 있다.
- `400 INVALID_QUERY_RANGE`·`404 MEMBER_NOT_FOUND`·`429`·`503` 은 헤더를 보내기 전에 정해지므로 항상 표준 에러 JSON 이다.

**내보내기 응답** (`GET /export/my-data`, `GET /export/my-data/download` 파일 내용 - 형식 `2.0`, 2026-11 변경)

개인정보 이동권용 **전체** 데이터입니다. 예전(1.0)에는 마음 일기 최근 1년·증상 최근 1000건만 담고 수면·직접 입력 증상·동의·그룹·회차 상태가 빠져 있었습니다.
기간·건수 제한 없이 모두 담고, 목록은 오래된 것부터입니다. 예전 필드는 그대로 두고 필드를 더했습니다.

```json
{
  "meta": { "exportedAt": "2026-11-29T12:00:00", "format": "JSON", "version": "2.0" },
  "member": { "memberId": 1, "loginId": "me@hamalog.com", "accountType": "EMAIL", "name": "홍길동", "nickName": "길동이",
              "phoneNumber": "01012345678", "birth": "1990-01-01", "email": null, "createdAt": "2026-11-01T10:00:00" },
  "consent": { "termsVersion": "v2", "termsAgreedAt": "…", "ageOver14AgreedAt": "…", "termsOfServiceAgreedAt": "…",
               "privacyPolicyAgreedAt": "…", "sensitiveInfoAgreedAt": "…", "nightNotificationAgreedAt": null,
               "marketingAgreedAt": null, "marketingThirdPartyAgreedAt": null },
  "notificationSettings": { "doseAlarmEnabled": true, "…": "알림 설정 응답과 같음" },
  "medicationSchedules": [
    { "scheduleId": 101, "name": "혈압약", "hospitalName": null, "prescriptionDate": null, "memo": null,
      "startOfAd": "2026-11-20", "prescriptionDays": 30, "perDay": 2, "alarmType": "SOUND",
      "isActive": true, "finishedAt": null, "createdAt": "2026-11-20T09:00:00", "hasImage": true, "groupId": 3,
      "times": [ { "timeId": 2, "takeTime": "09:00:00", "effectiveFrom": null, "deletedAt": null, "createdAt": "…" } ] }
  ],
  "medicationGroups": [ { "groupId": 3, "name": "병원 처방약", "description": null, "color": "BLUE", "createdAt": "…", "scheduleIds": [101] } ],
  "medicationRecords": [
    { "recordId": 503, "scheduleId": 101, "medicationName": "혈압약", "timeId": 2, "scheduledDate": "2026-11-28",
      "plannedAt": "2026-11-28T09:00:00", "status": "SKIPPED", "isTakeMedication": false, "realTakeTime": null }
  ],
  "moodDiaries": [ { "diaryId": 7, "diaryDate": "2025-10-01", "moodType": "SAD", "diaryType": "FREE_FORM", "content": "…",
                     "templateAnswer1": null, "templateAnswer2": null, "templateAnswer3": null, "templateAnswer4": null,
                     "freeContent": "…", "createdAt": "…" } ],
  "sideEffectRecords": [ { "recordId": 9, "createdAt": "…", "sideEffects": ["두통(심각도: 2)"], "linkedScheduleId": 101,
                           "items": [ { "sideEffectId": 9, "name": "두통", "category": "PHYSICAL", "custom": false, "degree": 2 } ] } ],
  "customSideEffects": [ { "sideEffectId": 41, "name": "손톱 깨짐", "createdAt": "…" } ],
  "sleepRecords": [ { "recordId": 5, "recordDate": "2026-11-29", "sleepAt": "2026-11-28T23:40:00", "wakeAt": "2026-11-29T07:30:00",
                      "durationMinutes": 470, "refreshed": true } ]
}
```

- `medicationSchedules[].times` 에는 삭제·변경된 복용 시각도 있습니다 (`deletedAt`). 지난 기록의 `timeId` 가 가리킵니다.
- `medicationRecords[].status`: `TAKEN`·`TAKEN_LATE`·`SKIPPED` (회차 날짜를 모르는 아주 예전 기록은 `null`). 기록 없는 회차(놓침)는 JSON 에 넣지 않고 CSV 에 있습니다.
- `consent`·`notificationSettings` 는 없으면 `null`. 하마씨(코인·아이템)는 넣지 않습니다.

**진료용 복약 CSV** (`GET /export/medication-records?startDate=&endDate=`, UTF-8 BOM, 2026-11 변경)

```
날짜,예정 시각,약 이름,상태,복용 시각
2026-11-27,09:00,혈압약,놓침,
2026-11-27,01:00,수면제,복용,2026-11-28 01:10:00
2026-11-28,09:00,혈압약,안 먹음,
```

- 한 줄 = 기간 안의 **회차** 하나. `날짜` 는 회차 날짜(04:00 기준 - 새벽 1시 회차는 전날), 날짜·예정 시각 순.
- `상태`: `복용`·`늦게 복용`(예정 + 2시간 뒤)·`안 먹음`·`놓침`·`기록 전`(오늘 예정 시각 ~ 2시간). 아직 오지 않은 회차와 기록하지 않은 등록 전 회차는 넣지 않습니다.
- 예전에는 실제 복용 시각의 날짜로 걸러 새벽 회차가 다른 날로 가고, `안 먹음` 기록이 빠지고, 순서가 없었습니다. 머리글도 `날짜,약 이름,복용 여부,복용 시간` 에서 바뀌었습니다.
- 시작일이 종료일보다 늦으면 `400 INVALID_QUERY_RANGE`.
- 본문 첫 3바이트는 UTF-8 BOM(`EF BB BF`). 스트리밍이라 `Content-Length` 가 없다 ([위](#export-streaming)).

---

**알림 설정 API (`/notification`)**

알림은 앱이 **기기 로컬 알림(expo-notifications)** 으로 예약·발송한다. 서버는 푸시를 보내지 않고, 회원의 여러 기기가 같은 설정을 쓰도록 **설정 값만 저장**한다 (hamalog-app ux/decisions.md D3·D40, gaps.md G17).

- 복용 시간 알림의 시각은 복약 스케줄의 복용 시간(`/medication-schedule/{id}/times`)을 그대로 쓴다. 여기엔 전체 켜기·끄기만 있다.
- 항목 사이 의존(복용 시간 알림을 끄면 리마인드·약 이름 토글 비활성)은 앱이 처리한다. 서버는 각 값을 그대로 저장한다 (끈 쪽 값도 유지).
- 야간(21시 이후) 알림 수신 동의는 알림 설정이 아니라 약관 동의(`GET /member/profile` 의 `optionalConsents.nightNotification`, `PUT /member/consents`)에 있다. 서버는 기록만 하고 시각을 막지 않는다.
- FCM 토큰·기기 API(`/notification/token`, `/notification/devices`)는 제거됨 → 404.

| **기능** | **EndPoint** | **Method** | **비고** |
| --- | --- | --- | --- |
| 알림 설정 조회 | `/notification/settings` | `GET` | 없으면 기본값으로 만들어 저장 후 반환. 처음 조회가 동시에 여러 번 와도 모두 200 (예전에는 한쪽이 409) |
| 알림 설정 수정 | `/notification/settings` | `PUT` | 바꿀 항목만 전송 (생략·null = 그대로) |

**알림 설정 항목**

| **필드** | **타입** | **기본값** | **의미 (화면: 마이 > 알림 설정)** |
| --- | --- | --- | --- |
| `doseAlarmEnabled` | boolean | `true` | 복용 시간 알림 전체 켜기·끄기. 끄면 앱이 복용 시간 알림·리마인드를 모두 취소 |
| `medicationReminderEnabled` | boolean | `true` | 리마인드: 복용 시간에 기록하지 않으면 30분 뒤 한 번 더 알림 |
| `showMedicationName` | boolean | `false` | 알림(잠금화면 포함)에 약 이름 보이기. 끄면 시각과 약 개수만 |
| `diaryReminderEnabled` / `diaryReminderTime` | boolean / time | `false` / `21:00:00` | 일기 작성 알림 |
| `symptomReminderEnabled` / `symptomReminderTime` | boolean / time | `false` / `20:00:00` | 증상 기록 알림 |
| `sleepReminderEnabled` / `sleepReminderTime` | boolean / time | `false` / `09:00:00` | 수면 시간 기록 알림 |

- 시각: 응답은 `"HH:mm:ss"`, 요청은 `"HH:mm"` 또는 `"HH:mm:ss"`. 형식이 틀리면 400. 기록 알림 시각은 꺼져 있어도 항상 값이 있다(다시 켤 때 이전 시각으로 피커를 연다).
- 두 기기에서 동시에 수정하면 한쪽이 409 `OPTIMISTIC_LOCK_FAILED` → 다시 조회 후 재시도.

**알림 설정 응답** (`GET`·`PUT` 공통)

```json
{
  "notificationSettingsId": 1,
  "memberId": 1,
  "doseAlarmEnabled": true,
  "medicationReminderEnabled": true,
  "showMedicationName": false,
  "diaryReminderEnabled": false,
  "diaryReminderTime": "21:00:00",
  "symptomReminderEnabled": false,
  "symptomReminderTime": "20:00:00",
  "sleepReminderEnabled": false,
  "sleepReminderTime": "09:00:00",
  "createdAt": "2026-11-29T10:00:00",
  "updatedAt": null
}
```

**알림 설정 수정 요청** — 예: 증상 기록 알림을 켜면서 시각 지정 (시간 피커 [확인] 한 번)

```json
{
  "symptomReminderEnabled": true,
  "symptomReminderTime": "19:30"
}
```

예: 복용 시간 알림 전체 끄기 (리마인드·약 이름 값은 그대로 남음)

```json
{
  "doseAlarmEnabled": false
}
```

---

<a id="dev-clock"></a>
**⚠️ 로컬 개발 전용 — 서버 시각 옮기기 (`/dev/clock`)**

> **앱 API 가 아닙니다.** `local` 프로필(`scripts/dev-up.sh`, `local,local-mysql` 포함)로 띄운 서버에만 있고,
> 운영·dev·테스트 서버에는 없습니다 (로그인해도 `404 RESOURCE_NOT_FOUND`). OpenAPI(Swagger·`docs/openapi.json`)에도 나오지 않습니다.
> 앱 코드에서 부르지 마세요 — QA 가 날짜 경계를 확인할 때 curl 로만 씁니다.

04:00 논리적 하루 경계, 자정, 화면을 열어 둔 채 날짜 넘김, 7일 소급 기록 한도, 등록 전 회차, 연속 기록, 미션 하루 한도,
리포트 기간, 탈퇴 예정일 같은 **업무 시각**을 실제 시각을 기다리지 않고 확인할 수 있게 서버의 앱 시계를 옮깁니다.

| **기능** | **EndPoint** | **Method** | **비고** |
| --- | --- | --- | --- |
| 지금 앱 시각 | `/dev/clock` | `GET` | |
| 앱 시계 옮기기 | `/dev/clock` | `PUT` | `offsetSeconds` 또는 `at` 중 하나. 옮긴 뒤에도 흐름 (`fixed: true` 면 멈춤) |
| 실제 시각으로 | `/dev/clock` | `DELETE` | 200 + 현재 상태 |

- **로그인한 회원이면 누구나** 쓸 수 있습니다 (`Authorization: Bearer`, 없으면 401 — 같은 망의 다른 기기가 마음대로 못 바꾸게).
- 서버 **전체**의 시계가 바뀝니다 (같은 로컬 서버를 쓰는 모든 기기·계정). 바꿀 때마다 서버 로그에 `WARN [DEV_CLOCK]` 이 남습니다.
- 메모리에만 있어 **서버를 다시 띄우면 실제 시각**으로 돌아갑니다. 끝나면 `DELETE` 로 되돌려 두세요.
- **옮겨지는 것 (업무 시각)**: 오늘·논리적 날짜(04:00 기준), 회차 상태(UPCOMING/DUE/MISSED), 기록·등록·동의·탈퇴 접수 시각,
  탈퇴 예정일 비교, 미션·코인, 리포트·통계 기간, 내보내기 생성 시각, 저장 때 찍는 `createdAt`·`updatedAt`, 생년월일 `@Past` 검증.
- **옮겨지지 않는 것 (인프라, 실제 시각)**: JWT 발급·만료, refresh token·세션 만료, CSRF·복구 토큰 만료, 로그인 잠금·요청 제한,
  토큰 차단 목록, 로그인 기록(보관 기간), 요청 로그·에러 응답의 `timestamp`. → 시계를 하루 옮겨도 로그인이 풀리지 않습니다.
- 매일 도는 작업(03:00 탈퇴 회원 삭제 등)은 **실제 시각에** 돌고, 돌 때 '예정일이 지났는지'만 앱 시각으로 봅니다.
- 앱이 이미 받은 응답·들고 있는 날짜는 바뀌지 않습니다. 옮긴 뒤 앱에서 다시 조회하세요.

**`PUT /dev/clock` 요청**

| **필드** | **타입** | **설명** |
| --- | --- | --- |
| `offsetSeconds` | number | 실제 시각에서 옮길 초 (음수 = 과거, 최대 ±10년). 예: `86400` = 하루 뒤 |
| `at` | string | 옮길 벽시계 시각 (서비스 시간대 Asia/Seoul, `yyyy-MM-ddTHH:mm:ss`, 2000~2100년) |
| `fixed` | boolean | 선택. `true` 면 그 시각에서 **멈춤** (기본 `false`: 옮긴 시각부터 계속 흐름) |

`offsetSeconds` 와 `at` 을 둘 다 보내거나 둘 다 빼면 `400 INVALID_INPUT`.

**응답 (`GET`·`PUT`·`DELETE` 공통)**

```json
{
  "now": "2026-12-01T03:59:30",
  "logicalDate": "2026-11-30",
  "offsetSeconds": 86400,
  "fixed": false
}
```

| **필드** | **설명** |
| --- | --- |
| `now` | 앱(업무) 기준 현재 시각 (초 단위) |
| `logicalDate` | `now` 의 논리적 날짜 (04:00 전이면 전날) |
| `offsetSeconds` | 실제 시각과의 차이 (초, `0` = 실제 시각). 멈춘 시계는 시간이 지날수록 줄어듦 |
| `fixed` | 멈춘 시계인지 |

**curl 예시 (QA)**

```bash
# 로그인 (scripts/seed-local.py 의 데모 계정)
TOKEN=$(curl -s -X POST http://localhost:8080/auth/login -H 'Content-Type: application/json' \
  -d '{"loginId":"demo@hamalog.local","password":"<scripts/seed-local.py 의 DEMO_PASSWORD>"}' \
  | python3 -c 'import sys,json; print(json.load(sys.stdin)["access_token"])')

# 지금 앱 시각
curl -s http://localhost:8080/dev/clock -H "Authorization: Bearer $TOKEN"

# 04:00 경계: 03:59:30 으로 옮김 → 30초 뒤 논리적 날짜가 바뀜 (홈을 열어 둔 채 확인)
curl -s -X PUT http://localhost:8080/dev/clock -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' -d '{"at":"2026-12-01T03:59:30"}'

# 자정 직전에서 멈춤
curl -s -X PUT http://localhost:8080/dev/clock -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' -d '{"at":"2026-11-30T23:59:59","fixed":true}'

# 8일 뒤 (7일 소급 한도 밖이 된 회차 확인)
curl -s -X PUT http://localhost:8080/dev/clock -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' -d '{"offsetSeconds":691200}'

# 실제 시각으로 되돌리기
curl -s -X DELETE http://localhost:8080/dev/clock -H "Authorization: Bearer $TOKEN"
```

---

**에러 코드 목록**

**인증 관련**

| **에러 코드** | **메시지** | **HTTP** |
| --- | --- | --- |
| `UNAUTHORIZED` | 인증이 필요합니다. | 401 |
| `FORBIDDEN` | 접근 권한이 없습니다. | 403 |
| `INVALID_TOKEN` | 유효하지 않은 토큰입니다. (만료·위조, **종료된 세션**의 access token 포함) | 401 |
| `TOKEN_EXPIRED` | 토큰이 만료되었습니다. | 401 |
| `INVALID_REFRESH_TOKEN` | 유효하지 않은 Refresh Token입니다. (없는 토큰) | 401 |
| `REFRESH_TOKEN_EXPIRED` | Refresh Token이 만료되었습니다. | 401 |
| `REFRESH_TOKEN_REVOKED` | 폐기된 Refresh Token입니다. (이미 갱신에 쓴 토큰·동시 갱신에서 진 요청·종료된 세션·10초 유예 안 다른 클라이언트의 재사용) | 401 |
| `REFRESH_TOKEN_MISSING` | 로그인 정보가 없습니다. 다시 로그인해 주세요. (웹 앱 `POST /auth/refresh` 에 `hamalog_refresh` 쿠키도 본문 토큰도 없음 — 첫 방문·로그아웃 뒤·`credentials: 'include'` 누락) | 401 |
| `REFRESH_COOKIE_REJECTED` | 허용되지 않은 요청입니다. (`hamalog_refresh` 쿠키로 온 갱신·로그아웃에 `X-Client: hamalog-app/… (Web)` 이 없거나 `Origin` 이 허용 출처가 아님) | 403 |
| `SESSION_NOT_FOUND` | 로그인 세션을 찾을 수 없습니다. (없는 세션·다른 회원의 세션) | 404 |
| `ACCOUNT_DELETION_SCHEDULED` | 탈퇴를 신청한 계정이에요. 탈퇴를 취소하면 다시 이용할 수 있어요. (`details.deletionDueAt`, 로그인 응답에만 `details.restoreToken`·`restoreTokenExpiresIn`) | 403 |
| `RESTORE_TOKEN_INVALID` | 탈퇴 취소 시간이 지났어요. 다시 로그인해 주세요. (만료·재사용·위조된 복구 토큰) | 401 |
| `LOGIN_TEMPORARILY_LOCKED` | 로그인 시도가 너무 많아요. 잠시 후 다시 시도해 주세요. (`details.retryAfterMinutes`, `Retry-After`) | 429 |
| `PASSWORD_CHANGE_TEMPORARILY_LOCKED` | 현재 비밀번호를 너무 많이 틀렸어요. 잠시 후 다시 로그인해 주세요. (`PUT /member/password` 15분 5회, `details.retryAfterMinutes`, `Retry-After`. 잠그는 응답에서 그 세션도 끝남) | 429 |
| `TOO_MANY_REQUESTS` | 요청이 너무 많아요. 잠시 후 다시 시도해 주세요. (레이트 리밋, `Retry-After`) | 429 |
| `SERVICE_UNAVAILABLE` | 일시적으로 요청을 처리할 수 없어요. 잠시 후 다시 시도해 주세요. (인증 확인 중 DB·Redis 장애, 동시 내보내기 한도 `/export/**`, `Retry-After`) | 503 |
| `INVALID_REQUEST_PATH` | 요청 경로가 올바르지 않습니다. (인코딩된 `/`·`.`·`%` 등) | 400 |

**회원 관련**

| **에러 코드** | **메시지** | **HTTP** |
| --- | --- | --- |
| `MEMBER_NOT_FOUND` | 회원을 찾을 수 없습니다. | 404 |
| `DUPLICATE_MEMBER` | 이미 존재하는 회원입니다. | 409 |
| `RESERVED_EMAIL_DOMAIN` | 사용할 수 없는 이메일 주소입니다. (소셜 로그인 내부 주소 `…@oauth2.internal` 로 가입·확인) | 400 |
| `INVALID_CURRENT_PASSWORD` | 현재 비밀번호가 일치하지 않습니다. | 400 |
| `PASSWORD_CONFIRM_MISMATCH` | 새 비밀번호와 확인 비밀번호가 일치하지 않습니다. | 400 |
| `SAME_AS_CURRENT_PASSWORD` | 새 비밀번호는 현재 비밀번호와 달라야 합니다. | 400 |
| `NO_PROFILE_UPDATE_DATA` | 수정할 프로필 정보가 없습니다. (`PUT /member/profile` 에 바꿀 필드가 하나도 없음) | 400 |
| `TERMS_REQUIRED_NOT_AGREED` | 필수 약관에 모두 동의해 주세요. (`required` 객체 없이 서버 검증을 거치지 않은 호출만 — 앱 요청의 항목 누락·false 는 `INVALID_INPUT` + `violations`) | 400 |
| `TERMS_VERSION_MISMATCH` | 약관이 개정되었습니다. 최신 약관을 확인해 주세요. | 400 |
| `TERMS_NOT_AGREED` | 필수 약관에 동의한 뒤 변경할 수 있습니다. | 409 |
| `NO_CONSENT_UPDATE_DATA` | 변경할 동의 항목이 없습니다. | 400 |
| `TERMS_CONSENT_REQUIRED` | 약관에 동의한 뒤 건강 기록을 저장할 수 있어요. (약관 미동의 회원의 건강 기록 POST·PUT·PATCH) | 403 |

**소셜 로그인 관련** (2026-12: `KAKAO_*`·`APPLE_*` 코드는 로그인 제거와 함께 없어졌다)

| **에러 코드** | **메시지** | **HTTP** |
| --- | --- | --- |
| `GOOGLE_TOKEN_INVALID` | Google 로그인 정보가 유효하지 않습니다. 다시 로그인해 주세요. (ID 토큰 서명·iss·aud·exp·iat·email_verified 검증 실패) | 401 |
| `GOOGLE_API_ERROR` | Google 서버와 통신하지 못했습니다. 잠시 후 다시 시도해 주세요. (Google 공개키 조회 실패) | 502 |
| `GOOGLE_LOGIN_NOT_CONFIGURED` | Google 로그인 설정이 완료되지 않았습니다. (서버에 `GOOGLE_CLIENT_IDS` 없음) | 503 |
| `SOCIAL_ACCOUNT_CONFLICT` | 이 소셜 계정으로는 로그인할 수 없어요. 고객센터에 문의해 주세요. (같은 내부 ID 의 비밀번호 계정·다른 종류 계정을 이어받지 않음) | 409 |
| `EXTERNAL_API_TIMEOUT` | 외부 API 응답 시간이 초과되었습니다. | 504 |

**복약 관련**

| **에러 코드** | **메시지** | **HTTP** |
| --- | --- | --- |
| `SCHEDULE_NOT_FOUND` | 복약 스케줄을 찾을 수 없습니다. | 404 |
| `RECORD_NOT_FOUND` | 복약 기록을 찾을 수 없습니다. | 404 |
| `TIME_NOT_FOUND` | 복약 시간 정보를 찾을 수 없습니다. | 404 |
| `DUPLICATE_MEDICATION_RECORD` | 해당 날짜의 복용 기록이 이미 있습니다. | 409 |
| `DUPLICATE_MEDICATION_TIME` | 이미 같은 복용 시각이 있어요. (복용 중인 다른 시각과 같은 시각으로 추가·수정) | 409 |
| `TOO_MANY_MEDICATION_TIMES` | 약 하나에 복용 시각은 20개까지 둘 수 있어요. | 400 |
| `TOO_MANY_MEDICATION_SCHEDULES` | 약은 200개까지 등록할 수 있어요. (복용을 끝낸 약 포함) | 400 |
| `MEDICATION_GROUP_NOT_FOUND` | 복약 그룹을 찾을 수 없습니다. (없는 그룹·다른 회원의 그룹) | 404 |
| `DUPLICATE_GROUP_NAME` | 이미 존재하는 그룹 이름입니다. | 409 |
| `INVALID_START_DATE` | 복용 시작일은 오늘 기준 1년 전부터 1년 뒤까지 정할 수 있어요. (스케줄 등록, 수정에서 시작일을 바꿀 때) | 400 |
| `INVALID_PER_DAY` | 1일 복용 횟수는 1회 이상이어야 합니다. (1~10 밖, 요청 검증을 거치지 않은 호출 방어 — 앱 요청은 보통 `INVALID_INPUT` + `violations.perDay`) | 400 |
| `INVALID_PRESCRIPTION_DAYS` | 처방일수는 1~365일로 입력해 주세요. (요청 검증을 거치지 않은 호출 방어 — 앱 요청은 보통 `INVALID_INPUT` + `violations.prescriptionDays`) | 400 |
| `INVALID_DOSE_DATE` | 기록할 수 없는 날짜입니다. 복약 기간 안에서 오늘을 포함한 최근 7일만 기록할 수 있습니다. (오늘−6일 이전·미래·기간 밖·복용을 끝낸 다음 날부터 끝낸 뒤 회차·시각 적용 전 회차. `/medication-doses`·`/medication-record` 공통) | 400 |
| `INVALID_PARAMETER` | 파라미터가 유효하지 않습니다. (미래 `scheduledDate`·`takenAt`·`realTakeTime`, 날짜 형식 오류 등) | 400 |

**증상 관련**

| **에러 코드** | **메시지** | **HTTP** |
| --- | --- | --- |
| `SIDE_EFFECT_NOT_FOUND` | 부작용 정보를 찾을 수 없습니다. (없는 증상·다른 회원의 직접 입력 증상 포함) | 404 |
| `INVALID_DEGREE` | 부작용 정도는 1-3 사이여야 합니다. | 400 |
| `EMPTY_SIDE_EFFECT_LIST` | 부작용 목록이 비어있습니다. | 400 |
| `DUPLICATE_SIDE_EFFECT_IN_RECORD` | 한 기록에 같은 증상을 두 번 넣을 수 없습니다. | 400 |

**수면 기록 관련**

| **에러 코드** | **메시지** | **HTTP** |
| --- | --- | --- |
| `SLEEP_RECORD_NOT_FOUND` | 수면 기록을 찾을 수 없습니다. | 404 |
| `SLEEP_RECORD_ALREADY_EXISTS` | 해당 날짜에 이미 수면 기록이 있습니다. | 409 |
| `INVALID_SLEEP_PERIOD` | 기상 시각은 취침 시각보다 늦어야 하고 수면 시간은 24시간 이하여야 합니다. | 400 |
| `INVALID_SLEEP_QUERY_RANGE` | 조회 시작일은 종료일보다 늦을 수 없고 최대 366일까지 조회할 수 있습니다. | 400 |

**홈 캘린더 · 하루 로그 · 리포트 관련**

| **에러 코드** | **메시지** | **HTTP** |
| --- | --- | --- |
| `INVALID_QUERY_RANGE` | 조회 기간이 올바르지 않습니다. 시작일은 종료일보다 늦을 수 없고 최대 조회 기간을 넘을 수 없습니다. (`/home/calendar` 62일, `/side-effect/record` 366일·필터 조합 오류, `/medication-stats/adherence`·`/mood-diary/stats`·`/export/medication-records` 366일, `/mood-diary/calendar` 월·연도 범위) | 400 |
| `EXPORT_IN_PROGRESS` | 이미 내보내기 파일을 만들고 있어요. 잠시 후 다시 시도해 주세요. (`/export/**` 회원당 1개, `Retry-After: 5`) | 429 |
| `INVALID_REPORT_PERIOD` | 리포트 기간은 7일, 30일, 60일 중 하나여야 합니다. | 400 |

**마음 일기 관련**

| **에러 코드** | **메시지** | **HTTP** |
| --- | --- | --- |
| `MOOD_DIARY_NOT_FOUND` | 마음 일기를 찾을 수 없습니다. | 404 |
| `DIARY_ALREADY_EXISTS` | 해당 날짜에 이미 일기가 작성되어 있습니다. | 409 |
| `INVALID_DIARY_TYPE` | 유효하지 않은 일기 형식입니다. (`TEMPLATE` 인데 답이 4개가 아님, `FREE_FORM` 인데 `freeContent` 없음 등) | 400 |

**하마씨 꾸미기 · 코인 관련**

| **에러 코드** | **메시지** | **HTTP** |
| --- | --- | --- |
| `AVATAR_ITEM_NOT_FOUND` | 아이템을 찾을 수 없습니다. | 404 |
| `ITEM_NOT_OWNED` | 보유하지 않은 아이템은 착용할 수 없습니다. | 409 |
| `ITEM_SLOT_MISMATCH` | 아이템을 다른 슬롯에 착용할 수 없습니다. | 400 |
| `INSUFFICIENT_COINS` | 코인이 부족합니다. (`details.shortfall` = 부족한 코인) | 409 |
| `IDEMPOTENCY_KEY_REQUIRED` | Idempotency-Key 헤더가 필요합니다. (1~100자, 영문·숫자·-·_·.·:) | 400 |

**동시성 관련**

| **에러 코드** | **메시지** | **HTTP** |
| --- | --- | --- |
| `OPTIMISTIC_LOCK_FAILED` | 다른 사용자가 데이터를 수정했습니다. 다시 시도해주세요. | 409 |
| `RESOURCE_CONFLICT` | 리소스 충돌이 발생했습니다. | 409 |

**파일 관련** (약 사진 업로드·조회)

| **에러 코드** | **메시지** | **HTTP** |
| --- | --- | --- |
| `INVALID_FILE_TYPE` | 지원하지 않는 파일 형식입니다. (이미지가 아님·확장자·Content-Type 과 파일 내용 불일치·빈 파일. 예전 400 `FILE_SAVE_FAIL`/500) | 400 |
| `FILE_SIZE_EXCEEDED` | 파일 크기가 제한을 초과했습니다. (5MB) | 413 |
| `FILE_NOT_FOUND` | 파일을 찾을 수 없습니다. (`GET .../image` 에서 사진 파일이 없음) | 404 |
| `FILE_SAVE_FAIL` | 파일 저장에 실패했습니다. (서버 디스크 오류 - 서버 문제) | 500 |

**요청 형식 관련**

| **에러 코드** | **메시지** | **HTTP** |
| --- | --- | --- |
| `INVALID_INPUT` | 입력값 검증 실패 (`violations` 에 필드별 이유) | 400 |
| `MESSAGE_NOT_READABLE` | 요청 본문을 읽을 수 없음 (JSON 문법·필드 형식 오류, `violations` 에 필드) | 400 |
| `MISSING_REQUEST_PART` | 필요한 multipart 파트가 없음 (예: `data`) | 400 |
| `INVALID_MULTIPART` | multipart 요청 형식이 올바르지 않음 | 400 |
| `BAD_REQUEST` | 잘못된 요청 (필수 헤더 누락 등 그 밖의 요청 오류) | 400 |
| `UNSUPPORTED_MEDIA_TYPE` | 지원하지 않는 Content-Type | 415 |
| `METHOD_NOT_ALLOWED` | 지원하지 않는 HTTP 메서드 | 405 |
| `RESOURCE_NOT_FOUND` | 없는 경로 (제거된 API 포함) | 404 |
| `INVALID_PAGE_NUMBER` | 페이지 번호는 0 이상이어야 합니다. (목록 `?page=-1`) | 400 |
| `INVALID_PAGE_SIZE` | 페이지 크기는 1-100 사이여야 합니다. (목록 `?size=0`. 100 을 넘는 size 는 오류 없이 100 으로 줄인다) | 400 |

**서버 오류**

| **에러 코드** | **메시지** | **HTTP** |
| --- | --- | --- |
| `INTERNAL_ERROR` | 서버 내부 오류가 발생했습니다. | 500 |
| `DATABASE_ERROR` | 데이터베이스 오류가 발생했습니다. (유니크 충돌이 아닌 DB 무결성 오류) | 500 |

**알림 관련**

| **에러 코드** | **메시지** | **HTTP** |
| --- | --- | --- |
| `NOTIFICATION_SETTINGS_NOT_FOUND` | 알림 설정을 찾을 수 없습니다. (예전에는 실수로 400) | 404 |

---

> 📖 더 자세한 정보(인프라 구성, DB 스키마, 변경 이력 등)는 API 참고 문서를 참조하세요.
>

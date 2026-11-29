# ADR-0002: JWT + CSRF 이중 보호 채택

## 상태
Amended (2026-11-29) — Bearer 헤더 요청은 CSRF 검증 면제. 아래 "개정" 절 참고.

## 컨텍스트

Hamalog는 SPA(Single Page Application) 프론트엔드와 REST API 백엔드로 구성됩니다.
이 아키텍처에서 다음 보안 요구사항을 충족해야 합니다:

1. **인증(Authentication)**: 사용자 신원 확인
2. **CSRF 방어**: Cross-Site Request Forgery 공격 방지
3. **확장성**: 수평 확장이 가능한 Stateless 구조
4. **토큰 탈취 대응**: 토큰 유출 시 피해 최소화

### 고려한 대안들

| 방식 | 장점 | 단점 |
|------|------|------|
| Session + Cookie | 구현 단순 | 서버 상태 유지 필요, 수평 확장 어려움 |
| JWT Only | Stateless, 확장성 | CSRF 취약 (Cookie 사용 시) |
| JWT + CSRF 토큰 | Stateless + CSRF 방어 | 구현 복잡도 증가 |
| OAuth2 + JWT | 표준화, 확장성 | 오버엔지니어링 가능성 |

## 결정

**JWT + CSRF 이중 보호** 방식을 채택합니다.

### 구현 상세

```
[클라이언트]                           [서버]
    |                                    |
    |--- GET /auth/csrf-token ---------->|
    |<-- CSRF Token (Redis 저장, 60분 TTL)
    |                                    |
    |--- POST /auth/login -------------->|
    |    (X-CSRF-TOKEN 헤더 포함)         |
    |<-- Access Token + Refresh Token ---|
    |                                    |
    |--- GET /api/... ------------------>|
    |    Authorization: Bearer {JWT}     |
    |    X-CSRF-TOKEN: {csrf}            |
    |                                    |
```

### 핵심 구성요소

1. **Access Token (JWT)**
   - 만료: 15분 (900,000ms)
   - 서명: HS256 (HMAC-SHA256)
   - Payload: memberId, loginId, roles

2. **Refresh Token (JWT)**
   - 만료: 7일 (604,800,000ms)
   - **Rotation 적용**: 사용 시 새 토큰 발급 + 기존 토큰 무효화
   - DB 저장 (블랙리스트 관리)

3. **CSRF Token**
   - 저장: Redis (60분 TTL)
   - 검증: 안전하지 않은 메서드 (POST, PUT, DELETE) 에만 적용
   - 헤더: `X-CSRF-TOKEN`

### 코드 예시

```java
// CSRF 필터 (CsrfValidationFilter.java)
@Component
public class CsrfValidationFilter extends OncePerRequestFilter {
    
    private final CsrfTokenProvider csrfTokenProvider;
    
    @Override
    protected void doFilterInternal(...) {
        if (isUnsafeMethod(request) && !isExcludedPath(request)) {
            String csrfToken = request.getHeader("X-CSRF-TOKEN");
            String userId = jwtTokenProvider.getUserId(token);
            if (!csrfTokenProvider.validateToken(userId, csrfToken)) {
                throw new CsrfException("Invalid CSRF token");
            }
        }
    }
}

// Refresh Token Rotation (RefreshTokenService.java)
@Transactional
public TokenRefreshResponse rotate(String refreshToken) {
    // 1. 기존 토큰 검증
    // 2. 기존 토큰 무효화 (블랙리스트)
    // 3. 새 Access + Refresh 토큰 발급
    // 4. 새 Refresh 토큰 저장
}
```

## 결과

### 장점
- ✅ **Stateless 확장성**: JWT 기반으로 서버 세션 불필요
- ✅ **CSRF 완전 방어**: 모든 상태 변경 요청에 CSRF 토큰 필수
- ✅ **토큰 탈취 대응**: Refresh Token Rotation으로 피해 최소화
- ✅ **Redis 활용**: CSRF 토큰 분산 저장으로 수평 확장 가능

### 단점
- ⚠️ **구현 복잡도**: 일반 JWT 대비 복잡
- ⚠️ **Redis 의존성**: CSRF 토큰 저장용 Redis 필수
- ⚠️ **클라이언트 복잡도**: 모든 요청에 두 토큰 포함 필요

### 성능 영향
- CSRF 토큰 검증: Redis 조회 1회 (~1ms)
- JWT 검증: 서명 검증 (~0.5ms)
- 전체 인증 오버헤드: 요청당 ~2ms 미만

---

## 트레이드오프 분석

### 왜 단순한 Session 방식을 선택하지 않았나?

| 기준 | Session + Cookie | JWT + CSRF (현재) |
|------|------------------|-------------------|
| **수평 확장** | Sticky Session 필요 또는 Redis Session 저장 | 완전 Stateless, 추가 설정 불필요 |
| **MSA 전환** | 서비스별 세션 동기화 문제 | 토큰 검증만으로 독립적 처리 가능 |
| **모바일 앱** | Cookie 처리 복잡 | Bearer Token으로 일관성 |
| **구현 복잡도** | 낮음 ✅ | 높음 ⚠️ |

**결정 이유:**
1. React Native 모바일 앱 + 웹 SPA 동시 지원 필요
2. 향후 MSA 전환 시 토큰 기반이 유리
3. 학습 목적: 실무에서 자주 사용되는 패턴 경험

### CSRF 보호가 정말 필요한가?

**JWT를 어디에 저장하느냐에 따라 다릅니다:**

| 저장 위치 | CSRF 취약 | XSS 취약 | Hamalog 선택 |
|-----------|-----------|----------|--------------|
| `localStorage` | ❌ 안전 | ⚠️ 취약 | - |
| `HttpOnly Cookie` | ⚠️ 취약 | ❌ 안전 | ✅ 선택 |
| `Memory (변수)` | ❌ 안전 | ❌ 안전 | 새로고침 시 로그아웃 |

Hamalog는 **HttpOnly Cookie에 JWT를 저장**하여 XSS 방어를 우선시했습니다.  
이 경우 브라우저가 자동으로 Cookie를 전송하므로 **CSRF 보호가 필수**입니다.

### 규모별 권장 방식

| 규모 | 권장 방식 | 이유 |
|------|-----------|------|
| **MVP/POC** (사용자 ~100명) | Session + Cookie | 구현 단순, 빠른 개발 |
| **성장 단계** (사용자 ~10,000명) | JWT Only (localStorage) | CSRF 불필요, 적절한 복잡도 |
| **스케일업** (사용자 10,000명+) | JWT + CSRF (현재 방식) | 완전한 보안, 수평 확장 |

> ⚠️ **Hamalog는 학습 목적으로 "스케일업" 수준의 보안을 적용했습니다.**  
> 실제 운영 규모 대비 과잉일 수 있으나, 실무 패턴 학습을 우선시했습니다.

### 만약 다시 선택한다면?

**동일한 선택을 하되, 다음을 추가로 고려:**

1. **CSRF 토글 옵션 제공** (현재 구현됨)
   ```properties
   app.security.csrf.enabled=true  # 프로덕션
   app.security.csrf.enabled=false # 개발/테스트
   ```

2. **SameSite Cookie 활용**
   - `SameSite=Strict` 설정으로 CSRF 1차 방어
   - 커스텀 CSRF 토큰은 2차 방어 (Defense in Depth)

3. **문서화 우선**
   - 이 ADR처럼 "왜 이 복잡도가 필요한가" 명시

## 참고

- [OWASP CSRF Prevention Cheat Sheet](https://cheatsheetseries.owasp.org/cheatsheets/Cross-Site_Request_Forgery_Prevention_Cheat_Sheet.html)
- [JWT Best Practices (RFC 8725)](https://datatracker.ietf.org/doc/html/rfc8725)
- [Refresh Token Rotation - Auth0](https://auth0.com/docs/secure/tokens/refresh-tokens/refresh-token-rotation)

---

> 작성일: 2025-12-23



---

## 개정 (2026-11-29): Bearer 요청은 CSRF 검증 면제

### 배경
클라이언트가 SPA 가정에서 모바일 앱(Expo/React Native)으로 바뀌었다. 기존 필터는 `Authorization: Bearer`
요청에도 POST/PUT/PATCH/DELETE 마다 `X-CSRF-TOKEN` 을 요구했고, 그 결과
- 앱이 로그인 후 CSRF 토큰을 발급받아 60분마다 갱신·첨부해야 했고,
- CSRF 필터가 JWT 필터보다 먼저 돌아, 만료된 access token 의 변경 요청이 401 이 아닌 403 으로 나가
  클라이언트가 토큰 갱신 시점을 잘못 판단했다.

### 판단
CSRF 는 브라우저가 자격 증명을 **자동으로** 붙일 때(쿠키) 성립한다. 이 API 의 인증은
`JwtAuthenticationFilter` 가 `Authorization` 헤더에서만 JWT 를 읽고, 이 헤더는 다른 출처의 페이지가
브라우저에게 붙이게 할 수 없다. 따라서 Bearer 요청에 대한 CSRF 검증은 방어 효과 없이 비용만 만든다
(OWASP CSRF Cheat Sheet 의 "token in custom header" 항목과 같은 결론).

### 변경
- `CsrfValidationFilter`: Bearer 헤더가 있는 요청은 검증하지 않는다. 쿠키 자격 증명(`auth_token`,
  OAuth2 웹 로그인 시 발급)이 실린 요청만 `X-CSRF-TOKEN` 을 검증한다. 자격 증명이 없으면 통과시켜
  Spring Security 가 401 을 낸다.
- 필터·엔트리포인트 에러를 표준 `ErrorResponse` 형식(code, message, path, violations, timestamp, traceId)으로 통일.
- `/auth/csrf-token` 발급 API 는 쿠키 기반 웹 클라이언트를 위해 유지한다.

### 남은 위험
쿠키로 JWT 를 읽는 인증 경로를 새로 추가하면 그 요청은 이 필터가 검증해야 한다. 이때 쿠키 이름을
`CsrfValidationFilter.AUTH_COOKIE_NAME` 과 맞추고, 이 ADR 을 다시 개정한다.

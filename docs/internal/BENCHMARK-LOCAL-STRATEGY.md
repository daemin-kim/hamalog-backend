> ⚠️ 2026-11-29: 벤치마크 API·Gatling 시뮬레이션·전용 보안 필터는 운영 코드에서 제거됐습니다 (커밋 기록에 남아 있음). 이 문서는 당시 측정 기록으로만 보존합니다.

# 로컬 환경 성능 벤치마크 전략

**작성일**: 2026-01-16  
**상태**: 🟢 구현 진행 중

---

## 📋 개요

### 기존 방식의 문제점

| 문제 | 설명 |
|------|------|
| 프로덕션 환경 복잡성 | Rate Limiting, 인증, 환경변수 전달 문제 |
| 비현실적 시나리오 | 100명이 동일 계정으로 동시 로그인 |
| 설정 복잡성 | Gradle → Gatling JVM 프로퍼티 전달 실패 |
| 429 오류 | Rate Limiting으로 68% 요청 실패 |

### 새로운 접근: 로컬 Docker 환경

```
┌─────────────────────────────────────────────────────────────┐
│  로컬 개발 환경                                              │
│  ┌─────────────┐  ┌─────────────┐  ┌─────────────┐         │
│  │  Gatling    │→ │  App        │→ │  MySQL      │         │
│  │  (Host JVM) │  │  (Docker)   │  │  (Docker)   │         │
│  └─────────────┘  └─────────────┘  └─────────────┘         │
│        ↓                                                    │
│  📊 HTML Report                                             │
└─────────────────────────────────────────────────────────────┘
```

### 장점

1. **순수 성능 측정** - 네트워크 지연, CDN, Rate Limiting 없이 순수 애플리케이션 성능 측정
2. **재현 가능** - 동일한 환경에서 Before/After 비교
3. **설정 단순화** - 환경변수 전달 문제 없음
4. **빠른 피드백** - 코드 수정 후 즉시 재테스트

---

## 🎯 목표

1. **N+1 문제 Before/After 성능 비교** - 핵심 목표
2. **정량적 개선 수치 도출** - 평균 응답 시간, P95, 쿼리 수
3. **포트폴리오용 벤치마크 보고서 생성**

---

## 🏗️ 아키텍처

### 구성 요소

| 컴포넌트 | 역할 | 포트 |
|----------|------|------|
| App (Docker) | Spring Boot 애플리케이션 | 8080 |
| MySQL (Docker) | 데이터베이스 | 3307 (호스트) / 3306 (컨테이너) |
| Redis (Docker) | 캐시/세션 (선택) | 6380 (호스트) |
| Gatling (Host) | 부하 테스트 도구 | - |

### 프로파일

- `benchmark` 프로파일 사용
- Rate Limiting 비활성화
- 벤치마크 엔드포인트 인증 불필요

---

## 📁 파일 구조

```
scripts/benchmark/
├── docker-compose-benchmark.yml    # 벤치마크 환경 Docker Compose
├── init-benchmark-data.sql         # 테스트 데이터 초기화
├── run-local-benchmark.sh          # 실행 스크립트
└── cleanup-benchmark.sh            # 정리 스크립트

src/gatling/kotlin/com/Hamalog/simulation/
├── LocalMedicationBenchmark.kt     # N+1 vs Optimized 비교 (신규)
└── (기존 파일들 - 백업 유지)

src/main/resources/
└── application-benchmark.yml       # 벤치마크 프로파일 설정
```

---

## 🔧 구현 계획

### Phase 1: 환경 구성

1. `docker-compose-benchmark.yml` 생성
2. `application-benchmark.yml` 생성
3. `init-benchmark-data.sql` 생성 (충분한 테스트 데이터)

### Phase 2: 시뮬레이션 간소화

1. `LocalMedicationBenchmark.kt` 생성
   - 인증 없이 벤치마크 엔드포인트 직접 호출
   - N+1 vs Optimized 순수 비교

### Phase 3: 실행 스크립트

1. `run-local-benchmark.sh` 생성
   - Docker 환경 시작
   - 헬스 체크 대기
   - Gatling 실행
   - 결과 저장
   - 정리

### Phase 4: 결과 분석

1. Gatling HTML 리포트 자동 열기
2. 결과 요약 Markdown 생성

---

## 📊 시나리오 설계

### 시나리오 1: N+1 vs Optimized 비교 (핵심)

```
목적: JPA 쿼리 최적화 효과 측정
방식: 벤치마크 엔드포인트 직접 호출 (인증 없음)
부하: 10 users/sec × 30초 = 300 requests per scenario
측정: 평균 응답 시간, P95, P99
```

### 테스트 데이터

```sql
-- Member 1명
-- MedicationSchedule 100개
-- 각 Schedule당 MedicationTime 3개 = 300개
-- 총 쿼리 차이:
--   N+1: 1 + 100 + 300 = 401 쿼리
--   Optimized: 1 쿼리 (fetch join)
```

---

## 🚀 실행 방법

```bash
# 1. 벤치마크 환경 시작 및 테스트 실행
./scripts/benchmark/run-local-benchmark.sh

# 2. 결과 확인
open build/reports/gatling/*/index.html
```

---

## 📈 예상 결과

```
===============================================================================
                    N+1 vs Optimized Performance Comparison
===============================================================================

Before (N+1 Problem - optimized=false):
  ├─ Mean Response Time: 450ms
  ├─ P95 Response Time:  800ms
  ├─ P99 Response Time:  1200ms
  └─ Database Queries:   1 + N (N=스케줄 수)

After (Optimized - optimized=true):
  ├─ Mean Response Time: 85ms   (↓ 81% 개선)
  ├─ P95 Response Time:  120ms  (↓ 85% 개선)
  ├─ P99 Response Time:  180ms  (↓ 85% 개선)
  └─ Database Queries:   1 (단일 fetch join)

===============================================================================
```

---

## 📎 관련 문서

- [JPA-PERFORMANCE.md](patterns/JPA-PERFORMANCE.md) - N+1 문제 해결 패턴
- [BenchmarkController.java](../../src/main/java/com/Hamalog/controller/benchmark/BenchmarkController.java)
- [BenchmarkService.java](../../src/main/java/com/Hamalog/service/benchmark/BenchmarkService.java)


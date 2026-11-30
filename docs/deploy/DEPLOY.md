# 운영 배포 가이드 (AWS Lightsail + Cloudflare Tunnel)

> 대상: 서버를 처음부터 다시 세우는 사람. 위에서부터 순서대로 따라 하면 된다.
> 구성 파일: `deploy/` (서버의 `/opt/hamalog` 와 같은 구조), 서버 초기 설정: `scripts/server-bootstrap.sh`,
> 배포 워크플로: `.github/workflows/deploy-main.yml`

---

## 0. 구성 한눈에

```
앱(iOS·Android)
   │ HTTPS  https://api.hamalog.shop
   ▼
Cloudflare (TLS·WAF·DDoS)
   │ Cloudflare Tunnel (서버가 바깥으로 연결 - 서버에 열린 웹 포트 없음)
   ▼
Lightsail 서울 · Ubuntu 24.04 · 2 GB ─ /opt/hamalog (docker compose, 프로젝트 이름 hamalog)
   cloudflared ──► nginx:80 ──► app:8080 (Spring Boot, prod 프로파일)
                                   ├─► mysql:3306 (MySQL 8.4, 볼륨 mysql-data)
                                   └─► redis:6379 (Redis 7.4, 볼륨 redis-data)
   업로드 이미지: 볼륨 uploads · 앱 로그: 볼륨 app-logs · 백업: /opt/hamalog/backups
```

- 비밀값은 **서버의 `/opt/hamalog/.env` 에만** 있다. GitHub 에는 SSH 접속 정보만 둔다.
- main 에 push 하면 GitHub Actions 가 테스트 → 이미지 빌드(`ghcr.io/daemin-kim/hamalog-backend:<커밋 SHA>`, `latest`) →
  SSH 로 서버에서 `/opt/hamalog/scripts/deploy.sh <SHA>` 실행 → 헬스체크, 실패하면 **이전 이미지로 자동 롤백**.
- DB 스키마는 Flyway(`src/main/resources/db/migration`)만 바꾼다. 앱은 `ddl-auto=validate` 로 검증만 한다.
- **시간대는 Asia/Seoul 하나**: JVM 기본 시간대·Clock 은 `HAMALOG_TIME_ZONE`(= `hamalog.time-zone`, 기본 Asia/Seoul),
  JDBC URL 은 `connectionTimeZone=Asia/Seoul&forceConnectionTimeZoneToSession=true`, MySQL 은 `default-time-zone='+09:00'`.
  DB 의 DATETIME 값은 한국 시각 그대로 저장된다. JDBC 시간대가 JVM 과 다르면(예전 `serverTimezone=UTC`) 모든 시각이
  9시간 밀려 저장되므로 앱이 기동 때 DB 시각과 JVM 시각을 비교해 30분 이상 다르면 **기동을 멈춘다**
  (`DatabaseTimeZoneVerifier`). 로그에 "DB 시각 … JVM 시각 … 다릅니다" 가 보이면 URL 의 시간대를 고친다.

---

## 1. Lightsail 인스턴스 만들기

[Lightsail 콘솔](https://lightsail.aws.amazon.com/) → **인스턴스 생성**

| 항목 | 선택 |
|------|------|
| 리전 | **서울 (ap-northeast-2)**, 가용 영역 아무거나 (a) |
| 플랫폼 | Linux/Unix |
| 블루프린트 | **OS 전용 → Ubuntu 24.04 LTS** |
| SSH 키 | 기본 키(리전별 `LightsailDefaultKey-ap-northeast-2`)를 쓰거나 내 공개 키 업로드. 기본 키는 "SSH 키 페어 관리"에서 `.pem` 다운로드 |
| 네트워크 | **듀얼 스택 (IPv4 포함)** - IPv6 전용 플랜은 GitHub(GHCR)에서 이미지를 받지 못한다 |
| 요금제 | **2 GB RAM · 2 vCPU · 60 GB SSD** |
| 이름 | `hamalog-prod` |

만든 뒤:

1. **고정 IP**: 네트워킹 → 고정 IP 생성 → `hamalog-prod` 에 연결. (연결된 동안 무료) 이 IP 를 아래 `<서버IP>` 로 쓴다.
2. **방화벽**: 인스턴스 → 네트워킹 → IPv4 방화벽에서 **SSH(22)만 남기고 HTTP(80) 규칙 삭제**. IPv6 방화벽도 같게.
   웹 트래픽은 터널로만 들어오므로 80/443 을 열 필요가 없다. SSH 는 GitHub Actions 가 배포에 쓰므로 "모든 IP" 로 둔다
   (Lightsail Ubuntu 는 비밀번호 로그인이 꺼져 있고 키로만 접속된다).
3. **자동 스냅샷**: 인스턴스 → 스냅샷 → **자동 스냅샷 켜기** (매일, 최근 7개 보관, 용량만큼 과금). 디스크째 복구용.

접속 확인 (Mac):

```bash
chmod 600 ~/Downloads/LightsailDefaultKey-ap-northeast-2.pem
ssh -i ~/Downloads/LightsailDefaultKey-ap-northeast-2.pem ubuntu@<서버IP>
```

---

## 2. 서버 초기 설정 (한 번, 다시 실행해도 안전)

서버에서:

```bash
git clone https://github.com/daemin-kim/hamalog-backend.git
cd hamalog-backend
sudo ./scripts/server-bootstrap.sh
exit   # docker 그룹 적용을 위해 한 번 나갔다가 다시 접속
```

스크립트가 하는 일: 시간대 Asia/Seoul · 스왑 2 GB · Docker Engine + compose 플러그인 · `/opt/hamalog` 에 `deploy/` 복사 ·
`.env` 생성(DB·Redis 비밀번호는 무작위로 채움) · 자동 보안 업데이트(필요 시 04:30 재부팅) · ufw(SSH 만) · 매일 03:30 백업 cron.

끝나면 채워야 할 `.env` 항목을 출력한다. 다음 단계에서 채운다.

---

## 3. Cloudflare Tunnel

[Cloudflare Zero Trust](https://one.dash.cloudflare.com/) → **Networks → Tunnels** (메뉴 이름은 바뀔 수 있음)

**기존 터널을 그대로 쓰는 경우** (예전 서버에서 쓰던 터널)
1. 터널 선택 → 편집(Configure) → 커넥터 설치 화면의 명령에서 `--token` 뒤 긴 문자열(`eyJ...`)을 복사.
   (예전 서버의 커넥터는 죽어 있으므로 새 서버의 커넥터가 대신 붙는다.)
2. **Public Hostname** 탭에서 `api.hamalog.shop` 의 서비스가 **`HTTP` · `nginx:80`** 인지 확인, 다르면 고친다.

**새로 만드는 경우**
1. **Create a tunnel** → 종류 **Cloudflared** → 이름 `hamalog-prod` → 저장.
2. 설치 환경 선택 화면에서 **Docker** 를 고르면 `docker run ... --token eyJ...` 명령이 나온다. **토큰만 복사** (명령은 실행하지 않음 - 컨테이너는 compose 가 띄운다).
3. **Public Hostname 추가**: Subdomain `api`, Domain `hamalog.shop`, Path 비움, Service Type **HTTP**, URL **`nginx:80`** → 저장.
   - `api.hamalog.shop` 에 예전 A/CNAME 레코드가 남아 있으면 "이미 레코드가 있음" 오류가 난다. DNS 에서 그 레코드를 지우고 다시 저장.

토큰은 서버 `.env` 의 `CLOUDFLARE_TUNNEL_TOKEN` 에만 넣는다 (GitHub 에 넣지 않음).

---

## 4. 서버 `.env` 채우기

먼저 비밀 키 두 개를 만든다 (Mac 또는 서버, 실행할 때마다 새 값):

```bash
openssl rand -base64 32   # → JWT_SECRET
openssl rand -base64 32   # → HAMALOG_ENCRYPTION_KEY
```

서버에서:

```bash
nano /opt/hamalog/.env
```

| 변수 | 값 |
|------|-----|
| `CLOUDFLARE_TUNNEL_TOKEN` | 3단계의 토큰 |
| `JWT_SECRET` | 위에서 만든 값 1 |
| `HAMALOG_ENCRYPTION_KEY` | 위에서 만든 값 2 - **잃어버리면 저장된 개인정보(휴대폰·생년월일 등)를 영영 못 읽는다** |
| `KAKAO_APP_ID` | Kakao Developers → 내 애플리케이션 → 앱 키의 **앱 ID**(숫자) |
| `APPLE_CLIENT_ID` | iOS 앱 번들 ID `shop.hamalog.app` (앱 app.json ios.bundleIdentifier 와 같아야 함) |
| `TERMS_VERSION` | `v2` (앱의 약관 상수와 같아야 함) |
| `MYSQL_PASSWORD`, `MYSQL_ROOT_PASSWORD`, `REDIS_PASSWORD` | 부트스트랩이 이미 무작위로 채움 - 그대로 |
| 나머지 | `deploy/.env.example` 의 설명대로. 기본값 그대로 써도 된다 |

`<...>` 가 하나라도 남아 있으면 배포 스크립트가 멈추고 그 줄을 알려 준다.

**`.env` 전체를 서버 밖(비밀번호 관리자 등)에도 보관한다.** `cat /opt/hamalog/.env` 로 보고 복사.
서버를 잃어도 이 값과 백업만 있으면 복구할 수 있다.

> 예전 서버의 DB 를 살려서 옮기는 경우에만 예전 `HAMALOG_ENCRYPTION_KEY` 를 그대로 써야 한다 (11장).
> 이번처럼 새 DB 로 시작하면 새 키를 만든다.

---

## 5. GitHub 설정

### 5-1. 배포 전용 SSH 키

Mac 에서:

```bash
ssh-keygen -t ed25519 -f ~/.ssh/hamalog_deploy -C "github-actions@hamalog" -N ""
# 공개 키를 서버에 등록
cat ~/.ssh/hamalog_deploy.pub | ssh -i ~/Downloads/LightsailDefaultKey-ap-northeast-2.pem ubuntu@<서버IP> 'cat >> ~/.ssh/authorized_keys'
# 새 키로 접속되는지 확인
ssh -i ~/.ssh/hamalog_deploy ubuntu@<서버IP> 'docker compose version'
```

### 5-2. Repository Secrets

GitHub 저장소 → Settings → Secrets and variables → Actions → **New repository secret**

| 이름 | 값 | 필수 |
|------|-----|------|
| `DEPLOY_HOST` | `<서버IP>` (고정 IP) | ✅ |
| `DEPLOY_USER` | `ubuntu` | ✅ |
| `DEPLOY_SSH_KEY` | `cat ~/.ssh/hamalog_deploy` 의 **전체 내용** (`-----BEGIN OPENSSH PRIVATE KEY-----` 부터 끝까지) | ✅ |
| `DEPLOY_SSH_FINGERPRINT` | 서버 **ECDSA** 호스트 키 지문 `SHA256:...` (아래 명령) | 선택 (넣으면 중간자 공격 방지) |
| `CODECOV_TOKEN` | (기존 그대로, CI 커버리지 업로드용) | CI |

지문은 이미 믿을 수 있는 접속(1장의 Lightsail 키)으로 **서버 안에서** 읽는다:

```bash
ssh -i ~/Downloads/LightsailDefaultKey-ap-northeast-2.pem ubuntu@<서버IP> \
  'ssh-keygen -lf /etc/ssh/ssh_host_ecdsa_key.pub' | awk '{print $2}'
```

ed25519 가 아니라 **ecdsa** 인 이유: 배포 액션(appleboy/ssh-action v1.2.5 → drone-ssh 1.8.2, Go `x/crypto/ssh`)은 호스트 키를
ECDSA → RSA → ED25519 순으로 고르고, Ubuntu 24.04 는 세 가지를 다 갖고 있어 ECDSA 키로 접속한다. ed25519 지문을 넣으면
`ssh: handshake failed: ssh: host key fingerprint mismatch` 로 배포가 실패한다.

이미지 푸시는 워크플로의 `GITHUB_TOKEN` 이 하므로 따로 토큰이 필요 없다.

예전 self-hosted 배포에서 쓰던 `DB_*`, `MYSQL_ROOT_PASSWORD`, `JWT_*`, `KAKAO_*`, `APPLE_CLIENT_ID`, `HAMALOG_ENCRYPTION_KEY`,
`SPRING_DATA_REDIS_PASSWORD`, `CLOUDFLARE_TUNNEL_TOKEN` 시크릿은 더 이상 쓰지 않는다 → 삭제해도 된다.

### 5-3. (선택) production 환경 보호

워크플로가 `production` 환경을 쓴다. Settings → Environments → production 에서 "Required reviewers" 를 켜면
배포 전에 승인 버튼을 눌러야 진행된다.

---

## 6. 첫 배포

1. GitHub → **Actions → Deploy to Lightsail → Run workflow** (branch `main`, image_tag 비움)
   또는 main 에 push.
2. `Test · Build · Push image` → `Deploy to Lightsail` 순서로 진행된다 (보통 5~8분).
   첫 기동 때 Flyway 가 V1..최신 마이그레이션을 빈 DB 에 적용한다.
3. 이미지 패키지 `ghcr.io/daemin-kim/hamalog-backend` 는 예전 배포 때 만든 것이 이미 있고 **Public** 이다
   (2026-11-30 확인: 로그인 없이 받아짐). 서버는 배포 잡의 토큰으로도 로그인하므로 비공개로 바꿔도 된다.
   - 빌드 잡이 `denied: permission_denied: write_package` 로 실패하면: GitHub 프로필 → Packages → hamalog-backend →
     Package settings → **Manage Actions access** 에 이 저장소가 **Write** 로 있는지 확인.
   - 그 패키지의 `latest` 는 첫 배포 전까지 **예전 서버 시절 이미지**다. 첫 배포 전에 서버에서 손으로
     `docker compose up -d` 하지 말고, 꼭 워크플로(또는 `./scripts/deploy.sh <SHA>`)로 띄운다.

서버에서 상태 보기:

```bash
cd /opt/hamalog
docker compose ps                 # 5개 서비스 모두 Up, app·mysql·redis·nginx 는 (healthy)
docker compose logs -f app        # Ctrl+C 로 빠져나옴
```

---

## 7. 동작 확인

```bash
curl https://api.hamalog.shop/actuator/health
# {"status":"UP"}
```

- 그 밖의 API 는 앱 봇 차단 때문에 curl 기본 User-Agent 로는 403 이 나온다 (정상). 앱이나 `-A "Mozilla/5.0"` 로 확인.
- 앱에서 가입 → 로그인 → 기록 하나 남기기까지 해 본다.
- Cloudflare 오류 화면 **1033** = 터널 커넥터가 안 붙음 → `docker compose logs cloudflared` 에서 토큰 확인.
- **502/503** (JSON `SERVICE_UNAVAILABLE`) = nginx 는 살아 있고 앱이 아직 뜨는 중이거나 죽음 → `docker compose logs app`.

---

## 8. 로그

```bash
cd /opt/hamalog
docker compose logs -f app                 # 앱 콘솔 로그 (컨테이너당 10MB × 5개 보관)
docker compose logs --since 1h nginx       # 접근 로그 (실제 클라이언트 IP)
docker compose logs cloudflared
docker compose exec app ls /app/logs       # 파일 로그: application / security / audit / performance (14~30일 보관)
docker compose exec app tail -f /app/logs/security.log
docker stats --no-stream                   # 컨테이너별 메모리
```

---

## 9. 롤백

**자동**: 배포 직후 헬스체크(컨테이너 상태 + nginx 경유 `/actuator/health`)가 7분 안에 통과하지 않거나,
컨테이너 헬스체크가 unhealthy 가 되거나, 새 컨테이너가 기동 중 두 번 재시작하면(설정 누락·DB 접속 실패처럼 뜨다가 죽는 경우)
`deploy.sh` 가 직전 이미지 태그로 되돌리고 워크플로를 실패로 표시한다. 로컬 리허설(2026-11-30) 기준: 뜨다가 죽는 이미지는
약 25초 만에 감지해 45초 안에 복구. 떠 있지만 헬스체크가 계속 실패하는 이미지는 헬스체크 유예 + 4회 실패(약 50초) 뒤 감지
(유예 180초였던 리허설에서 231초, 지금 유예 300초면 약 6분). 그동안 앱 요청은 503 JSON (`SERVICE_UNAVAILABLE`, `Retry-After: 10`).

> **CPU 크레딧**: Lightsail 은 버스트형이라 CPU 크레딧이 바닥나면 기준선 속도로 떨어진다. 리허설에서 앱 기동이 CPU 1개 40초,
> 0.4개 164초였다. 배포가 "healthy 가 되지 않았습니다" 로 실패하는데 앱 로그에 오류가 없으면 콘솔 → 인스턴스 → 지표 →
> **CPU 버스트 용량**을 보고, 바닥이면 회복된 뒤 다시 배포한다 (헬스체크 유예 300초는 0.4 CPU 기동도 받도록 잡은 값).

**수동 (권장)**: GitHub → Actions → Deploy to Lightsail → Run workflow → `image_tag` 에 되돌릴 커밋의 **전체 SHA**
(40자, 커밋 화면에서 복사) → 빌드 없이 그 이미지로 배포된다. 이때 서버로 복사되는 `deploy/` 설정(compose·nginx)은
Run workflow 에서 고른 브랜치(보통 main 최신)의 것이다. 되돌릴 이미지가 예전 compose 설정(환경변수 이름 등)을 요구하면
그 커밋의 `deploy/` 도 함께 되돌려야 한다.

**서버에서 직접**:

```bash
cd /opt/hamalog
docker image ls ghcr.io/daemin-kim/hamalog-backend   # 서버에 남아 있는 태그 (최근 몇 개 보관)
./scripts/deploy.sh <SHA>
```

> DB 마이그레이션은 되돌리지 않는다. 컬럼 추가 같은 변경은 예전 앱이 무시하므로 롤백해도 괜찮지만,
> 컬럼 삭제·이름 변경이 들어간 배포를 되돌리려면 백업으로 DB 를 복원해야 한다 (10장).

---

## 10. 백업과 복원

### 자동 백업

- 매일 03:30 `/opt/hamalog/scripts/backup.sh` → `/opt/hamalog/backups/`
  - `mysql-YYYYmmdd-HHMM.sql.gz` (mysqldump `--single-transaction`, 앱을 멈추지 않음)
  - `uploads-YYYYmmdd-HHMM.tar.gz` (약 사진)
  - 7일 지난 것은 자동 삭제. 로그: `/opt/hamalog/backups/backup.log`
- 같은 디스크에 있으므로 디스크 장애·인스턴스 삭제에는 **Lightsail 자동 스냅샷**(1장)이 대비한다.
- 가끔 Mac 으로 내려받아 두면 더 안전하다:

```bash
scp -i ~/.ssh/hamalog_deploy 'ubuntu@<서버IP>:/opt/hamalog/backups/mysql-*.sql.gz' ~/Backups/hamalog/
```

손으로 바로 백업: `/opt/hamalog/scripts/backup.sh`

### DB 복원

```bash
cd /opt/hamalog
docker compose stop app
gunzip -c backups/mysql-20261201-0330.sql.gz \
  | docker compose exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql -uroot'
docker compose start app
```

덤프에 `CREATE DATABASE IF NOT EXISTS` · 테이블 DROP/CREATE 가 들어 있어 그 시점 상태로 덮어쓴다
(`flyway_schema_history` 포함). 복원한 데이터는 **그때의 `HAMALOG_ENCRYPTION_KEY`** 로만 읽힌다.

### 업로드 이미지 복원

```bash
docker compose exec -T app tar xzf - -C /data/hamalog/images < backups/uploads-20261201-0330.tar.gz
```

### 서버를 통째로 다시 만들 때

스냅샷에서 새 인스턴스를 만들고 고정 IP 를 옮기면 끝. 스냅샷이 없으면 1~4장을 다시 하고(.env 는 보관해 둔 것을 그대로),
첫 배포 뒤 위 방법으로 DB·이미지를 복원한다.

---

## 11. 기존 DB 를 이어 쓸 때 (지금은 해당 없음)

이번 서버는 **빈 DB 에서 Flyway 로 시작**한다 (`FLYWAY_BASELINE_ON_MIGRATE=false`, 기본값).
그래서 아래 시각 변환도 필요 없다.

> **예전 DB 의 시각 값**: 예전 서버는 JDBC URL 이 `serverTimezone=UTC` 여서 DATETIME 이 한국 시각보다 **9시간 이르게**
> 저장돼 있다 (앱 안에서는 다시 9시간 더해 읽어 맞아 보였음). 지금 설정(Asia/Seoul)으로 그 DB 를 읽으면 모든 시각이
> 9시간 이르게 보인다. 예전 데이터를 옮길 때는 DATETIME·TIMESTAMP 컬럼을 `+ INTERVAL 9 HOUR` 로 바꿔 넣는다
> (DATE 컬럼·`scheduled_date`·`diary_date` 는 그대로). 어느 컬럼을 바꿨는지 기록해 두고 한 번만 실행한다.
빈 DB 가 아닌데 `flyway_schema_history` 가 없으면 앱이 기동을 멈춘다 - 엉뚱한 DB 에 마이그레이션하는 사고 방지.

예전처럼 `ddl-auto=update` 로 만들어진 DB 를 살려야 한다면:

- **권장 - 데이터만 옮기기**: 새 서버를 빈 DB 로 띄워 Flyway 가 스키마를 만들게 한 뒤, 예전 DB 에서 데이터만 덤프해 넣는다.
  ```bash
  # 예전 DB 에서 (스키마 제외, 데이터만)
  mysqldump --no-create-info --complete-insert --skip-triggers --single-transaction <예전DB> > data.sql
  # 새 서버: 앱 멈추고 넣기 (시드 테이블 side_effect·avatar_item·mission_definition 은 겹치므로 빼고 덤프하거나 --insert-ignore)
  ```
  컬럼이 달라진 테이블은 오류가 나므로 하나씩 맞춘다. 예전 `HAMALOG_ENCRYPTION_KEY` 를 그대로 써야 한다.
- **baseline**: 예전 스키마가 최신 마이그레이션과 완전히 같다고 확인한 경우에만 `.env` 에
  `FLYWAY_BASELINE_ON_MIGRATE=true`, `FLYWAY_BASELINE_VERSION=<그 버전>` 을 넣고 배포 → 기동되면 다시 `false` 로.
  스키마가 다르면 `ddl-auto=validate` 가 기동을 막는다 (그 오류 메시지가 빠진 컬럼을 알려 준다).

---

## 12. 메모리 예산 (2 GB)

| 구성 | 컨테이너 상한 | 설정 | 로컬 측정(스모크 뒤) |
|------|---------------|------|----------------------|
| app (Spring Boot) | 900M | 힙 60% ≈ 540M, SerialGC, Metaspace ≤ 256M, Tomcat 스레드 50, Hikari 8, /tmp tmpfs ≤ 64M | 약 430~530M |
| mysql 8.4 | 640M | buffer pool 256M, performance_schema 끔, max_connections 40, binlog 끔 | 약 230~280M |
| redis 7.4 | 160M | maxmemory 128mb, **noeviction**, AOF (아래) | 데이터 약 1MB (컨테이너 표시 약 40M 은 파일 캐시 포함) |
| nginx | 64M | | 약 8~17M |
| cloudflared | 96M | | 약 30M |
| OS · Docker | - | | 약 300M |
| **합계** | 상한 ≈ 1.86 G | 스왑 2 GB (swappiness 10) 가 넘칠 때 받침 | **약 1.1~1.2 G** |

상한 합계가 2 GB 에 가까워도 상한은 예약이 아니라 천장이라 평소에는 절반쯤만 쓴다. 한꺼번에 모두 천장에 닿는 일은 드물고,
그때는 스왑이 받친다 (느려질 뿐 죽지 않음). app 이 900M 를 넘으면 그 컨테이너만 OOM 으로 죽고 다시 뜬다.

**Redis 를 `noeviction` 으로 두는 이유**: Redis 에는 캐시가 없고 전부 보안 상태다 (토큰 블랙리스트·세션 폐기·로그인 실패/잠금
(15분)·계정 복구 토큰(5분)·요청 제한). 예전 `volatile-ttl` 은 메모리가 차면 TTL 이 짧은 키부터 지우므로, 요청을 쏟아 메모리를
채우는 것만으로 로그인 잠금·요청 제한·복구 토큰을 지울 수 있었다. `noeviction` 은 아무것도 지우지 않고 대신 꽉 차면 **쓰기가
실패**한다 (`OOM command not allowed`). 키는 모두 TTL 로 사라지고 실사용이 수 MB 라 128mb 면 100배 넘는 여유가 있다.
가끔 확인: `docker compose exec redis sh -c 'REDISCLI_AUTH="$REDIS_PASSWORD" redis-cli info memory' | grep used_memory_human`.
수십 MB 를 넘기 시작하면 원인(키 폭증)을 먼저 보고, 필요하면 maxmemory 와 redis 상한을 같이 올린다.

`docker stats --no-stream` 으로 가끔 확인. app 이 상한에 붙으면 `deploy/docker-compose.yml` 에서 app 상한을 올리고
mysql 버퍼 풀을 줄이는 식으로 조정한다 (같이 올리면 2 GB 를 넘는다).

---

## 13. 유지보수

- **OS 보안 업데이트**: 자동 (unattended-upgrades). 커널 업데이트 후 04:30 에 자동 재부팅 → 컨테이너는 `restart: unless-stopped` 로 다시 뜬다.
- **MySQL·Redis·nginx 패치**: 이미지 태그가 `8.4` · `7.4-alpine` · `1.30-alpine` 이라 받을 때마다 같은 계열의 최신 패치가 온다.
  한 달에 한 번쯤: `cd /opt/hamalog && docker compose pull mysql redis nginx && docker compose up -d`
- **cloudflared**: 버전을 고정했다 (`deploy/docker-compose.yml`). 몇 달에 한 번 [릴리스](https://github.com/cloudflare/cloudflared/releases)를 보고 태그를 올려 커밋.
- **앱 베이스 이미지(JRE)**: `Dockerfile` 의 `FROM eclipse-temurin:21-jre-alpine@sha256:...` 을 digest 로 고정했다 (같은 커밋 = 같은 JRE).
  `.github/dependabot.yml` 이 매주 월요일 digest·Gradle 의존성·compose 이미지(cloudflared·nginx·mysql 8.4·redis 7.4)·Actions
  업데이트 PR 을 `revive/local-dev` 로 연다 (Dependabot 은 main 의 설정 파일을 읽으므로 main 에 머지된 뒤부터 동작).
  손으로 바꿀 때는 `docker buildx imagetools inspect eclipse-temurin:21-jre-alpine | grep -m1 Digest` 값으로 커밋한다.
- **앱 컨테이너 하드닝**: 루트 파일시스템 읽기 전용(`read_only`, 쓰기는 uploads·app-logs 볼륨과 `/tmp` tmpfs 64M 만),
  capability 전부 제거, `no-new-privileges`. jar 는 root 소유 읽기 전용이라 앱 계정으로는 바꿀 수 없다.
- **디스크**: `df -h /`, `docker system df`. 오래된 앱 이미지는 배포 때 최근 몇 개만 남기고 지운다.
- **compose·nginx 설정 변경**: 저장소 `deploy/` 를 고쳐 main 에 머지하면 다음 배포 때 서버로 복사되고 nginx 가 다시 읽는다.
  (`mysql/conf.d` 변경은 `docker compose restart mysql` 이 필요)
- **마이그레이션 추가 전**: 로컬에서 `./scripts/verify-mysql-migrations.sh` (Docker 필요) - 실제 MySQL 에서
  Flyway 적용 · 엔티티 검증 · E2E 를 돌린다. CI(`ci.yml` 의 MySQL Migration Verification)도 같은 검사를 한다.

---

## 14. 문제 해결

| 증상 | 확인 |
|------|------|
| 배포 잡이 `.env 에 채우지 않은 값` 으로 실패 | 서버 `.env` 에서 `<...>` 줄 채우기 |
| `required variable ... is missing` (compose) | `.env` 에 그 변수가 비어 있음 |
| app 이 계속 재시작 | `docker compose logs app` - `Could not resolve placeholder` = 필수 환경변수 누락, `Schema-validation` = DB 와 엔티티 불일치, `Found non-empty schema(s) ... but no schema history table` = 11장 |
| `Access denied for user 'hamalog'` | `.env` 의 `MYSQL_PASSWORD` 를 DB 를 만든 뒤에 바꿈. MySQL 은 처음 볼륨을 만들 때만 비밀번호를 설정한다 → 원래 값으로 되돌리거나 root 로 `ALTER USER` |
| 가입이 `TERMS_VERSION_MISMATCH` | `.env` 의 `TERMS_VERSION` 과 앱의 약관 상수가 다름 |
| 카카오/Apple 로그인만 실패 | `KAKAO_APP_ID` / `APPLE_CLIENT_ID` 가 비었거나 틀림 |
| 모든 요청이 429 | 같은 IP 에서 요청이 많음 (`RATE_LIMIT_*` 조정 후 `docker compose up -d app`) |
| SSH 배포 실패 `ssh: handshake failed` | `DEPLOY_SSH_KEY` 내용·`DEPLOY_USER`·Lightsail 방화벽 22 확인. `host key fingerprint mismatch` 면 지문을 ecdsa 키로 다시 계산 (5-2) |
| app 로그에 `Read-only file system` | 앱이 볼륨·`/tmp` 밖에 쓰려 함 (하드닝, 13장). 그 경로를 볼륨/tmpfs 로 추가하거나 앱 설정을 고친다 |
| 로그인·로그아웃이 500, app 로그에 `OOM command not allowed` | Redis 메모리가 꽉 참 (`noeviction`, 12장). `info memory` 확인 후 키가 왜 늘었는지 본다 |

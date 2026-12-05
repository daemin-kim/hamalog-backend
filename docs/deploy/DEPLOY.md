# 운영 배포 가이드 (AWS EC2 t4g.small + Cloudflare Tunnel, API·웹 한 대)

> 대상: 서버를 처음부터 다시 세우는 사람. 위에서부터 순서대로 따라 하면 된다.
> 구성 파일: `deploy/` (서버의 `/opt/hamalog` 와 같은 구조), 서버 초기 설정: `scripts/server-bootstrap.sh`,
> 배포 워크플로: `.github/workflows/deploy-main.yml` (API), 웹은 앱 저장소(hamalog-app) CI → `deploy/scripts/deploy-web.sh` (15장)

---

## 0. 구성 한눈에

```
앱(iOS·Android) ── https://api.hamalog.shop ──┐
브라우저 ───────── https://hamalog.shop ───────┤   (https://www.hamalog.shop → 301 → https://hamalog.shop)
                                              ▼
Cloudflare (TLS·WAF·DDoS·정적 파일 엣지 캐시)
   │ Cloudflare Tunnel (서버가 바깥으로 연결 - 서버에 열린 웹 포트 없음)
   ▼
AWS EC2 t4g.small 서울 · Ubuntu 24.04 arm64 · 2 GiB ─ /opt/hamalog (docker compose, 프로젝트 이름 hamalog)
   cloudflared ──► nginx:80 ─┬─ Host api.hamalog.shop ─► app:8080 (Spring Boot, prod 프로파일)
                             │                            ├─► mysql:3306 (MySQL 8.4, 볼륨 mysql-data)
                             │                            └─► redis:6379 (Redis 7.4, 볼륨 redis-data)
                             ├─ Host hamalog.shop ──────► /opt/hamalog/web/current (웹 정적 파일, 15장)
                             ├─ Host www.hamalog.shop ──► 301 https://hamalog.shop
                             └─ 그 밖(127.0.0.1 등) ────► 헬스체크만, 나머지 404
   업로드 이미지: 볼륨 uploads · 앱 로그: 볼륨 app-logs · 백업: /opt/hamalog/backups · 웹 릴리스: /opt/hamalog/web/releases
```

- 비밀값은 **서버의 `/opt/hamalog/.env` 에만** 있다. GitHub 에는 SSH 접속 정보만 둔다 (백엔드·앱 저장소 같은 값).
- main 에 push 하면 GitHub Actions 가 테스트 → 이미지 빌드(`ghcr.io/daemin-kim/hamalog-backend:<커밋 SHA>`, `latest`) →
  SSH 로 서버에서 `/opt/hamalog/scripts/deploy.sh <SHA>` 실행 → 헬스체크, 실패하면 **이전 이미지로 자동 롤백**.
- 웹(hamalog.shop)은 앱 저장소 CI 가 Expo 웹 export 를 tarball 로 올려 `deploy-web.sh` 로 바꾼다 (15장). API 배포와 서로 독립.
- DB 스키마는 Flyway(`src/main/resources/db/migration`)만 바꾼다. 앱은 `ddl-auto=validate` 로 검증만 한다.
- **시간대는 Asia/Seoul 하나**: JVM 기본 시간대·Clock 은 `HAMALOG_TIME_ZONE`(= `hamalog.time-zone`, 기본 Asia/Seoul),
  JDBC URL 은 `connectionTimeZone=Asia/Seoul&forceConnectionTimeZoneToSession=true`, MySQL 은 `default-time-zone='+09:00'`.
  DB 의 DATETIME 값은 한국 시각 그대로 저장된다. JDBC 시간대가 JVM 과 다르면(예전 `serverTimezone=UTC`) 모든 시각이
  9시간 밀려 저장되므로 앱이 기동 때 DB 시각과 JVM 시각을 비교해 30분 이상 다르면 **기동을 멈춘다**
  (`DatabaseTimeZoneVerifier`). 로그에 "DB 시각 … JVM 시각 … 다릅니다" 가 보이면 URL 의 시간대를 고친다.

### 서버 (2026-12 결정: AWS EC2 t4g.small)

기존 AWS 계정·서울 리전의 **EC2 t4g.small** (Graviton arm64, 2 vCPU·2 GiB, Ubuntu 24.04, gp3 20 GB, 보안 그룹 SSH 만,
CPU 크레딧 **표준**) 한 대에 API 와 웹을 같이 둔다. 앱 이미지는 **amd64·arm64 멀티 아키텍처**로 올라가므로(`deploy-main.yml`)
compose 설정(2 GB 기준)을 그대로 쓴다. arm64 로 이 스택을 로컬(Apple Silicon)에서 확인했다: 2026-12-01 API 기동·health UP,
2026-12-05 API + 웹 한 스택(15장 '리허설').
멀티 아키텍처 빌드가 main 에 들어가기 **전** 커밋의 이미지(와 지금 GHCR 의 `latest`)는 amd64 뿐이라 arm64 서버에서는 받을 수 없다
(`deploy.sh` 가 pull 에서 멈추고 아무것도 바꾸지 않는다) → 첫 배포·롤백은 그 뒤 커밋으로만.

다른 서버로 할 때 (같은 compose·스크립트, 1장만 다르다):
- **AWS Lightsail 2 GB** (amd64 플랜, 서울): 블루프린트 OS 전용 → Ubuntu 24.04, 네트워크 **듀얼 스택**(IPv6 전용은 GHCR 에서 이미지를 못 받음).
  만든 뒤 고정 IP 연결(연결된 동안 무료), 인스턴스 방화벽에서 **HTTP(80) 규칙 삭제**(SSH 22 만, IPv6 도), 자동 스냅샷 켜기.
  SSH 키는 리전 기본 키 `LightsailDefaultKey-ap-northeast-2.pem`.
- **OCI Always Free Ampere A1** (arm64, 최대 2 OCPU·12 GB 무료, 홈 리전 서울로 가입 - 가입 뒤 못 바꿈): A1 은 "Out of host capacity" 로
  만들기가 자주 실패하고(서울은 가용 영역 1개 → 잠시 뒤 재시도), 7일 동안 CPU·네트워크·메모리 사용률(95 백분위)이 모두 20% 미만이면
  유휴로 보고 회수될 수 있다 (유료 계정 전환 시 Always Free 한도 안은 계속 무료). OCI Ubuntu 이미지에는 SSH 22 만 여는 iptables 규칙이
  들어 있고, Oracle 은 **UFW 를 쓰지 말라**고 한다(부트 볼륨 접속 규칙이 지워져 재부팅 실패 가능) → `server-bootstrap.sh` 가 이 규칙을 감지하면
  ufw 를 설치·사용하지 않는다. 그 규칙을 다시 읽으면(`iptables-restore`, netfilter-persistent 재시작) Docker 규칙이 지워지므로
  그 뒤엔 `sudo systemctl restart docker`. 12 GB 를 쓰는 메모리 설정은 아직 없다 (옮길 때 정한다).

---

## 1. EC2 인스턴스 만들기 (AWS 콘솔, 소유자)

콘솔 오른쪽 위 리전을 **아시아 태평양(서울) ap-northeast-2** 로 바꾼 뒤 **EC2 → 인스턴스 → 인스턴스 시작** (메뉴 이름은 바뀔 수 있음)

| 항목 | 선택 |
|------|------|
| 이름 | `hamalog-prod` |
| AMI | 빠른 시작 → **Ubuntu** → **Ubuntu Server 24.04 LTS (HVM), SSD Volume Type**, 아키텍처 **64비트(Arm)** |
| 인스턴스 유형 | **t4g.small** (2 vCPU · 2 GiB). 아키텍처가 Arm 이어야 목록에 나온다 |
| 키 페어 | **새 키 페어 생성**: 이름 `hamalog-prod`, 유형 **ED25519**, 형식 **.pem** → 내려받은 `hamalog-prod.pem` 을 잃지 않게 보관 (다시 받을 수 없다) |
| 네트워크 설정 → 편집 | VPC·서브넷 기본값, **퍼블릭 IP 자동 할당: 활성화** |
| 방화벽(보안 그룹) | **보안 그룹 생성**, 이름 `hamalog-prod-ssh`. 규칙은 **SSH · TCP 22 · 소스 유형 '위치 무관'(0.0.0.0/0)** 하나만. "인터넷에서 HTTPS/HTTP 트래픽 허용" 체크는 **둘 다 끈다** |
| 스토리지 | **20 GiB · gp3** (IOPS 3000 · 처리량 125 그대로). 고급 → 암호화됨 **예** (기본 키 `aws/ebs`) |
| 고급 세부 정보 → **크레딧 사양** | **표준(Standard)**. T 계열 기본값 '무제한(Unlimited)'은 기준선을 넘겨 쓴 CPU 를 과금한다 |
| 고급 세부 정보 → 종료 방지 | **활성화** (실수로 '종료'하면 디스크째 사라진다) |
| 고급 세부 정보 → 메타데이터 | 기본값 그대로 (V2 only, 토큰 필요) |

- 웹 트래픽은 터널(서버가 바깥으로 여는 연결)로만 들어오므로 80/443 을 열지 않는다. SSH 는 GitHub Actions(백엔드·앱 저장소)가
  배포에 쓰므로 '위치 무관'으로 둔다 (Ubuntu AMI 는 비밀번호 로그인이 꺼져 있고 키로만 접속된다).
- **CPU 크레딧(표준)**: t4g.small 기준선은 vCPU 당 20% (둘 합쳐 CPU 0.4개 분). 크레딧이 남아 있으면 그 위로 올라가고, 바닥나면 기준선으로
  떨어진다 (과금 없음). 새 인스턴스는 크레딧이 거의 없이 시작해 시간이 지나며 쌓이므로 **첫 설치·첫 배포는 느릴 수 있다**
  (헬스체크 유예 300초는 리허설의 0.4 CPU 기동 164초를 받도록 잡은 값, 9장). 잔액: 인스턴스 → 모니터링 → `CPUCreditBalance`.

만든 뒤:

1. **(선택) 탄력적 IP**: EC2 → 네트워크 및 보안 → 탄력적 IP → **탄력적 IP 주소 할당** → 작업 → **연결** → 인스턴스 `hamalog-prod`.
   없으면 인스턴스를 **중지 → 시작**할 때 공인 IP 가 바뀐다 (재부팅은 그대로) → 두 저장소의 `DEPLOY_HOST` 를 고쳐야 한다
   (호스트 키는 디스크에 있어 `DEPLOY_SSH_FINGERPRINT` 는 그대로). 공인 IPv4 는 탄력적 IP 든 자동 할당이든 시간당 요금이 붙는다
   (탄력적 IP 를 연결하면 자동 할당 IP 를 대신하므로 하나 분). 이 IP 를 아래 `<서버IP>` 로 쓴다.
2. **예산 알림**: 결제 및 비용 관리 → 예산(Budgets) → **예산 생성** → 템플릿 사용(간소화) → **월별 비용 예산** → 금액(예: 30 USD)·알림 받을
   이메일 → 생성. 실제·예상 비용이 기준을 넘으면 메일이 온다. 요금은 콘솔 가격표·Cost Explorer 로 확인한다 (여기 적지 않는다 - 바뀐다).
3. **(선택) 디스크 스냅샷**: EC2 → Elastic Block Store → **수명 주기 관리자** → 정책 생성 → EBS 스냅샷 정책, 대상 리소스 **인스턴스**,
   대상 태그 `Name = hamalog-prod`, 매일 1회 · 7개 보관. 서버째 되살리는 용도 (용량만큼 과금). 앱 데이터 백업은 10장이 따로 한다.

접속 확인 (Mac):

```bash
chmod 600 ~/Downloads/hamalog-prod.pem
ssh -i ~/Downloads/hamalog-prod.pem ubuntu@<서버IP>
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
웹 릴리스 폴더 `/opt/hamalog/web/releases` (배포 계정 `ubuntu` 소유 - 웹 배포가 sudo 없이 쓴다) ·
`.env` 생성(DB·Redis 비밀번호는 무작위로 채움) · 자동 보안 업데이트(필요 시 04:30 재부팅) · ufw(SSH 만) · 매일 03:30 백업 cron.
(이미지에 iptables 규칙이 있는 OCI Ubuntu 에서는 ufw 대신 그 규칙을 그대로 둔다 - 0장 '다른 서버로 할 때')

끝나면 채워야 할 `.env` 항목을 출력한다. 다음 단계에서 채운다.

> 이 변경(웹) 전에 부트스트랩한 서버라면 저장소를 `git pull` 하고 한 번 더 실행한다 (`/opt/hamalog/web` 을 배포 계정 소유로 만든다).
> 그 전에 compose 가 먼저 뜨면 Docker 가 `/opt/hamalog/web` 을 root 소유로 만들어 `deploy-web.sh` 가 "쓸 수 없습니다" 로 멈춘다.

---

## 3. Cloudflare Tunnel

[Cloudflare Zero Trust](https://one.dash.cloudflare.com/) → **Networks → Tunnels** (메뉴 이름은 바뀔 수 있음)

**기존 터널을 그대로 쓰는 경우** (예전 서버에서 쓰던 터널)
1. 터널 선택 → 편집(Configure) → 커넥터 설치 화면의 명령에서 `--token` 뒤 긴 문자열(`eyJ...`)을 복사.
   (예전 서버의 커넥터는 죽어 있으므로 새 서버의 커넥터가 대신 붙는다.)
2. **Public Hostname** 탭(화면에 따라 'Published application routes')에서 아래 표의 세 이름이 모두 **`HTTP` · `nginx:80`** 인지 확인,
   없으면 추가하고 다르면 고친다.

**새로 만드는 경우**
1. **Create a tunnel** → 종류 **Cloudflared** → 이름 `hamalog-prod` → 저장.
2. 설치 환경 선택 화면에서 **Docker** 를 고르면 `docker run ... --token eyJ...` 명령이 나온다. **토큰만 복사** (명령은 실행하지 않음 - 컨테이너는 compose 가 띄운다).
3. **Public Hostname 추가** - 아래 세 개 (Path 는 모두 비움):

| Subdomain | Domain | Service Type | URL | 용도 |
|-----------|--------|--------------|-----|------|
| `api` | `hamalog.shop` | HTTP | `nginx:80` | API (앱·웹이 부른다) |
| (비움) | `hamalog.shop` | HTTP | `nginx:80` | 웹 |
| `www` | `hamalog.shop` | HTTP | `nginx:80` | nginx 가 https://hamalog.shop 으로 301 |

- 저장하면 Cloudflare 가 DNS 에 터널 CNAME(프록시 켜짐)을 만든다. 같은 이름의 A·AAAA·CNAME 레코드가 이미 있으면
  "이미 레코드가 있음" 오류가 난다 → DNS 에서 그 레코드를 지우고 다시 저장. apex(`hamalog.shop`)도 CNAME 평탄화로 된다.
- 추가 설정(Additional application settings)의 **HTTP Host Header 는 비워 둔다**. nginx 가 원래 Host 로 API·웹을 나눈다
  (모르는 Host 는 404 JSON - 이름을 하나 더 붙이면 `deploy/nginx/*.conf` 에도 넣어야 한다).
- Cloudflare 대시보드 → `hamalog.shop` → SSL/TLS → Edge Certificates → **Always Use HTTPS 켬**. nginx 는 터널에서 http 로만 받으므로
  http:// 로 온 요청을 https 로 돌리는 일은 Cloudflare 가 한다.
- 캐시는 기본 설정 그대로 둔다: Cloudflare 는 js·css·woff2·png 등을 nginx 가 준 `Cache-Control`(해시 파일 1년 immutable)대로 엣지에
  두고 HTML 은 두지 않는다 → 웹 배포 뒤 캐시 비우기(Purge)는 필요 없다.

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
| `HAMALOG_ENCRYPTION_KEY` | 위에서 만든 값 2 - **잃어버리면 저장된 개인정보(휴대폰·생년월일·마음일기 내용 등)를 영영 못 읽는다**. 백업도 이 키로만 복원된다. 앱은 처음 기동 때 DB 에 이 키의 지문을 기록하고, 그 뒤로는 다른 키로 뜨지 않는다 (10장 '암호화 키') |
| `GOOGLE_CLIENT_IDS` | Google 로그인(`POST /oauth2/google/token`)이 받을 ID 토큰 `aud` = Google Cloud Console → API 및 서비스 → 사용자 인증 정보의 **OAuth 2.0 웹 클라이언트 ID** (`…apps.googleusercontent.com`, 비밀 아님). 쉼표로 여러 개 (네이티브 앱을 붙일 때 그 클라이언트 ID 를 더한다). 그 웹 클라이언트의 **승인된 JavaScript 원본**에 `https://hamalog.shop` 이 있어야 한다. 비우면 Google 로그인만 `503 GOOGLE_LOGIN_NOT_CONFIGURED` |
| `TERMS_VERSION` | `v2` (앱의 약관 상수와 같아야 함) |
| `ALLOWED_ORIGINS` | 기본 `https://hamalog.shop,https://api.hamalog.shop` 그대로 (웹 앱이 API 를 부르는 Origin. 빼면 웹의 모든 API 호출이 CORS 403) |
| `MYSQL_PASSWORD`, `MYSQL_ROOT_PASSWORD`, `REDIS_PASSWORD` | 부트스트랩이 이미 무작위로 채움 - 그대로 |
| 나머지 | `deploy/.env.example` 의 설명대로. 기본값 그대로 써도 된다 |

`<...>` 가 하나라도 남아 있으면 배포 스크립트가 멈추고 그 줄을 알려 준다.

**`.env` 전체를 서버 밖(비밀번호 관리자 등)에도 보관한다.** `cat /opt/hamalog/.env` 로 보고 복사.
서버를 잃어도 이 값과 백업만 있으면 복구할 수 있다.

> 예전 서버의 DB 를 살려서 옮기거나(11장) 백업에서 복원할 때(10장)는 그때의 `HAMALOG_ENCRYPTION_KEY` 를 그대로 써야 한다.
> 이번처럼 새 DB 로 시작하면 새 키를 만든다.

---

## 5. GitHub 설정

### 5-1. 배포 전용 SSH 키

Mac 에서:

```bash
ssh-keygen -t ed25519 -f ~/.ssh/hamalog_deploy -C "github-actions@hamalog" -N ""
# 공개 키를 서버에 등록
cat ~/.ssh/hamalog_deploy.pub | ssh -i ~/Downloads/hamalog-prod.pem ubuntu@<서버IP> 'cat >> ~/.ssh/authorized_keys'
# 새 키로 접속되는지 확인
ssh -i ~/.ssh/hamalog_deploy ubuntu@<서버IP> 'docker compose version'
```

### 5-2. Repository Secrets

백엔드 저장소(hamalog-backend) → Settings → Secrets and variables → Actions → **New repository secret**.
앱 저장소(hamalog-app)의 웹 배포도 **같은 네 값**(`DEPLOY_*`)을 쓴다 (15장).

| 이름 | 값 | 필수 |
|------|-----|------|
| `DEPLOY_HOST` | `<서버IP>` (탄력적 IP. 없으면 퍼블릭 IPv4 - 중지·시작하면 바뀜) | ✅ |
| `DEPLOY_USER` | `ubuntu` | ✅ |
| `DEPLOY_SSH_KEY` | `cat ~/.ssh/hamalog_deploy` 의 **전체 내용** (`-----BEGIN OPENSSH PRIVATE KEY-----` 부터 끝까지) | ✅ |
| `DEPLOY_SSH_FINGERPRINT` | 서버 **ECDSA** 호스트 키 지문 `SHA256:...` (아래 명령) | 선택 (넣으면 중간자 공격 방지) |
| `CODECOV_TOKEN` | (기존 그대로, CI 커버리지 업로드용) | CI |

지문은 이미 믿을 수 있는 접속(1장의 키 페어)으로 **서버 안에서** 읽는다:

```bash
ssh -i ~/Downloads/hamalog-prod.pem ubuntu@<서버IP> \
  'ssh-keygen -lf /etc/ssh/ssh_host_ecdsa_key.pub' | awk '{print $2}'
```

ed25519 가 아니라 **ecdsa** 인 이유: 배포 액션(appleboy/ssh-action v1.2.5 → drone-ssh 1.8.2, Go `x/crypto/ssh`)은 호스트 키를
ECDSA → RSA → ED25519 순으로 고르고, Ubuntu 24.04 는 세 가지를 다 갖고 있어 ECDSA 키로 접속한다. ed25519 지문을 넣으면
`ssh: handshake failed: ssh: host key fingerprint mismatch` 로 배포가 실패한다.

이미지 푸시는 워크플로의 `GITHUB_TOKEN` 이 하므로 따로 토큰이 필요 없다.

예전 self-hosted 배포에서 쓰던 `DB_*`, `MYSQL_ROOT_PASSWORD`, `JWT_*`, `KAKAO_*`, `APPLE_*`, `HAMALOG_ENCRYPTION_KEY`,
`SPRING_DATA_REDIS_PASSWORD`, `CLOUDFLARE_TUNNEL_TOKEN` 시크릿은 더 이상 쓰지 않는다 → 삭제해도 된다.

### 5-3. (선택) production 환경 보호

워크플로가 `production` 환경을 쓴다. Settings → Environments → production 에서 "Required reviewers" 를 켜면
배포 전에 승인 버튼을 눌러야 진행된다.

---

## 6. 첫 배포

1. GitHub → **Actions → Deploy to server → Run workflow** (branch `main`, image_tag 비움)
   또는 main 에 push.
2. `Test · Build · Push image` → `Deploy to server` 순서로 진행된다 (보통 5~8분).
   첫 기동 때 Flyway 가 V1..최신 마이그레이션을 빈 DB 에 적용한다.
3. 이미지 패키지 `ghcr.io/daemin-kim/hamalog-backend` 는 예전 배포 때 만든 것이 이미 있고 **Public** 이다
   (2026-11-30 확인: 로그인 없이 받아짐). 서버는 배포 잡의 토큰으로도 로그인하므로 비공개로 바꿔도 된다.
   - 빌드 잡이 `denied: permission_denied: write_package` 로 실패하면: GitHub 프로필 → Packages → hamalog-backend →
     Package settings → **Manage Actions access** 에 이 저장소가 **Write** 로 있는지 확인.
   - 그 패키지의 `latest` 는 첫 배포 전까지 **예전 서버 시절 이미지**다. 첫 배포 전에 서버에서 손으로
     `docker compose up -d` 하지 말고, 꼭 워크플로(또는 `./scripts/deploy.sh <SHA>`)로 띄운다.

웹(hamalog.shop)은 이 워크플로가 올리지 않는다 - 앱 저장소 CI 또는 손으로 `deploy-web.sh` (15장). 올리기 전까지 hamalog.shop 은 404.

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
curl -sI https://hamalog.shop/ | grep -iE '^(HTTP|cache-control)'      # 200 · no-cache (웹 릴리스를 올린 뒤, 15장)
curl -sI https://www.hamalog.shop/login | grep -i '^location'          # https://hamalog.shop/login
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
`deploy.sh` 가 직전 이미지 태그로 되돌리고 워크플로를 실패로 표시한다. 단 앱이 암호화 키 불일치로 멈췄으면(종료 코드 78) 첫 종료에서
바로 실패로 끝나고 되돌리지 않는다 (10장 '암호화 키'). 로컬 리허설(2026-11-30) 기준: 뜨다가 죽는 이미지는
약 25초 만에 감지해 45초 안에 복구. 떠 있지만 헬스체크가 계속 실패하는 이미지는 헬스체크 유예 + 4회 실패(약 50초) 뒤 감지
(유예 180초였던 리허설에서 231초, 지금 유예 300초면 약 6분). 그동안 앱 요청은 503 JSON (`SERVICE_UNAVAILABLE`, `Retry-After: 10`).

> **CPU 크레딧**: t4g.small(크레딧 표준)은 버스트형이라 CPU 크레딧이 바닥나면 기준선(CPU 0.4개 분)으로 떨어진다. 리허설에서 앱 기동이
> CPU 1개 40초, 0.4개 164초였다. 배포가 "healthy 가 되지 않았습니다" 로 실패하는데 앱 로그에 오류가 없으면 EC2 콘솔 → 인스턴스 →
> 모니터링 → **CPU 크레딧 잔액(CPUCreditBalance)** 을 보고, 바닥이면 회복된 뒤 다시 배포한다 (헬스체크 유예 300초는 0.4 CPU 기동도
> 받도록 잡은 값. Lightsail 은 지표 → CPU 버스트 용량).

**수동 (권장)**: GitHub → Actions → Deploy to server → Run workflow → `image_tag` 에 되돌릴 커밋의 **전체 SHA**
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

> 2026-12-01 로컬 복구 훈련(이 compose 스택 그대로, 터널만 제외)으로 아래 절차를 검증했다: ① MySQL 볼륨·사진 삭제 → 복원,
> ② 서버 통째 재구성(빈 볼륨 + 같은 `.env`) → 복원, ③ 다른 암호화 키로 복원. ①②는 회원 2명·사진·일기·복용 기록 등
> API 응답 21개, 테이블 25개 행 수, 사진 sha256 이 백업 시점과 모두 같았다.

### 자동 백업

- 매일 03:30 `/opt/hamalog/scripts/backup.sh` → `/opt/hamalog/backups/` (로그 `backups/backup.log`, 7일 지난 것은 자동 삭제)
  - `mysql-YYYYmmdd-HHMM.sql.gz`: mysqldump `--single-transaction --databases hamalog` (앱을 멈추지 않음, `flyway_schema_history` 포함).
    첫 줄에 그때 쓰던 암호화 키의 지문 `-- hamalog-backup ts=… key-sha256=<16자>` (키가 아니라 SHA-256 앞 16자)
  - `uploads-YYYYmmdd-HHMM.tar.gz`: 약 사진 (`uploads` 볼륨). app 이 멈춰 있거나 재시작을 반복 중이어도 일회용 컨테이너로 읽는다
  - 덤프가 끝까지 기록됐는지(`-- Dump completed`)·tar 가 읽히는지 확인한 파일만 남긴다
- 손으로 바로: `/opt/hamalog/scripts/backup.sh` (훈련 데이터 기준 1초, 덤프 12K)
- 잘 돌고 있는지 (실패해도 알림이 없다 - 한 달에 한 번):
  `ls -lt /opt/hamalog/backups | head -5`, `tail -5 /opt/hamalog/backups/backup.log`

**백업에 들어 있는 것**: 휴대폰·생년월일·마음일기 내용·증상 메모는 암호문이지만 **이름·닉네임·이메일·약 이름·병원·메모·
복용 기록·직접 입력한 증상 이름은 평문**이다 (덤프에서 확인). 건강 정보이므로 서버 밖 사본은 암호화된 디스크(FileVault 를 켠 Mac 등)에
두고, `.env`(암호화 키)와 같은 곳에 두지 않는다.

**서버 밖 사본**: 서버 안 백업은 서버 디스크와 같이 사라진다.
- EC2 수명 주기 관리자 스냅샷 (1장 '만든 뒤' 3, 켰다면 매일 · 7개) - 서버째 되살린다. **켜져 있는지 콘솔에서 확인**
  (Lightsail 이면 자동 스냅샷)
- 웹 릴리스(`/opt/hamalog/web`)는 백업하지 않는다 - 앱 저장소 CI 를 다시 돌리면 다시 올라간다 (15장)
- 가끔(일주일에 한 번쯤) Mac 으로 DB·사진 둘 다:

```bash
mkdir -p ~/Backups/hamalog && chmod 700 ~/Backups/hamalog
scp -i ~/.ssh/hamalog_deploy 'ubuntu@<서버IP>:/opt/hamalog/backups/{mysql,uploads}-*' ~/Backups/hamalog/
```

### 복원 - `scripts/restore.sh`

```bash
cd /opt/hamalog
ls -lt backups | head                      # 되돌릴 시점 고르기 (mysql-·uploads- 같은 시각 짝)
./scripts/restore.sh backups/mysql-20261201-0330.sql.gz backups/uploads-20261201-0330.tar.gz        # 검사만, 바꾸지 않음
./scripts/restore.sh --yes backups/mysql-20261201-0330.sql.gz backups/uploads-20261201-0330.tar.gz  # 실제 복원
```

스크립트가 하는 일:

1. 파일 검사(gzip·`-- Dump completed`·tar·DB 이름), 덤프의 키 지문과 지금 `.env` 의 `HAMALOG_ENCRYPTION_KEY` 지문 비교 - **다르면 멈춘다**
   (`ALLOW_KEY_MISMATCH=1` 로 넘겨도 앱이 기동 때 같은 비교를 해서 뜨지 않는다 - 아래 '암호화 키')
2. `docker compose up -d --wait mysql` - MySQL 볼륨을 새로 만든 직후라도 초기화가 끝날 때까지 기다린다
3. 지금 DB 를 `backups/pre-restore-<시각>.sql.gz` 로 한 번 더 남긴다 (백업을 잘못 골랐으면 이 파일로 다시 restore.sh)
4. app 중지 → `DROP DATABASE` → 덤프 적재 → `docker compose up -d app` → healthy 대기 (Flyway 검증·Hibernate 검증·암호화 키 지문 확인 통과).
   키 때문에 뜨지 않으면 그 안내를 같이 출력한다
5. 사진 풀기 (백업에 있는 파일은 덮어쓰고, 백업 뒤에 올라온 파일은 남는다 - 쓰이지 않는 파일일 뿐)

그동안 앱 요청은 nginx 의 503 JSON(`SERVICE_UNAVAILABLE`). 훈련 기준(맥, 데이터 작음) 스크립트 전체 20~54초
(MySQL 볼륨 새로 만들기 6~22초, 적재 1~2초, 앱 기동 12~29초). 데이터가 커지면 적재 시간만 늘어난다. CPU 크레딧이 바닥이면 앱 기동이 몇 분 걸릴 수 있다 (9장).

예전 문서의 명령(`stop app` → 적재 → `start app`)에서 바뀐 이유 (훈련에서 확인):

- MySQL 볼륨을 새로 만든 직후 바로 적재하면 `ERROR 2002 Can't connect to local MySQL server through socket` (초기화 중).
  타이밍에 따라 초기화용 임시 서버에 붙으면 적재 도중 서버가 재시작돼 일부만 들어갈 수 있다 → `--wait`
- 덤프에는 `DROP DATABASE` 가 없다 (`CREATE DATABASE IF NOT EXISTS` + 테이블별 DROP/CREATE). 그래서 덤프에 없는 테이블
  (백업 뒤 배포의 마이그레이션이 만든 것)이 남는데 `flyway_schema_history` 만 예전으로 돌아가, 다음 배포에서 그 마이그레이션이
  '이미 있는 테이블' 로 실패한다 → 지우고 넣는다. 지워도 `hamalog` 계정 권한은 남는다
- `docker compose start`/`restart` 는 `.env` 를 다시 읽지 않는다 → `up -d app`
- 앱은 꼭 다시 띄운다: 덤프가 지금 이미지보다 옛 스키마면 Flyway 는 기동 때만 남은 마이그레이션을 적용한다.
  (같은 버전 덤프는 앱을 켠 채 넣어도 재시작 없이 바로 반영됐다 - 앱이 DB 내용을 캐시하지 않음. 그래도 적재 중 요청이
  반쯤 지워진 테이블을 보므로 멈추고 한다)

<details>
<summary>스크립트 없이 손으로 (같은 순서, 훈련에서 그대로 실행해 확인)</summary>

```bash
cd /opt/hamalog
B=backups/mysql-20261201-0330.sql.gz
gunzip -c "$B" | head -1      # key-sha256=... 이 아래 값과 같아야 한다 (backup.sh·restore.sh 와 같은 계산: CR·감싼 따옴표를 벗긴 값)
sed -n 's/^HAMALOG_ENCRYPTION_KEY=//p' .env | tail -1 | tr -d '\r' | sed -E "s/^\"(.*)\"\$/\1/; s/^'(.*)'\$/\1/" | tr -d '\n' | sha256sum | cut -c1-16
docker compose up -d --wait mysql
docker compose stop app
{ echo 'DROP DATABASE IF EXISTS `hamalog`;'; gunzip -c "$B"; } \
  | docker compose exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql -uroot'
docker compose up -d --wait app
docker compose exec -T app tar xzf - -C /data/hamalog/images < backups/uploads-20261201-0330.tar.gz
```

</details>

### 복원 뒤 확인

```bash
docker compose ps                                                              # app (healthy)
docker compose exec -T nginx wget -q -O - http://127.0.0.1/actuator/health     # "status":"UP"
docker compose logs app | grep -E 'Successfully validated|up to date'          # Flyway 검증 통과
docker compose logs app | grep 'ENCRYPTION_KEY'                                # "DB 에 기록된 키 지문과 같음 (…)" 또는 "처음 기록합니다"
docker compose logs app | grep -c -E 'Decryption failed|AEADBadTagException'   # 0 이어야 한다 (아래 '암호화 키')
```

그리고 앱에서 본인 계정으로 로그인 → 마음일기 하나 열기(복호화 확인) → 사진 있는 약 열기.
키가 틀리면 이제 앱이 뜨지 않지만(아래 '암호화 키'), 지문 기록 전 데이터 등 확인할 수 없는 경우가 있으므로 **로그인·일기 확인을 빼먹지 않는다**.

### 복원하면 백업 시점으로 돌아가는 것

백업은 하루 한 번이라 **마지막 백업 뒤의 기록은 잃는다** (최대 약 24시간). 그 밖에 훈련에서 확인한 것:

| 백업 뒤에 일어난 일 | 복원 뒤 |
|---|---|
| 새 로그인·토큰 갱신 | 그 refresh token 이 DB 에 없어 갱신이 401 `INVALID_REFRESH_TOKEN` → **다시 로그인** (access token 은 남은 수명 30분 동안 통함) |
| 로그아웃, 토큰 갱신으로 폐기된 예전 refresh token | **다시 살아난다** (발급 7일 안의 것) |
| 비밀번호 변경 | **예전 비밀번호로 돌아간다** |
| 회원 탈퇴·탈퇴 확정 삭제 | **되살아난다** → `audit.log`·앱 로그로 확인해 다시 처리 |
| 프로필·설정 변경, 새 기록 | 백업 시점 값으로 |

백업이 몇 시간 이상 지났거나 그 사이 로그아웃·비밀번호 변경이 있었을 수 있으면, 복원 뒤 모든 기기를 로그아웃시킨다
(사용자는 다시 로그인만 하면 된다, 훈련에서 확인):

```bash
docker compose exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql -uroot "$MYSQL_DATABASE"' <<'SQL'
UPDATE refresh_tokens SET revoked = 1, revoked_at = NOW() WHERE revoked = 0;
UPDATE login_history SET is_active = 0, logout_time = NOW() WHERE is_active = 1;
SQL
```

이미 받은 access token 은 남은 수명(최대 30분) 동안 통한다. 바로 끊으려면 아래 Redis 절의 `JWT_SECRET` 교체를 같이 한다.

### Redis - 백업·복원하지 않는다

Redis 에는 캐시가 없고 수명이 짧은 보안 상태만 있다: `jwt_blacklist:*`(로그아웃한 access token, ≤30분) ·
`session_revoked:*`(끝낸 세션, 31분) · `login_fail:*`/`login_lock:*`(로그인 실패·잠금, 15분) · `account_restore:*`(복구 토큰, 5분) ·
`rate_limit:*` · `csrf:*`, 그리고 TTL 없는 표식 `session_revoked:__marker__`(아래). 회원 데이터·refresh token·세션 목록은 전부 MySQL 에 있다.

- DB 만 복원할 때(Redis 볼륨이 살아 있음)는 그대로 둔다. 지울 필요 없다.
- Redis 가 비면(서버 재구성, `redis-data` 볼륨 삭제, FLUSHDB) 요청 제한·로그인 잠금이 풀리고 복구 링크가 무효가 된다 - 괜찮다.
- 로그아웃·세션 종료 기록(`jwt_blacklist:*`·`session_revoked:*`)도 사라진다. 앱은 Redis 에 종료 기록이 없으면 "살아 있는 세션" 으로 보므로
  예전에는 비기 전 30분 안에 로그아웃한 기기의 access token 이 남은 수명 동안 다시 통했다 (훈련에서 로그아웃한 세션 3개가 모두 다시 200).
  **2026-12 부터 앱이 알아채고 막는다**: `RevokedSessionRegistry` 가 TTL 없는 표식 `session_revoked:__marker__` 를 두고 기동할 때(요청을
  받기 전)와 15초마다 확인해, 없어졌으면 31분(`JWT_EXPIRY` 30분 + 60초) 동안 Redis 에 없는 세션도 DB(`login_history.is_active`)로 확인하고
  표식을 다시 만든다. 표식 값은 다시 만든 쪽이 정한 `만든 시각 UUID` 이고 인스턴스마다 마지막으로 본 값을 기억해서, **값이 바뀌어도**
  (다른 인스턴스가 먼저 빈 것을 보고 다시 만듦) 같은 모드가 되고, 다시 만든 지 31분이 안 된 표식을 처음 보는 인스턴스(그 사이 배포)도
  만든 시각부터 31분 동안 같은 모드다. 요청 중 Redis 를 읽지 못해도(재시작·연결 끊김) 같은 모드로 바꾼다 (다시 붙은 Redis 가 비어 있을 수 있음). 로그아웃·탈퇴는 항상 DB 의 세션도 끝내므로 차단 목록이 사라져도 401 이다 (실제 Redis 로 확인:
  `AuthSecurityVerificationTest`). 로그에 한 번:

  ```
  [WARN ] [] c.H.s.j.RevokedSessionRegistry - [SESSION] Redis 에 표식(session_revoked:__marker__)이 없습니다 - Redis 데이터가 비었습니다
  (서버 재구성·영속성 없는 재시작·FLUSHDB, 또는 이 버전의 첫 기동). 종료된 세션 기록을 잃었을 수 있어 1860초 동안 Redis 에 없는 세션도 DB 로 확인합니다
  ```

  (다른 인스턴스가 먼저 다시 만들었으면 `… 표식(…)이 바뀌었습니다 - 다른 인스턴스가 Redis 가 빈 것을 보고 다시 만들었습니다 …`,
  다시 만든 직후에 뜬 인스턴스는 `… 다시 만든 지 1860초가 안 됐습니다 …`)

  할 일은 없다 (그동안 인증 요청마다 DB 조회가 한 번 는다). 이 기능이 들어간 버전을 처음 배포할 때도 표식이 없어 한 번 나온다.
  남는 틈:
  - 앱이 떠 있는 동안 Redis 가 비면 다음 확인까지 **최대 15초**는 다른 인스턴스·재시작 전에 끝낸 세션이 통할 수 있다
    (같은 앱 프로세스가 끝낸 세션은 메모리로 막는다).
  - DB 도 백업 시점으로 돌렸으면(서버 재구성 + 복원) 백업 뒤에 끝낸 세션은 DB 에서도 살아 있어 막지 못한다 (위 '복원하면 백업 시점으로' 표).
    그 access token 은 남은 수명(최대 30분) 동안 통하고 refresh token 은 DB 에서 다시 살아난다 → 위의 '모든 기기 로그아웃' SQL.
    바로 끊으려면(선택) `.env` 의 `JWT_SECRET` 을 새 값(`openssl rand -base64 32`)으로 바꾸고 `docker compose up -d app`.
    모든 access token 이 401 이 되고 앱이 refresh token 으로 새로 받는다 (사용자는 모름). 로그아웃했던 기기는 refresh 가 막혀 있어 끝난다
    (훈련에서 확인). 서버가 30분보다 오래 내려가 있었으면 그 access token 은 이미 만료돼 필요 없다.

### 암호화 키 (`HAMALOG_ENCRYPTION_KEY`)

복원한 데이터는 **백업 때의 키로만** 읽힌다. 두 겹으로 막는다:

1. restore.sh 가 덤프 첫 줄의 키 지문과 `.env` 키의 지문을 비교해, 다르면 복원 전에 멈춘다.
2. **앱이 기동할 때**(요청을 받기 전) DB 의 `app_setting` 에 기록된 키 지문(`encryption.key-fingerprint`)과 지금 키의 지문을 비교해
   **다르면 뜨지 않는다** (2026-12 부터, `EncryptionKeyVerifier`, V37). 지문 = 키 문자열의 SHA-256 앞 16자로 덤프 머리줄의 `key-sha256=` 과
   같은 계산이다 (키 자체가 아님). 처음 기동할 때 기록되고 mysqldump 에 같이 들어가므로 복원하면 백업 때의 지문으로 돌아간다.
   지문 행이 없는 DB(V37 전 덤프를 복원 등)는 암호화 컬럼(회원 휴대폰·생년월일, 마음일기 본문, 증상 메모)마다 최근 값 5개를
   지금 키로 풀어 보고, 암호문이 있는데 **하나도** 안 풀리면 같은 식으로 멈춘다. 하나라도 풀리면 그 키로 기록하고, 섞인 행이 있으면
   `[ENCRYPTION_KEY] 기존 암호문 N개 중 M개(member.phone_number, …)가 지금 키(지문 …)로 풀리지 않습니다` WARN (값은 남기지 않음).

다른 키로 띄우면 앱은 **종료 코드 78**(EX_CONFIG)로 끝나고, compose 의 `restart: unless-stopped` 때문에 계속 재시작한다.
`deploy.sh` 는 첫 종료에서 바로 실패로 끝나고 **이전 이미지로 롤백하지 않는다** (같은 `.env` 로는 똑같이 멈추거나,
확인이 없던 예전 이미지는 틀린 키로 떠서 데이터를 섞으므로). restore.sh 는 `app 이 healthy 가 아닙니다 (exited 78)` 앞에 키 안내를 출력한다.

> 스크립트가 알아보는 방법 (`deploy/scripts/lib/app-exit.sh`, 2026-12): 새 app 컨테이너를 띄운 직후부터 `docker wait` 로 첫 종료 코드를
> 받아 둔다 - 재시작 정책이 0.1초 만에 다시 띄우면 `docker inspect` 의 `.State.ExitCode` 는 0 으로 돌아가 늦게 보면 알 수 없다.
> 그걸 못 받았으면 멈춰 있는 컨테이너의 `.State.ExitCode`, 그래도 모르면 로그를 변수로 받아 **줄 맨 앞**의 `[ENCRYPTION_KEY_MISMATCH]` 만 본다.
> 예전에는 `docker compose logs app | grep -q ENCRYPTION_KEY_MISMATCH` 였는데 `set -o pipefail` 에서 grep 이 먼저 끝나면 compose 가
> SIGPIPE(141)로 죽어 거짓이 되어(실제 docker 로 10번 중 9번) 키 불일치인데 롤백했고, 줄 중간도 봐서 인증 없는
> `GET /ENCRYPTION_KEY_MISMATCH` 의 404 로그로 그 글자를 심을 수 있었다. 손으로 확인:
> `docker inspect -f '{{.State.Status}} {{.State.ExitCode}} {{.RestartCount}}' "$(docker compose ps -q app)"` - `restarting 78` 은 잠깐만 보이고
> 곧 `running 0` (다음 기동 중)이 된다. 다음 종료를 기다려 보려면 `docker wait "$(docker compose ps -q app)"` → `78`.

`docker compose logs app`:

```
***************************
APPLICATION FAILED TO START
***************************

Description:

[ENCRYPTION_KEY_MISMATCH] 암호화 키(HAMALOG_ENCRYPTION_KEY)가 이 DB 의 개인정보를 암호화한 키와 다릅니다. 기동을 멈춥니다.

  DB 에 기록된 키 지문: 16a000cf1e45ea99 (app_setting 의 encryption.key-fingerprint)
  지금 키의 지문      : 4ced2ce6f43e5cdd (HAMALOG_ENCRYPTION_KEY)
  지문 = 키 문자열의 SHA-256 앞 16자 (키 자체가 아님). 백업 덤프 첫 줄의 key-sha256= 과 같은 계산이다.

이대로 뜨면 health 는 UP 이지만 이메일 로그인이 401, 로그인된 사용자는 모든 API 가 503, 마음일기·데이터 내보내기가 500 이 되고,
그동안 저장되는 기록은 다른 키로 암호화돼 섞인다 (2026-12-01 복구 훈련에서 확인).

Action:

1. 보관해 둔 .env 의 HAMALOG_ENCRYPTION_KEY(지문이 위의 'DB 에 기록된 키 지문' 과 같은 키)를 /opt/hamalog/.env 에 넣고
   cd /opt/hamalog && docker compose up -d app        (restart 로는 .env 가 반영되지 않는다)
   .env 의 키 지문 보기: sed -n 's/^HAMALOG_ENCRYPTION_KEY=//p' .env | tail -1 | tr -d '\r' | sed -E "s/^\"(.*)\"\$/\1/; s/^'(.*)'\$/\1/" | tr -d '\n' | sha256sum | cut -c1-16
2. 키를 일부러 바꾼 것이면 (...): .env 에 HAMALOG_ENCRYPTION_ACCEPT_KEY_CHANGE=true 를 넣고 docker compose up -d app → ...
자세히: docs/deploy/DEPLOY.md 10장 '암호화 키'
```

(지문 행이 없는 DB 에서 기존 암호문이 하나도 안 풀린 경우는 Description 이 "키 지문이 아직 기록되지 않은 DB 입니다 … (GCM 태그 불일치)" 다.)

고치기:

- 보관한 `.env` 중 지문이 'DB 에 기록된 키 지문' 과 같은 키를 넣고 `docker compose up -d app` (`restart` 로는 반영되지 않는다).
  덤프는 이미 들어가 있으므로 restore.sh 를 다시 할 필요는 없다. DB 에 기록된 지문을 직접 보려면:

  ```bash
  docker compose exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql -uroot -N "$MYSQL_DATABASE"' \
    <<<"SELECT setting_value, updated_at FROM app_setting WHERE setting_key = 'encryption.key-fingerprint'"
  ```

- **키를 일부러 바꿀 때**(키 유출 등): 예전 키로 암호화된 휴대폰·생년월일·마음일기·증상 메모는 **영영 읽을 수 없게 된다**
  (재암호화 기능은 없다). `.env` 에 `HAMALOG_ENCRYPTION_ACCEPT_KEY_CHANGE=true` 를 넣고 `docker compose up -d app` → 로그에
  `[ENCRYPTION_KEY] hamalog.encryption.accept-key-change=true - DB 의 키 지문을 … → … 로 바꿉니다` WARN 을 확인 → **그 줄을 지우고**
  다시 `docker compose up -d app`. 켜 둔 채면 기동마다 지우라는 WARN 이 나오고, 다음에 키가 잘못 바뀌어도 막지 못한다.
- 정상 기동 로그: `[ENCRYPTION_KEY] 암호화 키 확인 - DB 에 기록된 키 지문과 같음 (…)` (처음이면 `… 처음 기록합니다: …`).
  키 값·평문은 로그에 남지 않는다 (지문만).
- 키를 넣지 않은 실행(로컬·개발: 기동마다 바뀌는 임시 키)은 DB 에 지문이 있으면 뜨지 않는다 (Description 의 '지금 키: 설정되지 않음',
  종료 코드 78). 그 DB 의 데이터는 실제 키로만 읽히므로 그 키를 넣는다. 버려도 되는 개발 DB 면 `app_setting` 의 지문 행을 지운다.
  accept-key-change 로는 넘어가지 않는다 (임시 키는 기록할 지문이 없다).

확인할 수 없는 경우 (그때의 키를 그대로 기록한다): 지문 행이 없는 DB(이 버전의 첫 기동, V37 전 덤프 복원)에 암호문이 하나도 없을 때
(소셜 가입만 있고 마음일기·증상 메모도 없는 등). 그래서 아래 증상을 알아 둔다 - 2026-12-01 훈련에서 지문 검사를 끄고 다른 키로 띄웠을 때:

- 앱은 정상 기동하고 health 도 UP 이다. 배포도 성공으로 끝난다
- 이메일 로그인: 맞는 비밀번호여도 **401 `UNAUTHORIZED` "인증에 실패했습니다."** (휴대폰·생년월일을 못 읽어서).
  비밀번호 틀림과 구분되지 않고, 10번이면 **429 `LOGIN_TEMPORARILY_LOCKED`** 로 15분 잠긴다.
  로그에는 `[AUTHENTICATION_ERROR] 인증에 실패했습니다.` WARN 한 줄뿐 원인이 보이지 않는다
- 로그인돼 있던 사용자: 인증이 필요한 **모든 API 가 503 `SERVICE_UNAVAILABLE`** (`Retry-After: 5`, 앱은 계속 재시도).
  로그에 `JpaSystemException: Error attempting to apply AttributeConverter` … `Decryption failed` … `AEADBadTagException: Tag mismatch`
- 휴대폰·생년월일이 없는 회원(Google 가입 등): 로그인·약·복용 기록은 되지만 **마음일기·데이터 내보내기가 500 `INTERNAL_ERROR`**
- **그 상태에서 저장된 기록(예: 마음일기)은 틀린 키로 암호화된다.** 올바른 키로 돌린 뒤엔 그 행 때문에 그 회원의 일기 목록 전체가 500
  → 알아차리면 바로 `docker compose stop app`, 올바른 키를 넣고, 틀린 키로 저장된 기록이 있으면 같은 백업으로 restore.sh 를 다시 한다
  (그 사이 기록은 어차피 읽을 수 없다)

잠긴 계정은 15분 뒤 풀리고, 바로 풀려면:

```bash
docker compose exec -T redis sh -c 'export REDISCLI_AUTH="$REDIS_PASSWORD"; redis-cli --scan --pattern "login_*" | xargs -r redis-cli del'
```

### 서버를 통째로 다시 만들 때

- **스냅샷이 있으면**: EC2 스냅샷에서 이미지(AMI)를 만들어 새 인스턴스를 시작하고(1장 설정 그대로) 탄력적 IP 를 옮기면 끝
  (Lightsail 이면 스냅샷에서 새 인스턴스 + 고정 IP 옮기기).
  스냅샷 시각보다 새 백업이 Mac 에 있으면 아래 3~4 로 그 시점까지 올린다.
- **스냅샷이 없으면** (훈련에서 검증한 순서):
  1. 1~3장을 다시 하고 `.env` 는 **보관해 둔 것을 그대로** 넣는다 (특히 `HAMALOG_ENCRYPTION_KEY`. DB·Redis 비밀번호는 새 볼륨이라 새 값이어도 된다).
     키를 잘못 넣으면 빈 DB 라 첫 배포는 그 키로 뜨지만, restore.sh 가 덤프의 키 지문으로 막고, 넘겨도 덤프에 든 지문 때문에 앱이 뜨지 않는다
  2. 첫 배포 (6장). 빈 DB 에 Flyway 가 스키마를 만든다 - 그대로 둔다. 웹은 앱 저장소 CI 를 다시 돌린다 (15장)
  3. 백업을 서버로: `scp -i ~/.ssh/hamalog_deploy ~/Backups/hamalog/{mysql,uploads}-20261201-0330.* ubuntu@<서버IP>:/opt/hamalog/backups/`
  4. `./scripts/restore.sh --yes backups/mysql-… backups/uploads-…` → '복원 뒤 확인'

  새로 마이그레이션된 스키마 위에 덤프를 넣어도 깨끗하게 덮어써진다 (DB 를 지우고 넣는다). 앱 재시작은 스크립트가 한다.
  Redis 는 비어 있다 → 앱이 알아채고 31분 동안 세션을 DB 로 확인한다 (위 Redis 절, 할 일 없음). DB 를 백업 시점으로 돌렸으므로
  내려가 있던 시간이 30분 미만이면 `JWT_SECRET` 교체를 같이 한다 (선택).
  훈련 기준: 빈 서버 첫 배포 46초 + 복원 24초.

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
| nginx | 64M | 웹 정적 파일(릴리스 하나 약 7 MB)도 서빙 | 약 8~17M |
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
- **백업**: 한 달에 한 번 `ls -lt /opt/hamalog/backups | head -5` 로 매일 생기는지 보고, EC2 스냅샷(켰다면)이 쌓이는지 확인.
  가끔 서버 밖(Mac)으로 복사 (10장). 큰 배포(마이그레이션) 직전에는 `./scripts/backup.sh` 를 손으로 한 번.
- **compose·nginx 설정 변경**: 저장소 `deploy/` 를 고쳐 main 에 머지하면 다음 배포 때 서버로 복사되고 nginx 가 다시 읽는다.
  (`deploy/nginx/web.conf` 의 웹 규칙·CSP 도 백엔드 배포로 바뀐다 - 웹 배포는 파일만 바꾼다)
  (`mysql/conf.d` 변경은 `docker compose restart mysql` 이 필요)
- **마이그레이션 추가 전**: 로컬에서 `./scripts/verify-mysql-migrations.sh` (Docker 필요) - 실제 MySQL 에서
  Flyway 적용 · 엔티티 검증 · E2E 를 돌린다. CI(`ci.yml` 의 MySQL Migration Verification)도 같은 검사를 한다.

---

## 14. 문제 해결

| 증상 | 확인 |
|------|------|
| 배포 잡이 `.env 에 채우지 않은 값` 으로 실패 | 서버 `.env` 에서 `<...>` 줄 채우기 |
| `required variable ... is missing` (compose) | `.env` 에 그 변수가 비어 있음 |
| app 이 계속 재시작 | `docker compose logs app` - `Could not resolve placeholder` = 필수 환경변수 누락, `Schema-validation` = DB 와 엔티티 불일치, `Found non-empty schema(s) ... but no schema history table` = 11장, `ENCRYPTION_KEY_MISMATCH` = 아래 줄 |
| 배포·복원 뒤 app 이 계속 재시작(종료 코드 78), 로그에 `APPLICATION FAILED TO START` · 줄 맨 앞 `[ENCRYPTION_KEY_MISMATCH]` | `HAMALOG_ENCRYPTION_KEY` 가 DB 의 데이터를 만든 키와 다름 (복원·`.env` 수정·서버 재구성 뒤). 로그의 두 지문과 Action → 10장 '암호화 키'. deploy.sh 는 종료 코드 78 을 보고 롤백하지 않는다 (`[deploy] … (종료 코드 78). 롤백하지 않습니다.`) |
| `Access denied for user 'hamalog'` | `.env` 의 `MYSQL_PASSWORD` 를 DB 를 만든 뒤에 바꿈. MySQL 은 처음 볼륨을 만들 때만 비밀번호를 설정한다 → 원래 값으로 되돌리거나 root 로 `ALTER USER` |
| 가입이 `TERMS_VERSION_MISMATCH` | `.env` 의 `TERMS_VERSION` 과 앱의 약관 상수가 다름 |
| Google 로그인만 실패 | `503 GOOGLE_LOGIN_NOT_CONFIGURED` = `.env` 의 `GOOGLE_CLIENT_IDS` 가 비었음. `401 GOOGLE_TOKEN_INVALID` 가 모든 사용자에게 나면 `GOOGLE_CLIENT_IDS` 가 웹 앱이 쓰는 클라이언트 ID 와 다름(app 로그에 `[GOOGLE] ID 토큰 거부: aud 불일치`) 또는 서버 시계가 틀림. `502 GOOGLE_API_ERROR`·`504` = 서버에서 `https://www.googleapis.com/oauth2/v3/certs` 로 나가지 못함. 바꾼 뒤 `docker compose up -d app` |
| 웹 Google 버튼이 안 보이거나 콘솔에 `Refused to load … accounts.google.com/gsi/…`·`[GSI_LOGGER]: The given origin is not allowed` | CSP 는 `deploy/nginx/web.conf` (GIS 경로가 열려 있어야 함, 아래 15장). origin 오류는 Google 콘솔의 웹 클라이언트 **승인된 JavaScript 원본**에 `https://hamalog.shop` 이 없음 |
| 모든 요청이 429 | 같은 IP 에서 요청이 많음 (`RATE_LIMIT_*` 조정 후 `docker compose up -d app`) |
| 맞는 비밀번호인데 이메일 로그인이 모두 401 "인증에 실패했습니다", 로그인돼 있던 사용자는 모든 API 503 | `HAMALOG_ENCRYPTION_KEY` 가 데이터를 만든 키와 다름. 보통은 앱이 기동을 멈추지만(위 줄), `HAMALOG_ENCRYPTION_ACCEPT_KEY_CHANGE=true` 로 띄웠거나 확인할 수 없던 경우. 로그에 `Decryption failed`·`Tag mismatch` → 10장 '암호화 키' |
| 마음일기·데이터 내보내기만 500, 로그에 `Decryption failed` | 위와 같은 원인이거나, 틀린 키로 저장된 행이 섞임 (10장) |
| SSH 배포 실패 `ssh: handshake failed` | `DEPLOY_SSH_KEY` 내용·`DEPLOY_USER`·보안 그룹(Lightsail 은 방화벽)의 22 확인. `host key fingerprint mismatch` 면 지문을 ecdsa 키로 다시 계산 (5-2). 탄력적 IP 없이 중지·시작했으면 `DEPLOY_HOST` 가 바뀜 (두 저장소 모두) |
| app 로그에 `Read-only file system` | 앱이 볼륨·`/tmp` 밖에 쓰려 함 (하드닝, 13장). 그 경로를 볼륨/tmpfs 로 추가하거나 앱 설정을 고친다 |
| 로그인·로그아웃이 500, app 로그에 `OOM command not allowed` | Redis 메모리가 꽉 참 (`noeviction`, 12장). `info memory` 확인 후 키가 왜 늘었는지 본다 |
| app 로그에 `[SESSION] Redis 에 표식(session_revoked:__marker__)이 없습니다` | Redis 가 비었음 (재구성·볼륨 삭제·FLUSHDB, 또는 이 버전 첫 기동). 앱이 31분 동안 세션을 DB 로 확인한다 - 할 일 없음 (10장 Redis) |
| app 로그에 `[ENCRYPTION_KEY] hamalog.encryption.accept-key-change=true 가 켜져 있습니다` | 키 교체 뒤 `.env` 의 `HAMALOG_ENCRYPTION_ACCEPT_KEY_CHANGE` 를 지우지 않음 → 지우고 `docker compose up -d app` |
| https://hamalog.shop 이 404 (nginx 기본 404 페이지) | 웹 릴리스가 없음 → `/opt/hamalog/scripts/deploy-web.sh --list`. 앱 저장소 CI 를 돌리거나 손으로 올린다 (15장) |
| `api` 는 되는데 hamalog.shop·www 는 "사이트에 연결할 수 없음"(DNS 없음) 또는 Cloudflare 404 | 터널 Public Hostname 에 그 이름이 없음 (3장 표). 예전 A 레코드가 남아 있으면 지우고 다시 추가 |
| hamalog.shop 이 `{"code":"RESOURCE_NOT_FOUND"…}` JSON 404 | 요청 Host 를 nginx 가 모름 - 터널 이름의 HTTP Host Header 덮어쓰기를 비우거나, 새 이름이면 `deploy/nginx/*.conf` 에 추가 |
| `deploy-web.sh` 가 `… 에 쓸 수 없습니다` | `/opt/hamalog/web` 이 root 소유 (부트스트랩 전에 compose 가 만듦) → `sudo ./scripts/server-bootstrap.sh` 다시 실행 또는 `sudo chown -R ubuntu: /opt/hamalog/web` |
| 웹에서 API 호출이 모두 실패, 브라우저 콘솔에 CORS 오류 | `.env` 의 `ALLOWED_ORIGINS` 에 `https://hamalog.shop` 이 없음 → 넣고 `docker compose up -d app` |
| 웹 콘솔에 `Refused to connect … Content Security Policy` | 앱을 다른 API 주소로 빌드함 → `deploy/nginx/web.conf` 의 CSP `connect-src`·`img-src` 를 그 주소로 (15장) |
| 배포 직후 웹의 몇몇 화면만 "불러오지 못함", 새로고침하면 정상 | 두 번 연달아 배포해 열어 둔 화면의 청크가 current·previous 둘 다에 없음 - 새로고침이면 된다 |

---

## 15. 웹 배포 (hamalog.shop)

API 와 같은 서버·같은 nginx 가 hamalog-app 의 Expo Router 웹 export(정적 파일)를 서빙한다. 백엔드 배포와 따로 움직인다:
앱 저장소 CI 가 tarball 을 올리고 `deploy-web.sh` 로 바꾼다. 서버 쪽 준비는 2장(부트스트랩)·3장(터널 이름 3개)·6장(백엔드 배포 -
`deploy-web.sh`·`nginx/web.conf`·compose 의 웹 마운트가 이때 서버로 간다)으로 끝난다.

### 서버 구조

```
/opt/hamalog/web                       (배포 계정 ubuntu 소유, nginx 컨테이너에는 /srv/hamalog/web 으로 읽기 전용 마운트)
├── releases/
│   ├── 20261205-120000-7344bc45ee6a/   export 하나 (index.html · _expo/static · assets · fonts · favicon.ico · metadata.json)
│   └── 20261206-093000-a1b2c3d4e5f6/
├── current  → releases/20261206-…     nginx 가 서빙하는 릴리스 (상대 경로 링크)
└── previous → releases/20261205-…     바꾸기 직전 릴리스
```

- 링크는 rename 한 번으로 바뀐다 → 요청이 두 릴리스에 걸치지 않고 nginx reload 도 필요 없다 (리허설: 바꾸는 동안 745개 요청 모두 200).
- 최근 3개 릴리스와 current·previous 가 가리키는 것만 남긴다.
- **previous 의 용도**: 배포 전에 웹을 열어 둔 사람은 옛 index.html 을 들고 있어서, 아직 받지 않은 화면의 JS 청크(`_expo/static/js/web/<화면>-<해시>.js`)를
  나중에 요청한다. 새 릴리스에 그 파일이 없으면 nginx 가 previous 에서 찾아 준다 (`_expo/`·`assets/`·`fonts/` 만). 새로고침하면 새 릴리스.

nginx 규칙 (`deploy/nginx/web.conf`):

| 요청 | 응답 |
|------|------|
| `/`, `/login`, `/medication/12` 처럼 확장자 없는 경로 | 파일이 없으면 `index.html` (200, SPA - 화면은 클라이언트 라우터가 고르고, 없는 화면은 앱의 +not-found) |
| 확장자 있는 없는 파일 (`/missing.js`), 없는 해시 파일 | **404** (HTML 을 주지 않는다 - JS 자리에 HTML 이 가면 화면이 깨진다) |
| 이름에 해시가 든 `/_expo/static/**`·`/assets/**`·`/fonts/**` | `Cache-Control: public, max-age=31536000, immutable` |
| `index.html`·확장자 없는 경로 | `no-cache` (매번 ETag 로 확인 → 배포가 바로 보인다) |
| `/favicon.ico`·`/metadata.json` | `public, max-age=3600` |
| `/.env`·`/.git/…`·`*.php` 등 스캔 경로, 숨김 파일 | 404 (`/.well-known/` 은 파일이 있으면 그대로) |
| `www.hamalog.shop/…` | 301 `https://hamalog.shop/…` |

gzip: html·js·css·json·svg·ico. 보안 헤더: `X-Content-Type-Options: nosniff`, `Referrer-Policy: strict-origin-when-cross-origin`,
`X-Frame-Options: DENY`, `Permissions-Policy`(위치·마이크·결제·USB·블루투스·시리얼·MIDI 끔 - 카메라·클립보드·공유는 앱이 써서 둔다),
**`Content-Security-Policy` 적용** (Report-Only 아님 - 운영 번들로 위반 0 확인):

```
default-src 'self'; script-src 'self' https://accounts.google.com/gsi/client;
style-src 'self' 'unsafe-inline' https://accounts.google.com/gsi/style; font-src 'self';
img-src 'self' data: blob: https://api.hamalog.shop; connect-src 'self' https://api.hamalog.shop https://accounts.google.com/gsi/;
frame-src 'self' https://accounts.google.com/gsi/; worker-src 'self' blob:;
object-src 'none'; base-uri 'self'; form-action 'self'; frame-ancestors 'none'
```

> **Google 로그인(Google Identity Services)** 때문에 GIS 경로만 연다 (2026-12) - Google 문서의 CSP 그대로
> ([Content Security Policy](https://developers.google.com/identity/gsi/web/guides/get-google-api-clientid#content_security_policy)):
> `script-src https://accounts.google.com/gsi/client`, `frame-src https://accounts.google.com/gsi/`(버튼·One Tap iframe),
> `connect-src https://accounts.google.com/gsi/`, `style-src https://accounts.google.com/gsi/style`. 다른 Google 주소·`'unsafe-eval'` 은 열지 않는다.
> `frame-src` 는 예전에 `default-src 'self'` 를 따랐으므로 `'self'` 를 같이 둔다. `Cross-Origin-Opener-Policy` 는 보내지 않는다
> (기본값이라 GIS 팝업이 막히지 않는다 - 나중에 넣는다면 Google 이 권하는 `same-origin-allow-popups`). `Referrer-Policy` 는 Google 이
> 권하는 `strict-origin-when-cross-origin` 그대로.

> **API 주소를 바꿔 빌드하면** CSP 의 `connect-src`·`img-src` 도 같이 바꿔야 한다 (안 바꾸면 브라우저가 API 호출을 막는다 - 콘솔에
> `Refused to connect`). 외부 스크립트·글꼴·이미지 주소를 앱에 넣을 때도 마찬가지 (`deploy/nginx/web.conf` → 백엔드 배포).

### 앱 저장소(hamalog-app)가 하는 일

| 항목 | 값 |
|------|-----|
| 라우팅 | `app.json` `expo.web.output = "single"` (SPA - export 결과의 HTML 은 맨 위 `index.html` 하나) |
| API 주소 | 빌드 때 `EXPO_PUBLIC_API_BASE_URL=https://api.hamalog.shop` (번들에 문자열로 박힌다, 비밀 아님) |
| 빌드 | Node 22.13 이상 (`.node-version` 22.17): `npm ci` → `npx expo export --platform web` → `dist/` |
| 묶기 | `tar -C dist -czf hamalog-web-<커밋 SHA 앞 12자>.tar.gz .` (dist 의 **내용** - 맨 위에 `index.html`) |
| 올리기 | `scp` 로 서버 `/tmp/hamalog-web-<sha12>.tar.gz` |
| 바꾸기 | `ssh … /opt/hamalog/scripts/deploy-web.sh /tmp/hamalog-web-<sha12>.tar.gz` (sudo 없이 `DEPLOY_USER` 로), 끝나면 `/tmp` 파일 삭제 |

앱 저장소 → Settings → Secrets and variables → Actions 의 Repository secrets - **백엔드 저장소와 같은 값** (5장):

| 이름 | 값 |
|------|-----|
| `DEPLOY_HOST` | `<서버IP>` |
| `DEPLOY_USER` | `ubuntu` |
| `DEPLOY_SSH_KEY` | `~/.ssh/hamalog_deploy` 개인 키 전체 |
| `DEPLOY_SSH_FINGERPRINT` | 서버 ECDSA 호스트 키 지문 `SHA256:...` (5-2) |

> 같은 키라 앱 저장소 CI 도 서버에 배포 계정(docker 그룹 = 사실상 root)으로 들어간다. 두 저장소의 쓰기 권한·Actions 를 같이 관리한다.

워크플로 예시 (앱 저장소 `.github/workflows/deploy-web.yml` - 앱 저장소가 정한다, 액션 버전은 그쪽 기준으로):

```yaml
name: Deploy web
on:
  push:
    branches: [ main ]
  workflow_dispatch:
concurrency:
  group: deploy-web-production
  cancel-in-progress: false
permissions:
  contents: read
jobs:
  deploy:
    runs-on: ubuntu-latest
    environment:
      name: production-web
      url: https://hamalog.shop
    env:
      EXPO_PUBLIC_API_BASE_URL: https://api.hamalog.shop
    steps:
      - uses: actions/checkout@v7.0.1
      - uses: actions/setup-node@v5
        with:
          node-version-file: .node-version
          cache: npm
      - run: npm ci
      - run: npx expo export --platform web --output-dir dist
      - name: Package
        run: |
          tarball="hamalog-web-${GITHUB_SHA::12}.tar.gz"
          tar -C dist -czf "$tarball" .
          echo "TARBALL=$tarball" >> "$GITHUB_ENV"
      - name: Upload
        uses: appleboy/scp-action@v1.0.0
        with:
          host: ${{ secrets.DEPLOY_HOST }}
          username: ${{ secrets.DEPLOY_USER }}
          key: ${{ secrets.DEPLOY_SSH_KEY }}
          fingerprint: ${{ secrets.DEPLOY_SSH_FINGERPRINT }}
          source: ${{ env.TARBALL }}
          target: /tmp
      - name: Switch release
        uses: appleboy/ssh-action@v1.2.5
        with:
          host: ${{ secrets.DEPLOY_HOST }}
          username: ${{ secrets.DEPLOY_USER }}
          key: ${{ secrets.DEPLOY_SSH_KEY }}
          fingerprint: ${{ secrets.DEPLOY_SSH_FINGERPRINT }}
          envs: TARBALL
          script: |
            set -e
            trap 'rm -f "/tmp/$TARBALL"' EXIT
            /opt/hamalog/scripts/deploy-web.sh "/tmp/$TARBALL"
      - name: Check https://hamalog.shop
        run: |
          html="$(curl -fsS https://hamalog.shop/)"
          [[ "$html" == *'<div id="root">'* ]] || { echo "::error::hamalog.shop 이 앱 index.html 을 주지 않습니다"; exit 1; }
```

### 손으로 올리기 · 되돌리기

```bash
# 서버에서
/opt/hamalog/scripts/deploy-web.sh --list        # 릴리스 목록 (* 지금, - 직전)
/opt/hamalog/scripts/deploy-web.sh --rollback    # 지금보다 하나 이전 릴리스로 (한 번 더 하면 그 전으로)

# Mac 에서 (hamalog-app 폴더, export 를 직접 만들어 올릴 때)
EXPO_PUBLIC_API_BASE_URL=https://api.hamalog.shop npx expo export --platform web
sha=$(git rev-parse --short=12 HEAD); tar -C dist -czf hamalog-web-$sha.tar.gz .
scp -i ~/.ssh/hamalog_deploy hamalog-web-$sha.tar.gz ubuntu@<서버IP>:/tmp/
ssh -i ~/.ssh/hamalog_deploy ubuntu@<서버IP> "/opt/hamalog/scripts/deploy-web.sh /tmp/hamalog-web-$sha.tar.gz; rm -f /tmp/hamalog-web-$sha.tar.gz"
```

`deploy-web.sh` 가 **아무것도 바꾸지 않고 거절**하는 tarball: 맨 위에 `index.html` 이 없음(`dist/` 폴더째 묶음 포함), 절대 경로·`..`,
심볼릭·하드 링크·장치·FIFO (nginx 는 링크를 따라가므로 링크 하나로 서버의 다른 파일이 공개될 수 있다), 빈 파일·tar 아님,
100 MB 초과(`MAX_TARBALL_MB`). 같은 웹 배포가 겹치면 잠금(`/opt/hamalog/web/.deploy-web.lock`)으로 차례를 기다린다.

### 리허설 (2026-12-05, Apple Silicon = t4g 와 같은 arm64)

이 compose 스택(cloudflared 만 빼고 nginx 를 임의 로컬 포트로) + 로컬에서 만든 백엔드 이미지 + hamalog-app `7344bc4` 의 웹 export
(254개 파일, 7.0 MB, tarball 3.9 MB). `deploy-web.sh` 는 Ubuntu 24.04 컨테이너에서 uid 1000(배포 계정 역할)으로 실행.
- Host `hamalog.shop`: `/` · `/medication/12` · `/login?…` · `/report/` → 200 index.html `no-cache` + 보안 헤더·CSP, gzip.
  `entry-<해시>.js`·`[scheduleId]-<해시>.js`·`/fonts/*.woff2`·`.css`·`/assets/**.png|svg` → 200 `immutable` (JS `application/javascript`).
  `favicon.ico`·`metadata.json` → `max-age=3600`. `/missing.js`·없는 해시 파일·`/fonts/` → 404, `/.env`·`/.git/config`·`/wp-login.php` → 404,
  POST → 405, 스캐너 UA → 403. current 가 없으면 404 (첫 웹 배포 전).
- 브라우저(Chromium): CSP 적용 상태로 시작 화면·`/login` 딥 링크 렌더, Pretendard 글꼴 로드, 콘솔 오류·CSP 위반 0. 로그인 시도가
  `https://api.hamalog.shop/auth/login` 으로 가서 401 + `Access-Control-Allow-Origin: https://hamalog.shop`, 화면에 "이메일 또는 비밀번호가 맞지 않아요".
- Host `www.hamalog.shop` → 301 `https://hamalog.shop/…` (경로·쿼리 유지).
- Host `api.hamalog.shop`: health 200 UP, `/actuator`·`/actuator/info` 404, 프리플라이트 `Origin: https://hamalog.shop` → 200 +
  허용 헤더, `https://www.hamalog.shop`·`https://evil.example` → 403. 접근 로그 IP = `CF-Connecting-IP`.
- 모르는 Host(`unknown.example`·`127.0.0.1`·`hamalog.shop.evil.example`) → 404 JSON (`/actuator/health` 는 컨테이너 밖에서 403). nginx 컨테이너 안 `http://127.0.0.1/nginx-health`(compose 헬스체크)·`/actuator/health`(deploy.sh) 정상.
- 릴리스 바꾸기 중 6개 병렬 요청 745개 모두 200, 바꾼 뒤 옛 청크는 previous 에서 200, `--rollback` 두 번·세 번째는 "이전 릴리스 없음"으로 실패,
  정리 후 최근 3개 + current·previous 만 남음. 나쁜 tarball 10종(절대 경로·`..` 2종·심볼릭·하드 링크·FIFO·index 없음·dist 폴더째·tar 아님·빈 파일) 모두 거절.

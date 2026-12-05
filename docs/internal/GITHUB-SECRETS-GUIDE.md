# GitHub Secrets 설정 가이드

> **목적**: GitHub Actions CI/CD 에 필요한 Secrets 정리
>
> **위치**: GitHub Repository → Settings → Secrets and variables → Actions
>
> 전체 배포 절차는 [docs/deploy/DEPLOY.md](../deploy/DEPLOY.md) 를 본다.

---

## 원칙

- **앱 비밀값(DB·Redis 비밀번호, JWT_SECRET, HAMALOG_ENCRYPTION_KEY, 터널 토큰, Google 클라이언트 ID)은 GitHub 에 두지 않는다.**
  운영 서버 `/opt/hamalog/.env` 에만 있다 (템플릿: [deploy/.env.example](../../deploy/.env.example)).
- GitHub 에는 서버에 SSH 로 접속해 배포하는 데 필요한 값만 둔다.
- 이미지 푸시(GHCR)와 서버의 이미지 pull 은 워크플로의 `GITHUB_TOKEN` 으로 한다 (별도 토큰 불필요).

---

## 📋 Secrets 목록

### 배포 (`.github/workflows/deploy-main.yml`)

| Secret Name | 설명 | 예시 값 | 필수 |
|-------------|------|---------|------|
| `DEPLOY_HOST` | Lightsail 고정 IP | `3.38.x.x` | ✅ |
| `DEPLOY_USER` | SSH 계정 | `ubuntu` | ✅ |
| `DEPLOY_SSH_KEY` | 배포 전용 SSH 개인 키 전체 | `-----BEGIN OPENSSH PRIVATE KEY-----...` | ✅ |
| `DEPLOY_SSH_FINGERPRINT` | 서버 호스트 키 SHA256 지문 (중간자 공격 방지) | `SHA256:AbC...` | 선택 |

### CI (`.github/workflows/ci.yml`)

| Secret Name | 설명 | 생성 방법 |
|-------------|------|----------|
| `CODECOV_TOKEN` | Codecov 업로드 토큰 | [Codecov 설정](https://app.codecov.io/gh/{owner}/{repo}/settings) |

### 더 이상 쓰지 않는 Secrets (삭제해도 됨)

예전 self-hosted(Windows) 러너 배포에서 쓰던 값들: `DB_NAME`, `DB_USERNAME`, `DB_PASSWORD`, `MYSQL_ROOT_PASSWORD`,
`JWT_SECRET`, `JWT_EXPIRY`, `JWT_REFRESH_TOKEN_EXPIRY`, `HAMALOG_ENCRYPTION_KEY`, `KAKAO_CLIENT_ID`, `KAKAO_CLIENT_SECRET`,
`KAKAO_REDIRECT_URI`, `KAKAO_APP_ID`, `APPLE_CLIENT_ID`, `SPRING_DATA_REDIS_PASSWORD`, `CLOUDFLARE_TUNNEL_TOKEN`,
`SERVER_HOST`, `SERVER_USER`, `SERVER_SSH_KEY`, `DISCORD_ERROR_WEBHOOK_URL`, `FIREBASE_*`.

---

## 🔧 생성 명령어

```bash
# 배포 전용 SSH 키 (공개 키는 서버 ~/.ssh/authorized_keys 에 추가)
ssh-keygen -t ed25519 -f ~/.ssh/hamalog_deploy -C "github-actions@hamalog" -N ""
cat ~/.ssh/hamalog_deploy        # → DEPLOY_SSH_KEY
cat ~/.ssh/hamalog_deploy.pub    # → 서버 authorized_keys

# 서버 호스트 키 지문 → DEPLOY_SSH_FINGERPRINT
ssh-keyscan -t ed25519 <서버IP> 2>/dev/null | ssh-keygen -lf - | awk '{print $2}'

# (서버 .env 용) JWT_SECRET · HAMALOG_ENCRYPTION_KEY
openssl rand -base64 32
```

---

## ⚠️ 보안 주의사항

1. `.env`, `.env.*` 파일은 커밋하지 않는다 (`deploy/.env.example` 만 예외, 값 없음).
2. 운영 `.env` 는 서버 밖 안전한 곳(비밀번호 관리자)에도 보관한다. 특히 `HAMALOG_ENCRYPTION_KEY` 를 잃으면 암호화된 개인정보를 읽을 수 없다.
3. 배포용 SSH 키는 배포 전용으로 따로 만들고, 사람이 쓰는 키와 섞지 않는다.

---

## 📎 관련 파일

- `deploy/.env.example` - 운영 서버 환경변수 템플릿
- `deploy/docker-compose.yml` - 운영 Docker Compose
- `docker-compose-dev.yml`, `.env.example` - 개발 환경
- `.github/workflows/deploy-main.yml` - 배포 워크플로

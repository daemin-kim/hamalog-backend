#!/usr/bin/env bash
# Hamalog 운영 서버 초기 설정 (AWS Lightsail, Ubuntu 24.04 LTS). 여러 번 실행해도 안전하다.
#
#   git clone https://github.com/daemin-kim/hamalog-backend.git
#   cd hamalog-backend && sudo ./scripts/server-bootstrap.sh
#
# 하는 일:
#   - 시간대 Asia/Seoul, 2 GB 스왑, 커널 메모리 설정 (swappiness 10, overcommit 1 - Redis 권장)
#   - Docker Engine + compose 플러그인 (공식 apt 저장소), 로그 크기 제한, 배포 계정을 docker 그룹에
#   - /opt/hamalog 에 deploy/ 내용 복사 (docker-compose.yml, nginx, mysql, scripts)
#   - .env 가 없으면 템플릿으로 만들고 DB·Redis 비밀번호는 무작위로 채움 (나머지는 직접 채울 값 안내)
#   - 자동 보안 업데이트(unattended-upgrades), ufw (SSH 만 허용), 매일 03:30 백업 cron (7일 보관)
set -euo pipefail

if [[ $EUID -ne 0 ]]; then
  echo "sudo 로 실행하세요: sudo $0" >&2
  exit 1
fi

REPO_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
APP_DIR="/opt/hamalog"
DEPLOY_USER="${DEPLOY_USER:-${SUDO_USER:-ubuntu}}"
SWAP_SIZE="${SWAP_SIZE:-2G}"

log() { printf '\033[1;32m[bootstrap]\033[0m %s\n' "$*"; }
warn() { printf '\033[1;33m[bootstrap]\033[0m %s\n' "$*"; }

[[ -d "$REPO_DIR/deploy" ]] || { echo "저장소의 deploy/ 폴더를 찾지 못했습니다: $REPO_DIR" >&2; exit 1; }
id "$DEPLOY_USER" >/dev/null 2>&1 || { echo "배포 계정이 없습니다: $DEPLOY_USER (DEPLOY_USER=... 로 지정)" >&2; exit 1; }

if [[ -r /etc/os-release ]]; then
  . /etc/os-release
  [[ "${ID:-}" == "ubuntu" ]] || warn "Ubuntu 가 아닙니다 (${PRETTY_NAME:-?}). 계속 진행합니다."
fi

# ---------- 1. 시간대 · 기본 패키지 ----------
log "시간대 Asia/Seoul"
timedatectl set-timezone Asia/Seoul || ln -sf /usr/share/zoneinfo/Asia/Seoul /etc/localtime

export DEBIAN_FRONTEND=noninteractive
log "패키지 설치"
apt-get update -q
apt-get install -y -q ca-certificates curl gnupg git ufw unattended-upgrades cron openssl

# ---------- 2. 스왑 · 커널 메모리 설정 ----------
if swapon --show=NAME --noheadings | grep -q .; then
  log "스왑이 이미 있습니다: $(swapon --show=NAME,SIZE --noheadings | tr '\n' ' ')"
else
  log "스왑 ${SWAP_SIZE} 생성 (/swapfile)"
  fallocate -l "$SWAP_SIZE" /swapfile || dd if=/dev/zero of=/swapfile bs=1M count=2048
  chmod 600 /swapfile
  mkswap /swapfile >/dev/null
  swapon /swapfile
fi
grep -qE '^/swapfile\s' /etc/fstab || { [[ -f /swapfile ]] && echo '/swapfile none swap sw 0 0' >> /etc/fstab; }

cat > /etc/sysctl.d/99-hamalog.conf <<'EOF'
# Hamalog: 메모리가 부족할 때만 스왑을 쓰고, Redis 백그라운드 저장(fork)이 실패하지 않게
vm.swappiness = 10
vm.overcommit_memory = 1
EOF
sysctl -q --system

# ---------- 3. Docker Engine ----------
if docker compose version >/dev/null 2>&1; then
  log "Docker 이미 설치됨: $(docker --version)"
else
  log "Docker Engine 설치 (download.docker.com)"
  install -m 0755 -d /etc/apt/keyrings
  curl -fsSL https://download.docker.com/linux/ubuntu/gpg -o /etc/apt/keyrings/docker.asc
  chmod a+r /etc/apt/keyrings/docker.asc
  echo "deb [arch=$(dpkg --print-architecture) signed-by=/etc/apt/keyrings/docker.asc] https://download.docker.com/linux/ubuntu ${VERSION_CODENAME:-noble} stable" \
    > /etc/apt/sources.list.d/docker.list
  apt-get update -q
  apt-get install -y -q docker-ce docker-ce-cli containerd.io docker-buildx-plugin docker-compose-plugin
fi

DAEMON_JSON='{
  "log-driver": "json-file",
  "log-opts": { "max-size": "10m", "max-file": "5" },
  "live-restore": true
}'
if [[ "$(cat /etc/docker/daemon.json 2>/dev/null || true)" != "$DAEMON_JSON" ]]; then
  log "Docker 데몬 설정 (로그 크기 제한, live-restore)"
  mkdir -p /etc/docker
  printf '%s\n' "$DAEMON_JSON" > /etc/docker/daemon.json
  systemctl restart docker
fi
systemctl enable --now docker >/dev/null

if ! id -nG "$DEPLOY_USER" | grep -qw docker; then
  log "$DEPLOY_USER 를 docker 그룹에 추가 (다시 로그인하면 sudo 없이 docker 사용)"
  usermod -aG docker "$DEPLOY_USER"
fi

# ---------- 4. /opt/hamalog ----------
log "$APP_DIR 준비"
install -d -m 0755 -o "$DEPLOY_USER" -g "$DEPLOY_USER" "$APP_DIR"
install -d -m 0700 -o "$DEPLOY_USER" -g "$DEPLOY_USER" "$APP_DIR/backups"
cp -R "$REPO_DIR/deploy/docker-compose.yml" "$REPO_DIR/deploy/nginx" "$REPO_DIR/deploy/mysql" \
      "$REPO_DIR/deploy/scripts" "$REPO_DIR/deploy/.env.example" "$APP_DIR/"
chmod +x "$APP_DIR"/scripts/*.sh
chown -R "$DEPLOY_USER:$DEPLOY_USER" "$APP_DIR"

ENV_FILE="$APP_DIR/.env"
if [[ -f "$ENV_FILE" ]]; then
  log ".env 가 이미 있어 그대로 둡니다"
else
  log ".env 생성 (DB·Redis 비밀번호는 무작위 값으로 채움)"
  cp "$APP_DIR/.env.example" "$ENV_FILE"
  for key in MYSQL_PASSWORD MYSQL_ROOT_PASSWORD REDIS_PASSWORD; do
    sed -i -E "s|^${key}=<[^>]*>$|${key}=$(openssl rand -hex 24)|" "$ENV_FILE"
  done
fi
chown "$DEPLOY_USER:$DEPLOY_USER" "$ENV_FILE"
chmod 600 "$ENV_FILE"

# ---------- 5. 자동 보안 업데이트 ----------
log "자동 보안 업데이트 (매일, 필요하면 04:30 재부팅 - 컨테이너는 restart 정책으로 다시 뜸)"
cat > /etc/apt/apt.conf.d/20auto-upgrades <<'EOF'
APT::Periodic::Update-Package-Lists "1";
APT::Periodic::Unattended-Upgrade "1";
APT::Periodic::AutocleanInterval "7";
EOF
cat > /etc/apt/apt.conf.d/52hamalog-unattended <<'EOF'
Unattended-Upgrade::Automatic-Reboot "true";
Unattended-Upgrade::Automatic-Reboot-Time "04:30";
Unattended-Upgrade::Remove-Unused-Dependencies "true";
EOF
systemctl enable --now unattended-upgrades >/dev/null 2>&1 || true

# ---------- 6. 방화벽 (Lightsail 방화벽과 이중) ----------
# 공개 포트 없음: 웹 트래픽은 Cloudflare Tunnel(나가는 연결)로만 들어온다. Docker 는 ports: 를 쓰지 않는다
log "ufw: SSH 만 허용"
ufw default deny incoming >/dev/null
ufw default allow outgoing >/dev/null
ufw allow OpenSSH >/dev/null
ufw --force enable >/dev/null

# ---------- 7. 백업 cron ----------
log "매일 03:30 백업 (7일 보관): $APP_DIR/backups"
cat > /etc/cron.d/hamalog-backup <<EOF
# Hamalog: MySQL 덤프 + 업로드 이미지 (scripts/backup.sh)
SHELL=/bin/bash
PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin
30 3 * * * $DEPLOY_USER $APP_DIR/scripts/backup.sh >> $APP_DIR/backups/backup.log 2>&1
EOF
chmod 644 /etc/cron.d/hamalog-backup

# ---------- 안내 ----------
echo
log "완료. 남은 일:"
MISSING="$(grep -nE '^[A-Z_]+=<[^>]*>' "$ENV_FILE" | cut -d= -f1 || true)"
if [[ -n "$MISSING" ]]; then
  echo "  1) $ENV_FILE 에서 아래 값을 채우세요 (nano $ENV_FILE):"
  echo "$MISSING" | sed 's/^/       /'
  echo "     JWT_SECRET · HAMALOG_ENCRYPTION_KEY 생성: openssl rand -base64 32"
  echo "     CLOUDFLARE_TUNNEL_TOKEN: Cloudflare Zero Trust → Networks → Tunnels 의 커넥터 토큰"
else
  echo "  1) $ENV_FILE 의 값이 모두 채워져 있습니다."
fi
echo "     그 밖에 KAKAO_APP_ID, APPLE_CLIENT_ID 도 확인하세요."
echo "  2) .env 를 서버 밖 안전한 곳(비밀번호 관리자)에도 보관하세요. 특히 HAMALOG_ENCRYPTION_KEY."
echo "  3) GitHub → Actions → Deploy → Run workflow 로 첫 배포 (docs/deploy/DEPLOY.md)"
echo "  4) Lightsail 콘솔 → 인스턴스 → 스냅샷 → 자동 스냅샷 켜기"

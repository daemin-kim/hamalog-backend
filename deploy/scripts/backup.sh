#!/usr/bin/env bash
# 매일 밤 MySQL 덤프 + 업로드 이미지 백업 (서버 cron: /etc/cron.d/hamalog-backup, server-bootstrap.sh 가 설치)
#
#   /opt/hamalog/scripts/backup.sh          # 손으로 바로 백업
#   KEEP_DAYS=14 /opt/hamalog/scripts/backup.sh
#
# 결과: /opt/hamalog/backups/mysql-YYYYmmdd-HHMM.sql.gz, uploads-YYYYmmdd-HHMM.tar.gz (KEEP_DAYS 일 지난 것은 삭제)
#   - 덤프 첫 줄에 그때 쓰던 HAMALOG_ENCRYPTION_KEY 의 지문(SHA-256 앞 16자, 키 자체는 아님)을 적는다.
#     restore.sh 가 지금 .env 의 키와 비교해, 다른 키로 복원하는 사고(개인정보를 영영 못 읽음)를 막는다.
#   - 덤프는 끝까지 받았는지(-- Dump completed), 이미지 묶음은 tar 로 읽히는지 확인한 뒤에만 이름을 붙인다.
# 같은 디스크에 있으므로 디스크 자체 장애에는 EC2 스냅샷(수명 주기 관리자, Lightsail 이면 자동 스냅샷)을 함께 켜고, 가끔 서버 밖으로 복사한다 (DEPLOY.md 10장).
# 복원: scripts/restore.sh
set -euo pipefail

cd "$(dirname "$0")/.."   # /opt/hamalog
BACKUP_DIR="${BACKUP_DIR:-$PWD/backups}"
KEEP_DAYS="${KEEP_DAYS:-7}"
TS="$(date +%Y%m%d-%H%M)"
START=$SECONDS

log() { printf '[backup %s] %s\n' "$(date '+%F %T')" "$*"; }
sha256() { if command -v sha256sum >/dev/null; then sha256sum; else shasum -a 256; fi; }

# 암호화 키 지문: 떠 있는 app 컨테이너의 키(= 지금 데이터를 암호화한 키), app 이 없으면 .env 의 값
key_fingerprint() {
  local fp
  if [[ -n "$(docker compose ps -q --status running app 2>/dev/null)" ]]; then
    fp="$(docker compose exec -T app sh -c 'printf %s "$HAMALOG_ENCRYPTION_KEY" | sha256sum' 2>/dev/null | cut -c1-16)" || fp=""
  fi
  if [[ -z "${fp:-}" && -f .env ]]; then
    # restore.sh 의 env_value·앱의 기동 실패 안내와 같은 계산: CR 을 먼저 지우고 감싼 따옴표 한 쌍을 벗긴 값
    fp="$(sed -n -E 's/^HAMALOG_ENCRYPTION_KEY=//p' .env | tail -1 | tr -d '\r' \
          | sed -E 's/^"(.*)"$/\1/; s/^'\''(.*)'\''$/\1/' | tr -d '\n' | sha256 | cut -c1-16)"
  fi
  printf '%s' "${fp:-unknown}"
}

umask 077
mkdir -p "$BACKUP_DIR"
trap 'rm -f "$BACKUP_DIR"/*.tmp' EXIT

# 1. MySQL: 트랜잭션 일관 덤프 (앱을 멈추지 않음). 비밀번호는 컨테이너 안 환경변수로만 쓴다
DUMP="$BACKUP_DIR/mysql-$TS.sql.gz"
KEY_FP="$(key_fingerprint)"
{
  printf -- '-- hamalog-backup ts=%s key-sha256=%s\n' "$TS" "$KEY_FP"
  docker compose exec -T mysql sh -c \
    'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysqldump -uroot --single-transaction --quick --routines --triggers --no-tablespaces --databases "$MYSQL_DATABASE"'
} | gzip -6 > "$DUMP.tmp"
gzip -t "$DUMP.tmp"
gunzip -c "$DUMP.tmp" | tail -n 1 | grep -q '^-- Dump completed' \
  || { log "덤프가 끝까지 기록되지 않았습니다 (-- Dump completed 없음)"; exit 1; }
mv "$DUMP.tmp" "$DUMP"
log "MySQL 덤프: $DUMP ($(du -h "$DUMP" | cut -f1), 키 지문 $KEY_FP)"

# 2. 업로드 이미지. app 이 떠 있으면 그 컨테이너에서, 멈췄거나 재시작을 반복 중이면 같은 볼륨을 붙인 일회용 컨테이너로
UPLOADS="$BACKUP_DIR/uploads-$TS.tar.gz"
if [[ -n "$(docker compose ps -q --status running app 2>/dev/null)" ]]; then
  docker compose exec -T app tar czf - -C /data/hamalog/images . > "$UPLOADS.tmp"
else
  log "app 이 떠 있지 않아 일회용 컨테이너로 이미지 볼륨을 읽습니다"
  docker compose run --rm --no-deps -T --entrypoint tar app czf - -C /data/hamalog/images . > "$UPLOADS.tmp"
fi
tar -tzf "$UPLOADS.tmp" > /dev/null
mv "$UPLOADS.tmp" "$UPLOADS"
log "업로드 이미지: $UPLOADS ($(du -h "$UPLOADS" | cut -f1), 파일 $(tar -tzf "$UPLOADS" | grep -cv '/$')개)"

# 3. 보관 기간이 지난 백업 삭제 (restore.sh 가 복원 직전에 남긴 pre-restore-* 포함)
find "$BACKUP_DIR" -maxdepth 1 -type f \( -name 'mysql-*.sql.gz' -o -name 'uploads-*.tar.gz' -o -name 'pre-restore-*.sql.gz' \) \
  -mtime +"$((KEEP_DAYS - 1))" -print -delete | sed 's/^/[backup] 삭제: /'
log "완료 ($((SECONDS - START))초)"

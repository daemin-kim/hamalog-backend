#!/usr/bin/env bash
# 매일 밤 MySQL 덤프 + 업로드 이미지 백업 (서버 cron: /etc/cron.d/hamalog-backup, server-bootstrap.sh 가 설치)
#
#   /opt/hamalog/scripts/backup.sh          # 손으로 바로 백업
#   KEEP_DAYS=14 /opt/hamalog/scripts/backup.sh
#
# 결과: /opt/hamalog/backups/mysql-YYYYmmdd-HHMM.sql.gz, uploads-YYYYmmdd-HHMM.tar.gz (KEEP_DAYS 일 지난 것은 삭제)
# 같은 디스크에 있으므로 디스크 자체 장애에는 Lightsail 자동 스냅샷을 함께 켠다 (DEPLOY.md).
set -euo pipefail

cd "$(dirname "$0")/.."   # /opt/hamalog
BACKUP_DIR="${BACKUP_DIR:-/opt/hamalog/backups}"
KEEP_DAYS="${KEEP_DAYS:-7}"
TS="$(date +%Y%m%d-%H%M)"

log() { printf '[backup %s] %s\n' "$(date '+%F %T')" "$*"; }

umask 077
mkdir -p "$BACKUP_DIR"

# 1. MySQL: 트랜잭션 일관 덤프 (앱을 멈추지 않음). 비밀번호는 컨테이너 안 환경변수로만 쓴다
DUMP="$BACKUP_DIR/mysql-$TS.sql.gz"
docker compose exec -T mysql sh -c \
  'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysqldump -uroot --single-transaction --quick --routines --triggers --no-tablespaces --databases "$MYSQL_DATABASE"' \
  | gzip -6 > "$DUMP.tmp"
gzip -t "$DUMP.tmp"
mv "$DUMP.tmp" "$DUMP"
log "MySQL 덤프: $DUMP ($(du -h "$DUMP" | cut -f1))"

# 2. 업로드 이미지 (앱 컨테이너가 떠 있을 때만)
if docker compose exec -T app true >/dev/null 2>&1; then
  UPLOADS="$BACKUP_DIR/uploads-$TS.tar.gz"
  docker compose exec -T app tar czf - -C /data/hamalog/images . > "$UPLOADS.tmp"
  mv "$UPLOADS.tmp" "$UPLOADS"
  log "업로드 이미지: $UPLOADS ($(du -h "$UPLOADS" | cut -f1))"
else
  log "app 컨테이너가 없어 업로드 이미지 백업을 건너뜀"
fi

# 3. 보관 기간이 지난 백업 삭제
find "$BACKUP_DIR" -maxdepth 1 -type f \( -name 'mysql-*.sql.gz' -o -name 'uploads-*.tar.gz' \) -mtime +"$((KEEP_DAYS - 1))" -print -delete \
  | sed 's/^/[backup] 삭제: /'
rm -f "$BACKUP_DIR"/*.tmp

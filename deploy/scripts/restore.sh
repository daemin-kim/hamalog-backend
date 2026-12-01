#!/usr/bin/env bash
# 백업(backup.sh 결과)으로 DB 와 업로드 이미지를 되돌린다. 지금 DB 는 통째로 지워지고 백업 시점 상태가 된다.
#
#   /opt/hamalog/scripts/restore.sh backups/mysql-20261201-0330.sql.gz                 # 확인만 하고 멈춤 (바꾸는 것 없음)
#   /opt/hamalog/scripts/restore.sh --yes backups/mysql-20261201-0330.sql.gz backups/uploads-20261201-0330.tar.gz
#
# 순서: 파일 검사 → 암호화 키 지문 비교 → mysql 기동(healthy 대기) → 지금 DB 를 backups/pre-restore-*.sql.gz 로 남김
#   → app 중지 → DROP DATABASE 후 덤프 적재 → app 다시 만들기(up -d, .env 반영)·healthy 대기 → 이미지 풀기
# 그동안 앱 요청은 nginx 의 503 JSON (SERVICE_UNAVAILABLE). 자세한 설명·복원 뒤 확인: docs/deploy/DEPLOY.md 10장
#
# HEALTH_TIMEOUT_SECONDS (기본 420): app 이 healthy 가 될 때까지 기다리는 시간
# ALLOW_KEY_MISMATCH=1: 백업 때와 .env 의 HAMALOG_ENCRYPTION_KEY 지문이 달라도 진행 (그 데이터의 개인정보는 읽을 수 없게 된다).
#   앱은 DB(app_setting)의 키 지문과 다른 키로는 뜨지 않으므로 .env 에 HAMALOG_ENCRYPTION_ACCEPT_KEY_CHANGE=true 도 넣어야 한다
set -euo pipefail

log() { printf '[restore %s] %s\n' "$(date '+%H:%M:%S')" "$*"; }
die() { log "중단: $*"; exit 1; }
sha256() { if command -v sha256sum >/dev/null; then sha256sum; else shasum -a 256; fi; }
abspath() { (cd "$(dirname "$1")" && printf '%s/%s' "$PWD" "$(basename "$1")"); }

YES=0
FILES=()
for arg in "$@"; do
  case "$arg" in
    --yes) YES=1 ;;
    -*) die "알 수 없는 옵션: $arg" ;;
    *) FILES+=("$arg") ;;
  esac
done
[[ ${#FILES[@]} -ge 1 && ${#FILES[@]} -le 2 ]] \
  || { awk 'NR > 1 && /^#/ { sub(/^# ?/, ""); print; next } NR > 1 { exit }' "$0"; exit 2; }
DUMP="${FILES[0]}"
UPLOADS="${FILES[1]:-}"
[[ "$DUMP" == *.sql.gz && -f "$DUMP" ]] || die "DB 덤프(.sql.gz)가 없습니다: $DUMP"
[[ -z "$UPLOADS" || ( "$UPLOADS" == *.tar.gz && -f "$UPLOADS" ) ]] || die "이미지 묶음(.tar.gz)이 없습니다: $UPLOADS"
DUMP="$(abspath "$DUMP")"
[[ -n "$UPLOADS" ]] && UPLOADS="$(abspath "$UPLOADS")"

cd "$(dirname "$0")/.."   # /opt/hamalog
# shellcheck source-path=SCRIPTDIR source=lib/app-exit.sh
source scripts/lib/app-exit.sh   # app_stopped_for_key_mismatch (암호화 키 불일치 = 종료 코드 78)
trap stop_app_exit_watch EXIT
[[ -f .env ]] || die ".env 가 없습니다 (서버를 새로 만들었다면 보관해 둔 .env 를 먼저 넣는다)"
HEALTH_TIMEOUT_SECONDS="${HEALTH_TIMEOUT_SECONDS:-420}"
BACKUP_DIR="${BACKUP_DIR:-$PWD/backups}"
START=$SECONDS

# .env 의 값 (마지막 줄): CR(윈도 줄바꿈)을 먼저 지우고 감싼 따옴표 한 쌍을 벗긴다 - compose 가 컨테이너에 넘기는 값과 같게.
# 키 지문 계산은 backup.sh·앱의 기동 실패 안내(EncryptionKeyMismatchFailureAnalyzer)와 같아야 한다
env_value() { sed -n -E "s/^$1=//p" .env | tail -1 | tr -d '\r' | sed -E 's/^"(.*)"$/\1/; s/^'\''(.*)'\''$/\1/' | tr -d '\n'; }

# ---------- 1. 파일 검사 ----------
gzip -t "$DUMP" || die "덤프가 깨졌습니다 (gzip -t 실패)"
gunzip -c "$DUMP" | tail -n 1 | grep -q '^-- Dump completed' || die "덤프가 끝까지 기록되지 않았습니다 (-- Dump completed 없음)"
HEADER="$({ gunzip -c "$DUMP" || true; } | head -n 1)"
# shellcheck disable=SC2016  # 백틱은 SQL 식별자 (셸 확장 아님)
DUMP_DB="$({ gunzip -c "$DUMP" || true; } | { grep -m1 -E '^CREATE DATABASE' || true; } | sed -E 's/^[^`]*`([^`]+)`.*/\1/')"
ENV_DB="$(env_value MYSQL_DATABASE)"; ENV_DB="${ENV_DB:-hamalog}"
[[ -n "$DUMP_DB" ]] || die "덤프에 CREATE DATABASE 가 없습니다 (backup.sh 의 --databases 덤프가 아님)"
[[ "$DUMP_DB" == "$ENV_DB" ]] || die "덤프의 DB($DUMP_DB)와 .env 의 MYSQL_DATABASE($ENV_DB)가 다릅니다"
if [[ -n "$UPLOADS" ]]; then
  tar -tzf "$UPLOADS" > /dev/null || die "이미지 묶음이 깨졌습니다 (tar -tzf 실패)"
fi

# ---------- 2. 암호화 키 지문 ----------
ENV_FP="$(env_value HAMALOG_ENCRYPTION_KEY | sha256 | cut -c1-16)"
DUMP_FP="$(sed -n -E 's/.*key-sha256=([0-9a-f]{16}).*/\1/p' <<<"$HEADER")"
if [[ -z "$DUMP_FP" ]]; then
  log "주의: 키 지문이 없는 덤프입니다 (2026-12 이전 backup.sh). 백업 때와 같은 HAMALOG_ENCRYPTION_KEY 인지 직접 확인하세요."
  log "      (앱은 기동할 때 암호화 컬럼마다 최근 암호문 몇 개를 지금 키로 풀어 보고, 하나도 안 풀리면 기동을 멈춘다)"
elif [[ "$DUMP_FP" != "$ENV_FP" ]]; then
  log "백업 때 키 지문 $DUMP_FP ≠ 지금 .env 키 지문 $ENV_FP"
  log "이 백업의 개인정보(휴대폰·생년월일·마음일기 등)는 지금 키로 읽을 수 없습니다. 이대로 복원하면 앱이 기동을 멈춥니다"
  log "(덤프에 든 키 지문과 달라서 - docker compose logs app 에 APPLICATION FAILED TO START / ENCRYPTION_KEY_MISMATCH)."
  log "보관해 둔 .env 의 HAMALOG_ENCRYPTION_KEY 를 넣고 다시 실행하세요."
  [[ "${ALLOW_KEY_MISMATCH:-0}" == "1" ]] || die "암호화 키가 백업 때와 다릅니다 (알고도 진행하려면 ALLOW_KEY_MISMATCH=1)"
  log "ALLOW_KEY_MISMATCH=1 - 진행합니다. 앱은 .env 에 HAMALOG_ENCRYPTION_ACCEPT_KEY_CHANGE=true 를 넣어야 뜹니다 (그 백업의 암호화 데이터는 버림)"
fi

log "복원할 DB 덤프 : $DUMP ($(du -h "$DUMP" | cut -f1), DB $DUMP_DB, 키 지문 ${DUMP_FP:-없음})"
log "복원할 이미지  : ${UPLOADS:-(없음 - DB 만)}"
log "지금 DB '$ENV_DB' 는 지워지고 위 백업 시점 상태가 됩니다. 그동안 앱은 503 입니다."
if [[ $YES -ne 1 ]]; then
  log "확인했으면 --yes 를 붙여 다시 실행하세요."
  exit 1
fi

# ---------- 3. mysql (볼륨을 새로 만들었다면 초기화가 끝날 때까지) ----------
log "mysql 기동·healthy 대기"
docker compose up -d --wait mysql

# ---------- 4. 지금 DB 를 한 번 더 남긴다 (잘못 복원했을 때 되돌릴 수 있게) ----------
umask 077
mkdir -p "$BACKUP_DIR"
PRE="$BACKUP_DIR/pre-restore-$(date +%Y%m%d-%H%M%S).sql.gz"
# 지금 DB 를 암호화한 키 = 떠 있는 app 의 키 (.env 를 방금 고쳤다면 .env 와 다를 수 있다). app 이 없으면 .env
PRE_FP=""
if [[ -n "$(docker compose ps -q --status running app 2>/dev/null)" ]]; then
  PRE_FP="$(docker compose exec -T app sh -c 'printf %s "$HAMALOG_ENCRYPTION_KEY" | sha256sum' 2>/dev/null | cut -c1-16)" || PRE_FP=""
fi
if { printf -- '-- hamalog-backup ts=pre-restore key-sha256=%s\n' "${PRE_FP:-$ENV_FP}"
     docker compose exec -T mysql sh -c \
       'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysqldump -uroot --single-transaction --quick --routines --triggers --no-tablespaces --databases "$MYSQL_DATABASE"'
   } | gzip -6 > "$PRE"; then
  log "복원 전 DB 를 남김: $PRE ($(du -h "$PRE" | cut -f1))"
else
  rm -f "$PRE"
  log "복원 전 DB 덤프 실패 - 건너뜀 (DB 가 비었거나 망가진 경우)"
fi

# ---------- 5. 적재 ----------
log "app 중지"
docker compose stop app
log "DROP DATABASE + 덤프 적재"
# 덤프에는 DROP DATABASE 가 없어서, 지우지 않으면 덤프에 없는 테이블(백업 뒤 마이그레이션이 만든 것)이 남는다.
# 그러면 flyway_schema_history 만 예전으로 돌아가 다음 배포의 같은 마이그레이션이 '이미 있는 테이블'로 실패한다
# shellcheck disable=SC2016  # 백틱은 SQL 식별자
{ printf 'DROP DATABASE IF EXISTS `%s`;\n' "$DUMP_DB"; gunzip -c "$DUMP"; } \
  | docker compose exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql -uroot'
COUNTS="$(docker compose exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql -uroot -N -B "$MYSQL_DATABASE"' \
  <<<'SELECT CONCAT("flyway 이력 ", (SELECT COUNT(*) FROM flyway_schema_history), "건(최신 V", (SELECT MAX(CAST(version AS UNSIGNED)) FROM flyway_schema_history), "), 회원 ", (SELECT COUNT(*) FROM member), "명")')"
log "적재 완료: $COUNTS"

# ---------- 6. app (up -d: .env 를 고쳤다면 반영해서 다시 만든다. start/restart 는 .env 를 다시 읽지 않음) ----------
log "app 기동·healthy 대기 (Flyway 검증, 덤프가 옛 버전이면 남은 마이그레이션 적용)"
docker compose up -d app
start_app_exit_watch   # 새 app 컨테이너의 첫 종료 코드 (재시작 정책이 곧 다시 띄워도 남는다)
deadline=$((SECONDS + HEALTH_TIMEOUT_SECONDS))
status=""
while (( SECONDS < deadline )); do
  cid="$(docker compose ps -q app)"
  read -r status restarts <<<"$(docker inspect -f '{{if .State.Health}}{{.State.Health.Status}}{{else}}{{.State.Status}}{{end}} {{.RestartCount}}' "$cid" 2>/dev/null || echo "missing 0")"
  [[ "$status" == healthy || "$status" == unhealthy ]] && break
  # 암호화 키 불일치(종료 코드 78)는 다시 떠도 똑같이 멈춘다 → 첫 종료에서 바로
  [[ "$(watched_app_exit_code)" == "$KEY_MISMATCH_EXIT_CODE" ]] && { status="exited $KEY_MISMATCH_EXIT_CODE"; break; }
  (( ${restarts:-0} >= 2 )) && { status="restarting"; break; }
  sleep 3
done
if [[ "$status" != healthy ]]; then
  docker compose logs --no-color --tail=80 app || true
  if app_stopped_for_key_mismatch; then
    log "앱이 암호화 키 확인에서 멈췄습니다 (종료 코드 ${KEY_MISMATCH_EXIT_CODE}): 지금 .env 의 HAMALOG_ENCRYPTION_KEY 로는 복원한 데이터를 읽을 수 없습니다."
    log "백업 때의 키를 .env 에 넣고 docker compose up -d app (덤프는 이미 들어가 있어 다시 복원할 필요 없음, DEPLOY.md 10장 '암호화 키')"
  fi
  die "app 이 healthy 가 아닙니다 ($status). 위 로그 확인. 복원 전 DB: ${PRE:-없음}"
fi
log "app healthy"

# ---------- 7. 업로드 이미지 (있던 파일은 덮어쓰고, 백업에 없는 파일은 그대로 둔다) ----------
if [[ -n "$UPLOADS" ]]; then
  docker compose exec -T app tar xzf - -C /data/hamalog/images < "$UPLOADS"
  log "이미지 풀기 완료: $(docker compose exec -T app sh -c 'ls /data/hamalog/images | wc -l' | tr -d ' ')개 파일"
fi

log "끝 ($((SECONDS - START))초). 이어서 DEPLOY.md 10장 '복원 뒤 확인' 을 한다:"
log "  docker compose exec -T nginx wget -q -O - http://127.0.0.1/actuator/health"
log "  앱에서 로그인 → 일기·사진 열기, docker compose logs app | grep -c 'Decryption failed' 가 0"

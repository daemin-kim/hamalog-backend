#!/usr/bin/env bash
# 실제 MySQL 8 에서 Flyway 마이그레이션(V1..최신)과 JPA 엔티티 매핑을 검증한다.
#
#   ./scripts/verify-mysql-migrations.sh            # 운영과 같은 mysql:8.4 + redis:7.4
#   MYSQL_IMAGE=mysql:8.0 ./scripts/verify-mysql-migrations.sh
#   SKIP_E2E=1 ./scripts/verify-mysql-migrations.sh # 마이그레이션 검증만 (E2E 생략, 약 1분)
#   KEEP_CONTAINERS=1 ./scripts/verify-mysql-migrations.sh  # 끝나도 컨테이너 남김 (디버깅)
#
# 하는 일 (컨테이너는 임시 포트에 띄우고 끝나면 지운다):
#   1. MySQL(deploy/mysql/conf.d/hamalog.cnf 적용) · Redis 컨테이너 기동
#   2. ./gradlew mysqlMigrationTest
#      - 빈 스키마에 prod 프로파일로 앱 기동 → Flyway 전 버전 적용 + ddl-auto=validate
#      - 시더·/actuator/health·가입→로그인→기록→회원 데이터 삭제
#      - Hibernate 가 만드는 스키마와 Flyway 스키마 비교
#   3. ./gradlew mysqlE2eTest - 기존 E2E 테스트를 Flyway 로 만든 MySQL 스키마에서 실행
#
# 요구: Docker (macOS 는 Docker Desktop 실행: open -a Docker), JDK 21
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
MYSQL_IMAGE="${MYSQL_IMAGE:-mysql:8.4}"
REDIS_IMAGE="${REDIS_IMAGE:-redis:7.4-alpine}"
DB_NAME="hamalog"
DB_USER="hamalog"
SUFFIX="$(date +%s)-$$"
MYSQL_CONTAINER="hamalog-verify-mysql-${SUFFIX}"
REDIS_CONTAINER="hamalog-verify-redis-${SUFFIX}"

log() { printf '\033[1;34m[verify]\033[0m %s\n' "$*"; }
fail() { printf '\033[1;31m[verify] %s\033[0m\n' "$*" >&2; exit 1; }

command -v docker >/dev/null || fail "docker 명령이 없습니다."
docker info >/dev/null 2>&1 || fail "Docker 데몬이 꺼져 있습니다. (macOS: open -a Docker 후 다시 실행)"

random_secret() { openssl rand -hex 16; }
ROOT_PASSWORD="$(random_secret)"
DB_PASSWORD="$(random_secret)"
REDIS_PASSWORD="$(random_secret)"

cleanup() {
  local code=$?
  if [[ "${KEEP_CONTAINERS:-0}" == "1" ]]; then
    log "컨테이너를 남겨 둡니다: ${MYSQL_CONTAINER} ${REDIS_CONTAINER} (root 비밀번호: ${ROOT_PASSWORD})"
  else
    docker rm -f "${MYSQL_CONTAINER}" "${REDIS_CONTAINER}" >/dev/null 2>&1 || true
  fi
  exit "$code"
}
trap cleanup EXIT INT TERM

log "MySQL 기동: ${MYSQL_IMAGE}"
docker run -d --name "${MYSQL_CONTAINER}" --label hamalog.verify=1 \
  -e MYSQL_ROOT_PASSWORD="${ROOT_PASSWORD}" \
  -e MYSQL_DATABASE="${DB_NAME}" \
  -e MYSQL_USER="${DB_USER}" \
  -e MYSQL_PASSWORD="${DB_PASSWORD}" \
  -e TZ=Asia/Seoul \
  -v "${ROOT}/deploy/mysql/conf.d:/etc/mysql/conf.d:ro" \
  -p 127.0.0.1::3306 \
  "${MYSQL_IMAGE}" >/dev/null

log "Redis 기동: ${REDIS_IMAGE}"
docker run -d --name "${REDIS_CONTAINER}" --label hamalog.verify=1 \
  -p 127.0.0.1::6379 \
  "${REDIS_IMAGE}" redis-server --requirepass "${REDIS_PASSWORD}" >/dev/null

# 초기화 중 임시 서버는 TCP 를 열지 않으므로, 앱 계정의 TCP 접속이 되면 준비 완료
log "MySQL 준비 대기..."
for i in $(seq 1 90); do
  if docker exec "${MYSQL_CONTAINER}" mysql -h127.0.0.1 -u"${DB_USER}" -p"${DB_PASSWORD}" -e 'SELECT 1' "${DB_NAME}" >/dev/null 2>&1; then
    break
  fi
  if [[ "$(docker inspect -f '{{.State.Running}}' "${MYSQL_CONTAINER}")" != "true" ]]; then
    docker logs "${MYSQL_CONTAINER}" | tail -40
    fail "MySQL 컨테이너가 멈췄습니다 (설정 파일 오류일 수 있음)."
  fi
  [[ $i -eq 90 ]] && { docker logs "${MYSQL_CONTAINER}" | tail -40; fail "MySQL 이 3분 안에 준비되지 않았습니다."; }
  sleep 2
done
MYSQL_VERSION="$(docker exec "${MYSQL_CONTAINER}" mysql -h127.0.0.1 -uroot -p"${ROOT_PASSWORD}" -N -e 'SELECT VERSION()' 2>/dev/null)"
MYSQL_PORT="$(docker port "${MYSQL_CONTAINER}" 3306/tcp | head -1 | awk -F: '{print $NF}')"
REDIS_PORT="$(docker port "${REDIS_CONTAINER}" 6379/tcp | head -1 | awk -F: '{print $NF}')"
log "MySQL ${MYSQL_VERSION} → 127.0.0.1:${MYSQL_PORT}, Redis → 127.0.0.1:${REDIS_PORT}"

GRADLE_ARGS=(
  "-Pverify.mysql.host=127.0.0.1"
  "-Pverify.mysql.port=${MYSQL_PORT}"
  "-Pverify.mysql.database=${DB_NAME}"
  "-Pverify.mysql.user=${DB_USER}"
  "-Pverify.mysql.password=${DB_PASSWORD}"
  "-Pverify.mysql.root-password=${ROOT_PASSWORD}"
  "-Pverify.redis.host=127.0.0.1"
  "-Pverify.redis.port=${REDIS_PORT}"
  "-Pverify.redis.password=${REDIS_PASSWORD}"
)

cd "${ROOT}"
TASKS=(mysqlMigrationTest)
if [[ "${SKIP_E2E:-0}" != "1" ]]; then
  TASKS+=(mysqlE2eTest)
fi
log "./gradlew ${TASKS[*]}"
./gradlew "${TASKS[@]}" "${GRADLE_ARGS[@]}"

log "통과: MySQL ${MYSQL_VERSION} 에서 마이그레이션·엔티티 검증 완료"

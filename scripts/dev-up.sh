#!/usr/bin/env bash
# 로컬 백엔드 기동 + 시드 (로컬 Redis DB 5). 앱 개발·QA 용.
#
# DB 는 기본이 로컬 MySQL 8.4 (Docker, 운영과 같은 Flyway 스키마, 재시작해도 데이터 유지 - application-local-mysql.properties).
#   HAMALOG_LOCAL_DB=h2 scripts/dev-up.sh  → 예전처럼 H2 인메모리 (재시작하면 데이터 초기화)
#   scripts/dev-db-reset.sh                → 로컬 MySQL 데이터를 지우고 처음부터
# 사용: scripts/dev-up.sh   (Ctrl+C 로 종료)
set -euo pipefail
cd "$(dirname "$0")/.."
redis-cli -n 5 ping >/dev/null 2>&1 || { echo "Redis(localhost:6379) 가 필요합니다: brew services start redis"; exit 1; }

DB_MODE="${HAMALOG_LOCAL_DB:-mysql}"
PROFILES="local"
if [ "$DB_MODE" = "mysql" ]; then
  docker info >/dev/null 2>&1 || { echo "Docker 가 필요합니다 (Docker Desktop 실행). H2 로 띄우려면 HAMALOG_LOCAL_DB=h2"; exit 1; }
  if ! docker ps --format '{{.Names}}' | grep -qx hamalog-local-mysql; then
    if docker ps -a --format '{{.Names}}' | grep -qx hamalog-local-mysql; then
      docker start hamalog-local-mysql >/dev/null
    else
      # 운영 compose 와 같은 이미지·설정 파일 (deploy/mysql/conf.d). 값은 로컬 전용
      docker run -d --name hamalog-local-mysql \
        -p 127.0.0.1:"${LOCAL_MYSQL_PORT:-3307}":3306 \
        -e TZ=Asia/Seoul -e MYSQL_DATABASE=hamalog -e MYSQL_USER=hamalog \
        -e MYSQL_PASSWORD="${LOCAL_MYSQL_PASSWORD:-local}" -e MYSQL_ROOT_PASSWORD="${LOCAL_MYSQL_ROOT_PASSWORD:-local-root}" \
        -v hamalog-local-mysql:/var/lib/mysql \
        -v "$(pwd)/deploy/mysql/conf.d:/etc/mysql/conf.d:ro" \
        mysql:8.4 >/dev/null
    fi
  fi
  echo "로컬 MySQL 준비 중..."
  for _ in $(seq 1 60); do
    docker exec hamalog-local-mysql mysqladmin ping -h 127.0.0.1 --silent >/dev/null 2>&1 && break
    sleep 2
  done
  PROFILES="local,local-mysql"
fi

LOG="${TMPDIR:-/tmp}/hamalog-bootrun.log"
./gradlew bootRun --console=plain --args="--spring.profiles.active=$PROFILES" >"$LOG" 2>&1 &
PID=$!
trap 'kill $PID 2>/dev/null' INT TERM EXIT
echo "기동 중... (로그: $LOG)"
until grep -q "Started HamalogApplication" "$LOG"; do
  kill -0 $PID 2>/dev/null || { tail -40 "$LOG"; exit 1; }
  sleep 1
done
python3 scripts/seed-local.py
echo "DB: $DB_MODE (프로필 $PROFILES)"
echo "API: http://localhost:8080  Swagger: http://localhost:8080/swagger-ui/index.html"
wait $PID

#!/usr/bin/env bash
# 로컬 백엔드 기동 + 시드 (H2 인메모리 + 로컬 Redis DB 5). 앱 개발용.
# 사용: scripts/dev-up.sh   (Ctrl+C 로 종료, 재시작하면 데이터 초기화 후 다시 시드)
set -euo pipefail
cd "$(dirname "$0")/.."
redis-cli -n 5 ping >/dev/null 2>&1 || { echo "Redis(localhost:6379) 가 필요합니다: brew services start redis"; exit 1; }
LOG="${TMPDIR:-/tmp}/hamalog-bootrun.log"
./gradlew bootRun --console=plain --args='--spring.profiles.active=local' >"$LOG" 2>&1 &
PID=$!
trap 'kill $PID 2>/dev/null' INT TERM EXIT
echo "기동 중... (로그: $LOG)"
until grep -q "Started HamalogApplication" "$LOG"; do
  kill -0 $PID 2>/dev/null || { tail -40 "$LOG"; exit 1; }
  sleep 1
done
python3 scripts/seed-local.py
echo "API: http://localhost:8080  Swagger: http://localhost:8080/swagger-ui/index.html"
wait $PID

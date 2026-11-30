#!/usr/bin/env bash
# 로컬 MySQL(dev-up.sh 기본 모드)의 데이터를 모두 지우고 처음부터 시작한다. 서버를 먼저 끈 뒤 실행.
# 다음 scripts/dev-up.sh 가 빈 DB 에 Flyway 를 적용하고 데모 계정을 다시 시드한다.
set -euo pipefail
docker rm -f hamalog-local-mysql >/dev/null 2>&1 || true
docker volume rm hamalog-local-mysql >/dev/null 2>&1 || true
echo "로컬 MySQL 데이터를 지웠습니다. scripts/dev-up.sh 로 다시 시작하세요."

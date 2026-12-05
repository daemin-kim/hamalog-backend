#!/usr/bin/env bash
# 앱 이미지를 바꿔 띄우고, 건강하지 않으면 이전 이미지로 되돌린다.
#
#   /opt/hamalog/scripts/deploy.sh <이미지 태그>      # 예: 커밋 SHA. CI(deploy-main.yml)가 SSH 로 실행
#   /opt/hamalog/scripts/deploy.sh <이전 커밋 SHA>    # 손으로 롤백할 때도 같은 명령
#
# GHCR_USER / GHCR_TOKEN 환경변수가 있으면 ghcr.io 에 로그인해서 받는다 (CI 는 그 잡의 GITHUB_TOKEN 을 넘김).
# 이미지가 공개(public) 패키지면 없어도 된다.
# HEALTH_TIMEOUT_SECONDS (기본 420): 새 컨테이너가 healthy 가 될 때까지 기다리는 시간 (compose 헬스체크 유예 300초 + 여유)
# DEPLOY_SKIP_PULL=1: 이미지를 받지 않고 로컬에 있는 것으로 (로컬 검증용)
set -euo pipefail

cd "$(dirname "$0")/.."   # /opt/hamalog
# shellcheck source-path=SCRIPTDIR source=lib/app-exit.sh
source scripts/lib/app-exit.sh   # app_stopped_for_key_mismatch (암호화 키 불일치 = 종료 코드 78)
NEW_TAG="${1:?사용법: deploy.sh <이미지 태그>}"
# 태그는 .env(sed)·정규식에 그대로 들어가므로 Docker 태그 문법만 받는다 (수동 실행 image_tag 입력 오타·특수문자 방지)
[[ "$NEW_TAG" =~ ^[A-Za-z0-9_][A-Za-z0-9_.-]{0,127}$ ]] || { echo "[deploy] 잘못된 이미지 태그: $NEW_TAG" >&2; exit 2; }
ENV_FILE=".env"
IMAGE_REPO="ghcr.io/daemin-kim/hamalog-backend"
KEEP_IMAGES=5
HEALTH_TIMEOUT_SECONDS="${HEALTH_TIMEOUT_SECONDS:-420}"

log() { printf '[deploy %s] %s\n' "$(date '+%H:%M:%S')" "$*"; }

[[ -f "$ENV_FILE" ]] || { log ".env 가 없습니다. scripts/server-bootstrap.sh 를 먼저 실행하세요."; exit 1; }
if grep -nE '^[A-Z_]+=<[^>]*>' "$ENV_FILE"; then
  log ".env 에 채우지 않은 값(<...>)이 있습니다. 위 줄을 채운 뒤 다시 실행하세요."
  exit 1
fi

current_tag() { grep -E '^APP_IMAGE_TAG=' "$ENV_FILE" | tail -1 | cut -d= -f2- || true; }
set_tag() {
  if grep -qE '^APP_IMAGE_TAG=' "$ENV_FILE"; then
    sed -i.bak -E "s|^APP_IMAGE_TAG=.*|APP_IMAGE_TAG=$1|" "$ENV_FILE" && rm -f "$ENV_FILE.bak"
  else
    printf '\nAPP_IMAGE_TAG=%s\n' "$1" >> "$ENV_FILE"
  fi
}

# "<상태> <재시작 횟수>" - 상태: healthy·starting·unhealthy·restarting·exited·missing ...
app_health() {
  local cid
  cid="$(docker compose ps -q app 2>/dev/null || true)"
  [[ -n "$cid" ]] || { echo "missing 0"; return; }
  docker inspect -f '{{if ne .State.Status "running"}}{{.State.Status}}{{else if .State.Health}}{{.State.Health.Status}}{{else}}running{{end}} {{.RestartCount}}' "$cid" 2>/dev/null || echo "missing 0"
}

# 컨테이너 헬스체크 healthy + nginx 를 거친 내부 요청이 UP 이면 성공. HEALTH_TIMEOUT_SECONDS 는 실제 경과 시간으로 잰다
wait_until_healthy() {
  local status restarts health down=0 deadline=$((SECONDS + HEALTH_TIMEOUT_SECONDS))
  while (( SECONDS < deadline )); do
    read -r status restarts <<<"$(app_health)"
    # 암호화 키 불일치(종료 코드 78)는 다시 떠도 똑같이 멈추므로 첫 종료에서 바로 실패로 본다
    if [[ "$(watched_app_exit_code)" == "$KEY_MISMATCH_EXIT_CODE" ]]; then
      log "app 이 종료 코드 ${KEY_MISMATCH_EXIT_CODE} 로 기동을 멈췄습니다 (암호화 키 불일치)"
      return 1
    fi
    # 기동 중 죽어서 재시작을 반복하면 바로 실패로 본다. Spring 은 죽기 전 수십 초 running(starting) 이라
    # 상태만 보면 놓치므로 재시작 횟수(새 컨테이너 기준)도 본다
    if (( ${restarts:-0} >= 2 )); then
      log "app 이 기동 중 ${restarts}번 재시작했습니다 (기동 실패 반복)"
      return 1
    fi
    case "$status" in
      restarting|exited|dead|missing) down=$((down + 1)); [[ $down -ge 6 ]] && return 1 ;;
      *) down=0 ;;
    esac
    if [[ "$status" == "healthy" ]]; then
      # 앱 컨테이너 IP 가 바뀌었을 수 있으니 nginx 설정(동기화된 파일 포함)을 다시 읽힌다
      docker compose exec -T nginx nginx -s reload >/dev/null 2>&1 || true
      sleep 2
      # nginx 의 default_server(Host 127.0.0.1)가 app 으로 넘긴다 (deploy/nginx/default.conf). 응답은 변수로 받아 본다 (grep -q 파이프는 pipefail 에서 SIGPIPE)
      health="$(docker compose exec -T nginx wget -q -O - http://127.0.0.1/actuator/health 2>/dev/null || true)"
      if [[ "$health" == *'"status":"UP"'* ]]; then
        return 0
      fi
    elif [[ "$status" == "unhealthy" ]]; then
      log "app 헬스체크가 unhealthy 입니다"
      return 1
    fi
    sleep 5
  done
  log "${HEALTH_TIMEOUT_SECONDS}초 안에 healthy 가 되지 않았습니다 (마지막 상태: ${status:-?})"
  return 1
}

PREV_TAG="$(current_tag)"
log "배포: ${PREV_TAG:-없음} → ${NEW_TAG}"

# shellcheck disable=SC2317,SC2329  # trap 으로 부른다
cleanup() {
  stop_app_exit_watch
  if [[ -n "${GHCR_TOKEN:-}" ]]; then
    docker logout ghcr.io >/dev/null 2>&1 || true
  fi
}
trap cleanup EXIT

if [[ -n "${GHCR_TOKEN:-}" ]]; then
  echo "$GHCR_TOKEN" | docker login ghcr.io -u "${GHCR_USER:-github-actions}" --password-stdin >/dev/null
fi

docker compose config -q   # compose 파일·.env 문법 확인
if [[ "${DEPLOY_SKIP_PULL:-0}" != "1" ]]; then
  APP_IMAGE_TAG="$NEW_TAG" docker compose pull -q app
fi
set_tag "$NEW_TAG"

# 처음이면 전체(mysql·redis·nginx·cloudflared)가 뜨고, 이후엔 바뀐 서비스(보통 app)만 다시 만든다
docker compose up -d --remove-orphans
start_app_exit_watch   # 새 app 컨테이너의 첫 종료 코드 (재시작 정책이 곧 다시 띄워도 남는다)

if wait_until_healthy; then
  log "성공: ${IMAGE_REPO}:${NEW_TAG} healthy"
  # 롤백용으로 최근 이미지 몇 개만 남긴다
  docker image ls "$IMAGE_REPO" --format '{{.Tag}}' \
    | grep -vxE "latest|${NEW_TAG}|${PREV_TAG:-__none__}|<none>" \
    | tail -n +"$KEEP_IMAGES" \
    | xargs -r -I{} docker image rm "${IMAGE_REPO}:{}" >/dev/null 2>&1 || true
  docker image prune -f >/dev/null 2>&1 || true
  exit 0
fi

log "실패: 새 이미지가 healthy 가 아닙니다. 최근 로그:"
docker compose logs --no-color --tail=120 app || true

# 암호화 키가 DB 의 데이터를 만든 키와 달라 앱이 기동을 멈췄으면(EncryptionKeyVerifier, 종료 코드 78) 롤백하지 않는다:
# 키 확인이 있는 이전 이미지는 같은 .env 로 똑같이 멈추고, 그 전 이미지는 틀린 키로 떠서 데이터를 섞는다
if app_stopped_for_key_mismatch; then
  log "암호화 키(HAMALOG_ENCRYPTION_KEY)가 DB 의 데이터를 만든 키와 달라 앱이 기동을 멈췄습니다 (종료 코드 ${KEY_MISMATCH_EXIT_CODE}). 롤백하지 않습니다."
  log "위 로그의 Action 대로 .env 의 키를 고치고 docker compose up -d app (DEPLOY.md 10장 '암호화 키')"
  exit 1
fi
stop_app_exit_watch   # 롤백으로 app 컨테이너가 바뀐다

if [[ -n "$PREV_TAG" && "$PREV_TAG" != "$NEW_TAG" && "$PREV_TAG" != "latest" ]]; then
  log "롤백: ${PREV_TAG}"
  set_tag "$PREV_TAG"
  docker compose up -d --no-deps app
  if wait_until_healthy; then
    log "롤백 완료: ${PREV_TAG} 로 동작 중"
  else
    log "롤백한 이미지도 healthy 가 아닙니다. docker compose logs app 으로 확인하세요."
  fi
else
  log "되돌릴 이전 태그가 없습니다 (첫 배포). .env·로그를 확인하세요."
fi
exit 1

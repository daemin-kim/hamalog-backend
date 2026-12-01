# shellcheck shell=bash
# deploy.sh·restore.sh 공용 (source 해서 쓴다): app 이 암호화 키 불일치로 기동을 멈췄는지 알아본다.
#
# 앱(EncryptionKeyVerifier)은 HAMALOG_ENCRYPTION_KEY 가 DB 의 데이터를 만든 키와 다르면 종료 코드 78(EX_CONFIG)로 끝난다
# (EncryptionKeyMismatchException.EXIT_CODE). 이 값으로 판단한다:
#   1. compose 의 restart: unless-stopped 가 곧바로 다시 띄우면 docker inspect 의 .State.ExitCode 는 0.1초쯤 뒤 0 으로 돌아간다
#      (다시 running). 그래서 컨테이너를 띄운 직후부터 docker wait 로 첫 종료 코드를 받아 둔다 (start_app_exit_watch).
#   2. 그걸 받지 못했으면 지금 멈춰 있는(exited·dead·restarting) 컨테이너의 .State.ExitCode.
#   3. 그래도 모르면 로그를 변수로 먼저 받고 줄 맨 앞의 [ENCRYPTION_KEY_MISMATCH] (기동 실패 설명의 첫 줄)만 본다.
# 예전에는 `docker compose logs app | grep -q ENCRYPTION_KEY_MISMATCH` 였는데, set -o pipefail 에서 grep -q 가 먼저 끝나면
# compose 가 SIGPIPE(141)로 죽어 파이프가 거짓이 되어 키 불일치인데 롤백했다 (10번 중 9번). 줄 중간까지 보면
# 인증 없는 GET /ENCRYPTION_KEY_MISMATCH 의 404 로그 한 줄로 그 글자를 심을 수도 있었다.

KEY_MISMATCH_EXIT_CODE=78
KEY_MISMATCH_LOG_MARKER='[ENCRYPTION_KEY_MISMATCH]'
APP_EXIT_FILE=""
APP_EXIT_WATCH_PID=""

# 지금 app 컨테이너가 처음 끝날 때의 종료 코드를 백그라운드로 기다려 파일에 남긴다 (docker compose up -d 직후에 부른다)
start_app_exit_watch() {
  stop_app_exit_watch
  APP_EXIT_FILE="$(mktemp "${TMPDIR:-/tmp}/hamalog-app-exit.XXXXXX")"
  local cid
  cid="$(docker compose ps -q app 2>/dev/null || true)"
  [[ -n "$cid" ]] || return 0
  docker wait "$cid" > "$APP_EXIT_FILE" 2>/dev/null &
  APP_EXIT_WATCH_PID=$!
}

stop_app_exit_watch() {
  if [[ -n "$APP_EXIT_WATCH_PID" ]]; then
    kill "$APP_EXIT_WATCH_PID" 2>/dev/null || true
    wait "$APP_EXIT_WATCH_PID" 2>/dev/null || true
  fi
  APP_EXIT_WATCH_PID=""
  if [[ -n "$APP_EXIT_FILE" ]]; then
    rm -f "$APP_EXIT_FILE"
  fi
  APP_EXIT_FILE=""
}

# start_app_exit_watch 이후 app 이 한 번이라도 끝났으면 그 종료 코드 (아직이면 빈 값)
watched_app_exit_code() {
  if [[ -n "$APP_EXIT_FILE" && -s "$APP_EXIT_FILE" ]]; then
    tr -cd '0-9' < "$APP_EXIT_FILE"
  fi
}

# app 이 끝났다면 그 종료 코드, 모르면 빈 값
app_exit_code() {
  local code cid status exit_code
  code="$(watched_app_exit_code)"
  if [[ -z "$code" ]]; then
    cid="$(docker compose ps -a -q app 2>/dev/null || true)"
    if [[ -n "$cid" ]]; then
      read -r status exit_code <<<"$(docker inspect -f '{{.State.Status}} {{.State.ExitCode}}' "$cid" 2>/dev/null || true)"
      case "${status:-}" in
        exited|dead|restarting) code="${exit_code:-}" ;;
      esac
    fi
  fi
  printf '%s' "$code"
}

# app 이 암호화 키 불일치로 기동을 멈췄는지 (참이면 0)
app_stopped_for_key_mismatch() {
  local code logs
  code="$(app_exit_code)"
  if [[ -n "$code" ]]; then
    [[ "$code" == "$KEY_MISMATCH_EXIT_CODE" ]]
    return
  fi
  # 종료 코드를 모를 때만. 파이프로 grep -q 하지 않는다 (위 SIGPIPE)
  logs="$(docker compose logs --no-color --no-log-prefix --tail=400 app 2>/dev/null || true)"
  [[ $'\n'"$logs" == *$'\n'"$KEY_MISMATCH_LOG_MARKER"* ]]
}

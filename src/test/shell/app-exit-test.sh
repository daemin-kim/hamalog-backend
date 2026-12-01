#!/usr/bin/env bash
# deploy/scripts/lib/app-exit.sh (deploy.sh·restore.sh 의 '암호화 키 불일치로 멈췄나' 판단) 시험. 실제 docker 없이 가짜 docker 명령으로.
#
#   bash src/test/shell/app-exit-test.sh       # ./gradlew test 의 DeployScriptKeyMismatchTest 도 이걸 실행한다
#
# 스크립트와 같이 set -euo pipefail 에서 돈다. 실패하면 0 이 아닌 값으로 끝나고 어느 경우인지 출력한다.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../.." && pwd)"
WORK="$(mktemp -d "${TMPDIR:-/tmp}/hamalog-app-exit-test.XXXXXX")"
export FAKE_DOCKER="$WORK/docker-state"
mkdir -p "$WORK/bin" "$FAKE_DOCKER"
export TMPDIR="$WORK"
PATH="$WORK/bin:$PATH"

# 가짜 docker: $FAKE_DOCKER 의 파일로 응답을 정한다
#   cid            docker compose ps [-a] -q app 의 출력 (없으면 빈 값 = 컨테이너 없음)
#   inspect        docker inspect -f '{{.State.Status}} {{.State.ExitCode}}' 의 출력
#   logs           docker compose logs 가 그대로 내보낼 파일 (logs-fail 이 있으면 오류로 끝남)
#   wait           docker wait 가 (wait-delay 초 뒤) 출력할 종료 코드. 'block' 이면 끝나지 않음, 없으면 오류로 끝남
cat > "$WORK/bin/docker" <<'FAKE'
#!/usr/bin/env bash
state="$FAKE_DOCKER"
case "$1 ${2:-}" in
  "compose ps")
    cat "$state/cid" 2>/dev/null || true ;;
  "compose logs")
    [[ -e "$state/logs-fail" ]] && { echo "service \"app\" is not running" >&2; exit 1; }
    cat "$state/logs" ;;
  "inspect "*)
    cat "$state/inspect" 2>/dev/null || { echo "No such object" >&2; exit 1; } ;;
  "wait "*)
    [[ -e "$state/wait" ]] || { echo "No such container" >&2; exit 1; }
    if [[ "$(cat "$state/wait")" == block ]]; then
      exec sleep 300
    fi
    sleep "$(cat "$state/wait-delay" 2>/dev/null || echo 0)"
    cat "$state/wait" ;;
  *)
    echo "fake docker: 모르는 명령 $*" >&2; exit 99 ;;
esac
FAKE
chmod +x "$WORK/bin/docker"

# shellcheck source-path=SCRIPTDIR source=../../../deploy/scripts/lib/app-exit.sh
source "$ROOT/deploy/scripts/lib/app-exit.sh"
trap 'stop_app_exit_watch; rm -rf "$WORK"' EXIT

FAILED=0
pass() { printf 'ok   - %s\n' "$1"; }
fail() { printf 'FAIL - %s\n' "$1"; FAILED=1; }

reset_state() {
  stop_app_exit_watch
  rm -rf "$FAKE_DOCKER"
  mkdir -p "$FAKE_DOCKER"
  printf 'cid-app\n' > "$FAKE_DOCKER/cid"
  printf 'running 0\n' > "$FAKE_DOCKER/inspect"
  normal_log > "$FAKE_DOCKER/logs"
}

normal_log() {
  printf '%s\n' \
    '2026-12-01 03:30:00.000 [INFO ] [] c.H.HamalogApplication - Starting HamalogApplication' \
    '2026-12-01 03:30:05.000 [INFO ] [] o.f.c.i.c.DbMigrate - Successfully applied 1 migration'
}

# Spring Boot 의 LoggingFailureAnalysisReporter 가 내는 모양 그대로 (EncryptionKeyMismatchExitCodeTest 가 실제 출력으로 확인)
failure_report() {
  printf '%s\n' \
    '2026-12-01 03:30:09.000 [ERROR] [] o.s.b.d.LoggingFailureAnalysisReporter - ' \
    '' \
    '***************************' \
    'APPLICATION FAILED TO START' \
    '***************************' \
    '' \
    'Description:' \
    '' \
    '[ENCRYPTION_KEY_MISMATCH] 암호화 키(HAMALOG_ENCRYPTION_KEY)가 이 DB 의 개인정보를 암호화한 키와 다릅니다. 기동을 멈춥니다.' \
    '' \
    '  DB 에 기록된 키 지문: 16a000cf1e45ea99 (app_setting 의 encryption.key-fingerprint)'
}

# 인증 없이 누구나 남길 수 있는 줄 (L1: GET /ENCRYPTION_KEY_MISMATCH 의 404 INFO 로그 등) - 줄 맨 앞이 아니다
planted_log() {
  printf '%s\n' \
    '2026-12-01 03:31:00.000 [INFO ] [abc] o.s.w.s.r.ResourceHttpRequestHandler - No static resource ENCRYPTION_KEY_MISMATCH.' \
    '2026-12-01 03:31:01.000 [WARN ] [abd] c.H.e.GlobalExceptionHandler - 404 GET /[ENCRYPTION_KEY_MISMATCH] 암호화 키'
}

# 줄이 많은 로그 (실제 compose 는 --tail 로 자르지만, 옛 grep -q 파이프의 SIGPIPE 를 확실히 재현하려고 길게)
long_log_with() {
  "$@"
  local i
  for ((i = 0; i < 20000; i++)); do
    printf '2026-12-01 03:30:10.%03d [INFO ] [] c.H.s.SomeService - 아무 로그 한 줄 %d\n' $((i % 1000)) "$i"
  done
}

expect_mismatch() {
  if app_stopped_for_key_mismatch; then pass "$1"; else fail "$1 (키 불일치로 봐야 함)"; fi
}

expect_no_mismatch() {
  if app_stopped_for_key_mismatch; then fail "$1 (키 불일치가 아님)"; else pass "$1"; fi
}

wait_for_watch() {
  local i
  for ((i = 0; i < 50; i++)); do
    [[ -n "$(watched_app_exit_code)" ]] && return 0
    sleep 0.1
  done
  return 1
}

# ---------- 종료 코드로 판단 ----------

reset_state
printf '78\n' > "$FAKE_DOCKER/wait"
start_app_exit_watch
wait_for_watch || fail "docker wait 결과를 받지 못함"
# 재시작 정책으로 다시 떠서 inspect 는 running/0 (실제 docker 에서 0.1초 뒤 그렇게 된다)
if [[ "$(watched_app_exit_code)" == 78 ]]; then
  pass "docker wait 로 첫 종료 코드 78 을 받아 둔다"
else
  fail "docker wait 로 첫 종료 코드 78 을 받아 둔다"
fi
expect_mismatch "재시작돼 State.ExitCode 가 0 이어도 받아 둔 78 → 키 불일치"

reset_state
printf '1\n' > "$FAKE_DOCKER/wait"
long_log_with failure_report > "$FAKE_DOCKER/logs"
start_app_exit_watch
wait_for_watch || fail "docker wait 결과를 받지 못함"
expect_no_mismatch "다른 종료 코드(1)면 로그와 상관없이 아님 (로그는 종료 코드를 모를 때만)"

reset_state
printf 'restarting 78\n' > "$FAKE_DOCKER/inspect"
start_app_exit_watch   # docker wait 실패 (감시 못 함)
expect_mismatch "감시 결과가 없으면 재시작 대기 중(restarting) 컨테이너의 State.ExitCode 78"

reset_state
printf 'exited 78\n' > "$FAKE_DOCKER/inspect"
expect_mismatch "감시하지 않았어도 멈춘(exited) 컨테이너의 State.ExitCode 78"

reset_state
printf 'exited 1\n' > "$FAKE_DOCKER/inspect"
planted_log > "$FAKE_DOCKER/logs"
expect_no_mismatch "멈춘 컨테이너의 State.ExitCode 1 → 아님"

# ---------- 종료 코드를 모를 때 (running 이고 감시 결과 없음): 로그 ----------

reset_state
long_log_with failure_report > "$FAKE_DOCKER/logs"
expect_mismatch "긴 로그 앞쪽의 기동 실패 설명 [ENCRYPTION_KEY_MISMATCH] (줄 맨 앞) → 키 불일치 (SIGPIPE 없음)"
# 옛 방식 재현: 같은 로그를 파이프로 grep -q 하면 pipefail 에서 compose(여기선 cat)가 141 로 죽어 놓친다
if docker compose logs --no-color --tail=400 app 2>/dev/null | grep -q 'ENCRYPTION_KEY_MISMATCH'; then
  printf 'note - 옛 grep -q 파이프가 이번에는 통과 (SIGPIPE 재현 안 됨)\n'
else
  pass "옛 'logs | grep -q' 는 pipefail 에서 같은 로그를 놓친다 (재현)"
fi

reset_state
{ normal_log; planted_log; long_log_with planted_log; } > "$FAKE_DOCKER/logs"
expect_no_mismatch "404 로그 등 줄 중간에 심은 ENCRYPTION_KEY_MISMATCH 는 무시"

reset_state
touch "$FAKE_DOCKER/logs-fail"
expect_no_mismatch "로그를 못 읽어도(compose 오류) set -e 로 죽지 않고 아님"

reset_state
: > "$FAKE_DOCKER/cid"
: > "$FAKE_DOCKER/logs"
start_app_exit_watch
expect_no_mismatch "app 컨테이너가 없으면 아님"

# ---------- 감시 정리 ----------

reset_state
printf 'block\n' > "$FAKE_DOCKER/wait"
start_app_exit_watch
watch_pid="$APP_EXIT_WATCH_PID"
watch_file="$APP_EXIT_FILE"
if [[ -z "$(watched_app_exit_code)" ]]; then
  pass "아직 끝나지 않았으면 감시 결과는 빈 값"
else
  fail "아직 끝나지 않았으면 감시 결과는 빈 값"
fi
stop_app_exit_watch
if kill -0 "$watch_pid" 2>/dev/null || [[ -e "$watch_file" ]]; then
  fail "stop_app_exit_watch 가 docker wait 를 끝내고 임시 파일을 지운다"
else
  pass "stop_app_exit_watch 가 docker wait 를 끝내고 임시 파일을 지운다"
fi

if [[ $FAILED -ne 0 ]]; then
  echo "app-exit-test: 실패가 있습니다" >&2
  exit 1
fi
echo "app-exit-test: 모두 통과"

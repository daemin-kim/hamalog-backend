#!/usr/bin/env bash
# 웹(hamalog-app 의 Expo 웹 export) 릴리스를 풀어 놓고 current 링크를 바꾼다. 되돌리기도 이 스크립트로.
#
#   /opt/hamalog/scripts/deploy-web.sh /tmp/hamalog-web-<sha12>.tar.gz   # 앱 저장소 CI 가 scp 뒤 SSH 로 실행 (sudo 없이 배포 계정으로)
#   /opt/hamalog/scripts/deploy-web.sh <tarball> <이름표>                 # 이름표를 직접 줄 때 (영문·숫자·._- 40자까지)
#   /opt/hamalog/scripts/deploy-web.sh --rollback                         # 직전 릴리스로 (한 번 더 하면 그 전으로)
#   /opt/hamalog/scripts/deploy-web.sh --list                             # 릴리스 목록 (* 지금, - 직전)
#
# tarball: export 폴더(dist)의 '내용'을 묶은 것 - 맨 위에 index.html.   예) tar -C dist -czf hamalog-web-<sha12>.tar.gz .
#   절대 경로·'..'·링크(심볼릭·하드)·장치 파일이 하나라도 있으면 아무것도 바꾸지 않고 거절한다 (nginx 는 링크를 따라가므로
#   링크 하나로 서버의 다른 파일이 공개될 수 있다). 파일 이름이 hamalog-web-<sha>.tar.gz 면 그 sha 를 이름표로 쓴다.
#   tarball 은 지우지 않는다 (CI 가 지운다).
# 폴더 (WEB_DIR, 기본 /opt/hamalog/web - nginx 컨테이너에는 /srv/hamalog/web 으로 읽기 전용, deploy/nginx/web.conf):
#   releases/<YYYYmmdd-HHMMSS>[-<이름표>]/   이름 순서 = 올린 순서
#   current  → releases/…   nginx 가 서빙하는 릴리스
#   previous → releases/…   바꾸기 직전의 current (그때 열어 둔 화면이 나중에 받는 해시 파일을 nginx 가 여기서 찾는다)
# 링크는 상대 경로 (컨테이너 안에서도 같은 폴더). 바꾸기는 rename 한 번이라 요청이 두 릴리스에 걸치지 않고, nginx reload 도 필요 없다.
# 최근 KEEP_RELEASES(기본 3)개와 current·previous 가 가리키는 릴리스만 남긴다.
# 환경변수: WEB_DIR · KEEP_RELEASES · MAX_TARBALL_MB (기본 100)
set -euo pipefail
export LC_ALL=C   # 릴리스 이름 정렬을 바이트 순서로

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
WEB_DIR="${WEB_DIR:-$SCRIPT_DIR/../web}"
KEEP_RELEASES="${KEEP_RELEASES:-3}"
MAX_TARBALL_MB="${MAX_TARBALL_MB:-100}"

log() { printf '[deploy-web %s] %s\n' "$(date '+%H:%M:%S')" "$*"; }
die() { log "$*" >&2; exit 1; }
usage() { sed -n '2,7p' "$0" | sed 's/^# \{0,1\}//' >&2; exit 2; }

[[ "$KEEP_RELEASES" =~ ^[1-9][0-9]*$ ]] || die "KEEP_RELEASES 는 1 이상 정수: $KEEP_RELEASES"
[[ "$MAX_TARBALL_MB" =~ ^[1-9][0-9]*$ ]] || die "MAX_TARBALL_MB 는 1 이상 정수: $MAX_TARBALL_MB"

MODE=deploy TARBALL="" LABEL=""
case "${1:-}" in
  --rollback) [[ $# -eq 1 ]] || usage; MODE=rollback ;;
  --list) [[ $# -eq 1 ]] || usage; MODE=list ;;
  ""|-h|--help|-*) usage ;;
  *)
    [[ $# -le 2 ]] || usage
    TARBALL="$1"
    LABEL="${2:-}"
    # 상대 경로는 아래 cd 전에 절대 경로로
    [[ "$TARBALL" == /* ]] || TARBALL="$PWD/$TARBALL"
    ;;
esac

[[ -d "$WEB_DIR/releases" ]] || die "$WEB_DIR/releases 가 없습니다. sudo ./scripts/server-bootstrap.sh 를 다시 실행하세요 (배포 계정 소유로 만든다)"
[[ -w "$WEB_DIR" && -w "$WEB_DIR/releases" ]] \
  || die "$WEB_DIR 에 쓸 수 없습니다 ($(id -un)). sudo chown -R $(id -un): $WEB_DIR"
cd "$WEB_DIR"
WEB_DIR="$PWD"   # 안내 메시지용 (…/scripts/../web → /opt/hamalog/web)
# 이 아래 경로는 전부 WEB_DIR 기준 상대 경로

# 동시에 두 배포가 링크를 바꾸지 않게 (CI 재실행·수동 롤백이 겹칠 때)
exec 9>.deploy-web.lock
flock -w 300 9 || die "다른 웹 배포가 5분 넘게 끝나지 않습니다 ($WEB_DIR/.deploy-web.lock)"

shopt -s nullglob

# releases/ 아래 릴리스 이름들 (오래된 것부터). 풀고 있는 임시 폴더(.incoming-*)는 빼고
releases() {
  local d
  for d in releases/*/; do
    d="${d%/}"
    printf '%s\n' "${d#releases/}"
  done
}

# 링크가 가리키는 릴리스 이름 (없거나 깨졌으면 빈 값)
link_target() {
  local t
  [[ -L "$1" ]] || return 0
  t="$(readlink "$1")"
  t="${t#releases/}"
  [[ -n "$t" && "$t" != */* && -d "releases/$t" ]] && printf '%s' "$t"
  return 0
}

# 링크를 원자적으로 바꾼다: 임시 링크를 만들고 rename (mv -T: 기존 링크가 가리키는 폴더 '안'으로 옮기지 않게)
set_link() {
  local name="$1" release="$2" tmp=".$1.tmp.$$"
  ln -sfn "releases/$release" "$tmp"
  mv -Tf "$tmp" "$name"
}

switch_to() {
  local target="$1" cur
  cur="$(link_target current)"
  if [[ -n "$cur" && "$cur" != "$target" ]]; then
    set_link previous "$cur"
  fi
  set_link current "$target"
}

prune() {
  local cur prev r i=0 n
  cur="$(link_target current)"
  prev="$(link_target previous)"
  local -a all
  mapfile -t all < <(releases)
  n=${#all[@]}
  for r in "${all[@]}"; do
    i=$((i + 1))
    (( i > n - KEEP_RELEASES )) && break
    [[ "$r" == "$cur" || "$r" == "$prev" ]] && continue
    rm -rf -- "releases/$r"
    log "지움: releases/$r"
  done
}

show() {
  local cur prev r mark
  cur="$(link_target current)"
  prev="$(link_target previous)"
  while IFS= read -r r; do
    [[ -n "$r" ]] || continue
    mark=" "
    [[ "$r" == "$prev" ]] && mark="-"
    [[ "$r" == "$cur" ]] && mark="*"
    printf '  %s %s\n' "$mark" "$r"
  done < <(releases)
  if [[ -n "$cur" ]]; then
    log "지금 릴리스: $cur ($WEB_DIR/releases/$cur)"
  else
    log "지금 릴리스: 없음 (hamalog.shop 은 404)"
  fi
}

case "$MODE" in
  list)
    show
    exit 0
    ;;
  rollback)
    cur="$(link_target current)"
    [[ -n "$cur" ]] || die "current 링크가 없어 되돌릴 기준이 없습니다"
    target=""
    while IFS= read -r r; do
      [[ "$r" < "$cur" ]] && target="$r"
    done < <(releases)
    [[ -n "$target" ]] || die "$cur 보다 이전 릴리스가 없습니다 (--list 로 확인)"
    switch_to "$target"
    log "되돌림: $cur → $target"
    show
    exit 0
    ;;
esac

# ---------- 배포 ----------
[[ -f "$TARBALL" && -r "$TARBALL" ]] || die "tarball 을 읽을 수 없습니다: $TARBALL"
size=$(wc -c <"$TARBALL")
(( size > 0 )) || die "tarball 이 비어 있습니다: $TARBALL"
(( size <= MAX_TARBALL_MB * 1024 * 1024 )) || die "tarball 이 ${MAX_TARBALL_MB}MB 를 넘습니다 (${size} 바이트). MAX_TARBALL_MB 로 조정"

if [[ -z "$LABEL" ]]; then
  base="$(basename "$TARBALL")"
  if [[ "$base" =~ ^hamalog-web-([A-Za-z0-9]{7,40})\.(tar\.gz|tgz|tar)$ ]]; then
    LABEL="${BASH_REMATCH[1]}"
  fi
fi
[[ -z "$LABEL" || "$LABEL" =~ ^[A-Za-z0-9_.-]{1,40}$ ]] || die "이름표는 영문·숫자·._- 40자까지: $LABEL"
[[ "$LABEL" != .* ]] || die "이름표는 . 으로 시작할 수 없습니다: $LABEL"

RELEASE="$(date '+%Y%m%d-%H%M%S')${LABEL:+-$LABEL}"
[[ ! -e "releases/$RELEASE" ]] || die "releases/$RELEASE 가 이미 있습니다 (1초 뒤 다시)"

# 1) 목록 검사 (풀기 전에). 출력은 변수로 받는다 - 긴 출력을 grep -q 로 파이프하면 pipefail 에서 SIGPIPE 로 거짓이 된다.
#    -P: 이름을 저장된 그대로 (빼면 GNU tar 가 앞의 / 를 떼고 보여 줘서 절대 경로를 못 알아본다. 풀 때는 -P 없이)
names="$(tar -tPf "$TARBALL")" || die "tar 로 읽지 못했습니다: $TARBALL"
verbose="$(tar -tvPf "$TARBALL")" || die "tar 로 읽지 못했습니다: $TARBALL"

has_index=0 count=0
while IFS= read -r name; do
  [[ -n "$name" ]] || continue
  count=$((count + 1))
  [[ "$name" != /* ]] || die "절대 경로가 있습니다: $name"
  [[ "/$name/" != *"/../"* ]] || die "'..' 경로가 있습니다: $name"
  rel="$name"
  while [[ "$rel" == ./* ]]; do rel="${rel#./}"; done
  [[ "$rel" == "index.html" ]] && has_index=1
done <<<"$names"
(( count > 0 )) || die "tarball 이 비어 있습니다"
(( has_index == 1 )) || die "맨 위에 index.html 이 없습니다 (tar -C dist -czf … . 처럼 dist 의 내용을 묶었는지 확인)"

# 항목 종류: 일반 파일(-)과 폴더(d)만. 심볼릭 링크(l)·하드 링크(h)·장치·FIFO 는 거절
while IFS= read -r line; do
  [[ -n "$line" ]] || continue
  case "${line:0:1}" in
    -|d) ;;
    *) die "일반 파일·폴더가 아닌 항목이 있습니다: $line" ;;
  esac
done <<<"$verbose"

# 2) 임시 폴더에 풀고 다시 확인한 뒤 rename 으로 releases/ 에 넣는다
INCOMING="releases/.incoming-$RELEASE"
cleanup() { [[ -n "${INCOMING:-}" && -e "$INCOMING" ]] && rm -rf -- "$INCOMING"; return 0; }
trap cleanup EXIT
rm -rf -- releases/.incoming-*   # 예전에 중간에 끊긴 배포의 찌꺼기 (잠금을 잡고 있으니 진행 중인 것은 없다)
mkdir -- "$INCOMING"
tar -xf "$TARBALL" -C "$INCOMING" --no-same-owner --no-same-permissions --warning=no-unknown-keyword

[[ -f "$INCOMING/index.html" ]] || die "풀어 보니 index.html 이 없습니다"
odd="$(find "$INCOMING" ! -type f ! -type d -print -quit)"
[[ -z "$odd" ]] || die "일반 파일·폴더가 아닌 항목이 있습니다: ${odd#"$INCOMING"/}"
# nginx(컨테이너 안 nginx 계정)가 읽을 수 있게, 쓰기는 배포 계정만
chmod -R u=rwX,go=rX -- "$INCOMING"
files=$(find "$INCOMING" -type f | wc -l)
mv -T -- "$INCOMING" "releases/$RELEASE"
INCOMING=""

# 3) 링크 바꾸기 → 정리
prev="$(link_target current)"
switch_to "$RELEASE"
log "배포: ${prev:-없음} → $RELEASE (파일 $((files)) 개, $(du -sh "releases/$RELEASE" | cut -f1))"
prune
show

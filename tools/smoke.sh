#!/usr/bin/env bash
# 실제 Paper 서버를 켜서 플러그인을 올리고 맵을 지어 본다. CI 에서 쓴다.
# 사용: tools/smoke.sh <dist 폴더> <작업 폴더>
set -u
DIST=$(realpath "$1")
WORK=$2
UA="blockdead-ci (https://github.com/luckyguyS2/blockdead)"
mkdir -p "$WORK" && cd "$WORK"

URL=$(curl -s -H "User-Agent: $UA" https://fill.papermc.io/v3/projects/paper/versions/26.3/builds/latest \
  | jq -r '.downloads."server:default".url')
echo "paper: $URL"
curl -s -H "User-Agent: $UA" -o paper.jar "$URL" || exit 1

echo "eula=true" > eula.txt
cat > server.properties <<'PROPS'
online-mode=false
spawn-protection=0
view-distance=4
simulation-distance=4
PROPS
mkdir -p plugins/BlockDead/modules
cp "$DIST/blockdead-loader.jar" plugins/
cp "$DIST/blockdead-game.jar" plugins/BlockDead/modules/current.jar

FAIL=0
run() {  # $1: 이름, 나머지: 콘솔 명령
  local name=$1; shift
  rm -f in; mkfifo in
  (tail -f in | java -Xmx2G -jar paper.jar --nogui > "run-$name.log" 2>&1) &
  exec 3>in
  for i in $(seq 1 600); do
    grep -q "Done (" "run-$name.log" && break
    sleep 1
  done
  if ! grep -q "Done (" "run-$name.log"; then echo "서버가 켜지지 않음 ($name)"; FAIL=1; fi
  for cmd in "$@"; do
    echo "> $cmd"
    echo "$cmd" >&3
    for i in $(seq 1 180); do
      grep -q "다 지었습니다\|BD 오류 #[2-9]\|맵 생성기 오류" "run-$name.log" && break
      sleep 1
    done
  done
  sleep 3
  echo "stop" >&3
  for i in $(seq 1 120); do
    pgrep -f paper.jar > /dev/null || break
    sleep 1
  done
  exec 3>&-
  pkill -f "tail -f in" || true
  pkill -f paper.jar || true
}

run first "bd arena build rustyard confirm 20261204"
run second "bd arena build rustyard confirm 20261204"

for f in run-first.log run-second.log; do
  echo "===== $f (BlockDead, 오류) ====="
  tail -n 40 "$f"
  grep -n -i "blockdead\|\[BD\]\|error\|exception\|datapack\|data pack\|안개\|지었\|맵" "$f" | head -150
done
grep -q "다 지었습니다" run-first.log || { echo "맵을 짓지 못함 (첫 실행)"; FAIL=1; }
grep -q "안개 있음" run-second.log || { echo "두 번째 실행에서 안개 바이옴이 없음"; FAIL=1; }
grep -q "다 지었습니다" run-second.log || { echo "맵을 짓지 못함 (두 번째 실행)"; FAIL=1; }
mkdir -p out
cp run-*.log out/ 2>/dev/null
cp plugins/BlockDead/maps/*.png out/ 2>/dev/null
cp -r plugins/BlockDead/errors out/ 2>/dev/null
cp plugins/BlockDead/arenas/*.yml out/ 2>/dev/null
exit $FAIL

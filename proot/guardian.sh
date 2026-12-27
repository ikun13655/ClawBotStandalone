#!/bin/sh
# 微信 ClawBot 独立版 · 守护脚本（在 proot 的 Ubuntu rootfs 内运行）
#   - 记录自己的 pid 到 guardian.pid；拉起 node bot.mjs 后把子进程 pid 写到 bot.pid
#   - bot.mjs 退出后 15~20 秒内自动重新拉起；收到 TERM/INT/HUP 时带走子进程后退出
#   - 由 proot-start-inner.sh 以前台 exec 方式拉起（guardian 就是 proot 的初始进程，死循环保持 proot 一直活着）
#   - 宿主 start.sh 把 proot 整体 setsid 放后台；guardian 退出则整个 proot 随之结束
DIR="$(cd "$(dirname "$0")" && pwd)" || exit 1
cd "$DIR" || exit 1

export HOME="${HOME:-/root}"
export PATH="/opt/node/bin:/usr/local/bin:/usr/bin:/bin:$PATH"
export NODE_OPTIONS="--dns-result-order=ipv4first"
export CLAWBOT_CONFIG="${CLAWBOT_CONFIG:-/root/.clawbot/config.json}"
export CLAWBOT_STATE="${CLAWBOT_STATE:-$DIR/sessions.json}"
export CLAWBOT_LOG="${CLAWBOT_LOG:-$DIR/bot.log}"

# 精确判断：是否存在 `sh <脚本路径>` 或 `node <js路径>` 的进程（不依赖 procps；纯 shell case，无 grep 自匹配问题）
script_running() { # $1 = 绝对脚本路径；排除自己($$)
  for c in /proc/[0-9]*/cmdline; do
    [ -f "$c" ] || continue
    pid="${c#/proc/}"; pid="${pid%/cmdline}"
    [ "$pid" = "$$" ] && continue
    cmd=$(tr '\000' ' ' < "$c" 2>/dev/null) || continue
    case "$cmd" in
      "sh $1 "|"/bin/sh $1 "|"/usr/bin/sh $1 ") return 0 ;;
    esac
  done
  return 1
}
node_running() { # $1 = 绝对 js 路径
  for c in /proc/[0-9]*/cmdline; do
    [ -f "$c" ] || continue
    pid="${c#/proc/}"; pid="${pid%/cmdline}"
    [ "$pid" = "$$" ] && continue
    cmd=$(tr '\000' ' ' < "$c" 2>/dev/null) || continue
    case "$cmd" in
      "node $1 "|"/opt/node/bin/node $1 ") return 0 ;;
    esac
  done
  return 1
}

# 注意：本脚本是由 proot-start-inner.sh `exec sh guardian.sh` 变成的初始进程，自己就是 guardian；
# script_running 已排除 $$，所以这里的「已有 guardian」只会是异常双开时的另一个实例。
if script_running "$DIR/guardian.sh"; then
  echo "[guardian] $(date '+%F %T') 已有 guardian 在运行，本实例(pid=$$)退出" >> "$DIR/guardian.log"
  exit 0
fi

echo "$$" > "$DIR/guardian.pid"
rm -f "$DIR/.guardian.stop"

CHILD=""
NAP=""
# 可被信号打断的 sleep：放后台再 wait，这样收到 TERM 时 trap 能立刻执行（不用等 sleep 结束）
nap() {
  sleep "$1" &
  NAP=$!
  wait "$NAP" 2>/dev/null
  NAP=""
}
cleanup() {
  echo "[guardian] $(date '+%F %T') 收到停止信号，退出 (pid=$$)" >> "$DIR/guardian.log"
  if [ -n "$NAP" ]; then kill "$NAP" 2>/dev/null; fi
  if [ -n "$CHILD" ] && kill -0 "$CHILD" 2>/dev/null; then
    kill "$CHILD" 2>/dev/null
    sleep 1
    kill -9 "$CHILD" 2>/dev/null
  fi
  rm -f "$DIR/guardian.pid" "$DIR/bot.pid"
  exit 0
}
trap cleanup TERM INT HUP

echo "[guardian] $(date '+%F %T') guardian started (pid=$$, dir=$DIR, config=$CLAWBOT_CONFIG)" >> "$DIR/guardian.log"

while true; do
  if [ -f "$DIR/.guardian.stop" ]; then
    echo "[guardian] $(date '+%F %T') 发现 .guardian.stop，退出" >> "$DIR/guardian.log"
    rm -f "$DIR/.guardian.stop" "$DIR/guardian.pid" "$DIR/bot.pid"
    exit 0
  fi
  if node_running "$DIR/bot.mjs"; then
    # 已有 bot.mjs 在跑（自己的子进程，或上次残留）：不重复拉起
    nap 15
    continue
  fi
  NODE_BIN="/opt/node/bin/node"
  [ -x "$NODE_BIN" ] || NODE_BIN="node"
  echo "[guardian] $(date '+%F %T') starting bot.mjs ($NODE_BIN)" >> "$DIR/bot.log"
  "$NODE_BIN" "$DIR/bot.mjs" >> "$DIR/bot.log" 2>&1 &
  CHILD=$!
  echo "$CHILD" > "$DIR/bot.pid"
  nap 3
  nap 12
done

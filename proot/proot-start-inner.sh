#!/bin/sh
# 微信 ClawBot 独立版 · 内层启动入口（在 proot 的 Ubuntu rootfs 内运行）
# 由宿主 /data/adb/clawbot/start.sh 这样调起（路径作为 argv 传入，不拼 shell 字符串）：
#   proot ... /usr/bin/env -i HOME=/root PATH=... CLAWBOT_CONFIG=... /bin/sh -c 'exec sh "$0"' /opt/clawbot/app/proot-start-inner.sh
#
# 关键（v2.0.1 修复）：这个脚本是 proot 的「初始进程」。以前把 guardian 放后台后自己 exit 0，
# 初始进程一退出 proot 主进程随之结束，被 ptrace 跟踪的 guardian 会失去 proot 的路径翻译（或被杀），
# bot 永远起不来。现在改成「前台 exec guardian」：guardian 是死循环，proot 主进程就一直活着；
# 宿主 start.sh 已经用 setsid 把 proot 放后台，不需要在 proot 内再后台化。
DIR="$(cd "$(dirname "$0")" && pwd)" || { echo "[inner] 无法定位目录"; exit 1; }
cd "$DIR" || { echo "[inner] cd $DIR 失败"; exit 1; }
if [ ! -f "$DIR/guardian.sh" ]; then
  echo "[inner] ERR: 找不到 $DIR/guardian.sh（rootfs 不完整？）"
  exit 1
fi

export HOME="${HOME:-/root}"
export PATH="/opt/node/bin:/usr/local/bin:/usr/bin:/bin:$PATH"
export CLAWBOT_CONFIG="${CLAWBOT_CONFIG:-/root/.clawbot/config.json}"
export CLAWBOT_STATE="${CLAWBOT_STATE:-$DIR/sessions.json}"
export CLAWBOT_LOG="${CLAWBOT_LOG:-$DIR/bot.log}"

echo "[inner] $(date '+%F %T') 前台 exec guardian.sh（proot 主进程将一直保持运行）" >> "$DIR/guardian.log" 2>/dev/null
exec sh "$DIR/guardian.sh"

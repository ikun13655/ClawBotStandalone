#!/system/bin/sh
# /data/adb/clawbot/diag.sh —— 只读启动诊断（不修改任何文件、不杀进程）
# 用法：sh /data/adb/clawbot/diag.sh         完整诊断（1~3 秒内返回）
#       sh /data/adb/clawbot/diag.sh quick   只输出一行摘要（给状态卡片用）
# 性能（v2.0.2）：只做「一次」进程快照（ps -A -o PID,ARGS / pgrep / 单次 /proc 兜底），纯 shell 匹配，不再每个 pid fork 一个 tr。
BASE=/data/adb/clawbot
CFG="$BASE/config.data"
LOG="$BASE/start.log"

valid_abs_path() {
  case "$1" in /*) ;; *) return 1 ;; esac
  case "$1" in *..*|*//*) return 1 ;; esac
  bad=$(printf '%s' "$1" | LC_ALL=C tr -d 'A-Za-z0-9/._-' 2>/dev/null)
  [ -z "$bad" ] || return 1
  return 0
}

read_pidfile() { # 文件不存在不报错
  if [ -f "$1" ]; then tr -dc '0-9' < "$1" 2>/dev/null; fi
}

APP_FILES=""
if [ -f "$CFG" ]; then
  while IFS='=' read -r k v || [ -n "$k" ]; do
    case "$k" in
      ''|\#*) continue ;;
      APP_FILES) if valid_abs_path "$v"; then APP_FILES="$v"; fi ;;
    esac
  done < "$CFG"
fi
ROOTFS="$APP_FILES/rootfs"
PROOT="$APP_FILES/proot"
PROOT_LOADER="$APP_FILES/proot-loader"
PROOT_LOADER_32="$APP_FILES/proot-loader32"
APP_DIR="$ROOTFS/opt/clawbot/app"

# ---------------- 一次进程快照 ----------------
PS_CMD=""
for cand in "ps -A -ww -o PID,ARGS" "ps -A -o PID,ARGS" "ps -A -ww -o pid,args" "ps -A -o pid,args" "ps -A -o PID,CMD" "ps -A -ww -o pid,command" "ps -A -o pid,command"; do
  if $cand >/dev/null 2>&1; then PS_CMD="$cand"; break; fi
done
if [ -n "$PS_CMD" ]; then SCAN_MODE=ps
elif command -v pgrep >/dev/null 2>&1; then SCAN_MODE=pgrep
else SCAN_MODE=proc
fi

ERE_PROOT=$(printf '%s' "$PROOT " | sed 's/[.]/[.]/g')
ERE_GUARDIAN=$(printf '%s' "/opt/clawbot/app/guardian.sh" | sed 's/[.]/[.]/g')

SNAP=""
PROOT_PIDS=""; GUARDIAN_PIDS=""; BOT_PIDS=""

matches_line() { # $1 = 一行 ps 输出；判断是否 proot/guardian/bot 并填 pid（纯 shell，无 fork）
  line="$1"
  [ -n "$line" ] || return 0
  while :; do case "$line" in ' '*) line="${line#?}" ;; *) break ;; esac; done
  pid="${line%% *}"
  cmd="${line#* }"
  case "$pid" in ''|*[!0-9]*) return 0 ;; esac
  [ "$pid" = "$$" ] && return 0
  case "$cmd" in
    "$PROOT "*"-r $ROOTFS "*) PROOT_PIDS="$PROOT_PIDS $pid" ;;
  esac
  case "$cmd" in
    "sh /opt/clawbot/app/guardian.sh"|"sh /opt/clawbot/app/guardian.sh "*|"/bin/sh /opt/clawbot/app/guardian.sh"|"/bin/sh /opt/clawbot/app/guardian.sh "*|"/usr/bin/sh /opt/clawbot/app/guardian.sh"|"/usr/bin/sh /opt/clawbot/app/guardian.sh "*|"sh $APP_DIR/guardian.sh"|"sh $APP_DIR/guardian.sh "*|"/bin/sh $APP_DIR/guardian.sh"|"/bin/sh $APP_DIR/guardian.sh "*|"/usr/bin/sh $APP_DIR/guardian.sh"|"/usr/bin/sh $APP_DIR/guardian.sh "*)
      GUARDIAN_PIDS="$GUARDIAN_PIDS $pid" ;;
  esac
  case "$cmd" in
    *" /opt/clawbot/app/bot.mjs"*|*" $APP_DIR/bot.mjs"*)
      case "${cmd%% *}" in node|*/node) BOT_PIDS="$BOT_PIDS $pid" ;; esac ;;
  esac
  return 0
}

confirm_pid() { # pgrep 候选再按 /proc/<pid>/cmdline 确认（候选很少）
  _c=$(tr '\000' ' ' < "/proc/$1/cmdline" 2>/dev/null) || return 1
  case "$2" in
    proot) case "$_c" in "$PROOT "*"-r $ROOTFS "*) echo "$1" ;; *) return 1 ;; esac ;;
    guardian) case "$_c" in
        "sh /opt/clawbot/app/guardian.sh"|"sh /opt/clawbot/app/guardian.sh "*|"/bin/sh /opt/clawbot/app/guardian.sh"|"/bin/sh /opt/clawbot/app/guardian.sh "*|"/usr/bin/sh /opt/clawbot/app/guardian.sh"|"/usr/bin/sh /opt/clawbot/app/guardian.sh "*|"sh $APP_DIR/guardian.sh"|"sh $APP_DIR/guardian.sh "*|"/bin/sh $APP_DIR/guardian.sh"|"/bin/sh $APP_DIR/guardian.sh "*|"/usr/bin/sh $APP_DIR/guardian.sh"|"/usr/bin/sh $APP_DIR/guardian.sh "*) echo "$1" ;; *) return 1 ;; esac ;;
    bot) case "$_c" in *" /opt/clawbot/app/bot.mjs"*|*" $APP_DIR/bot.mjs"*) case "${_c%% *}" in node|*/node) echo "$1" ;; *) return 1 ;; esac ;; *) return 1 ;; esac ;;
  esac
  return 0
}

if [ "$SCAN_MODE" = "ps" ]; then
  SNAP=$($PS_CMD 2>/dev/null)
  while IFS= read -r line; do matches_line "$line"; done <<EOF
$SNAP
EOF
elif [ "$SCAN_MODE" = "pgrep" ]; then
  _g=$(pgrep -f "$ERE_GUARDIAN" 2>/dev/null) || _g=""
  _p=$(pgrep -f "$ERE_PROOT" 2>/dev/null) || _p=""
  _b=$(pgrep -f "bot[.]mjs" 2>/dev/null) || _b=""
  for _x in $_g; do [ "$_x" = "$$" ] && continue; _v=$(confirm_pid "$_x" guardian) && GUARDIAN_PIDS="$GUARDIAN_PIDS $_v"; done
  for _x in $_p; do [ "$_x" = "$$" ] && continue; _v=$(confirm_pid "$_x" proot) && PROOT_PIDS="$PROOT_PIDS $_v"; done
  for _x in $_b; do [ "$_x" = "$$" ] && continue; _v=$(confirm_pid "$_x" bot) && BOT_PIDS="$BOT_PIDS $_v"; done
else
  # 既没 ps -o 又没 pgrep 时的兜底：单次 /proc 扫
  for c in /proc/[0-9]*/cmdline; do
    [ -f "$c" ] || continue
    _p="${c#/proc/}"; _p="${_p%/cmdline}"
    [ "$_p" = "$$" ] && continue
    _cmd=$(tr '\000' ' ' < "$c" 2>/dev/null) || continue
    case "$_cmd" in
      "$PROOT "*"-r $ROOTFS "*) PROOT_PIDS="$PROOT_PIDS $_p" ;;
    esac
    case "$_cmd" in
      "sh /opt/clawbot/app/guardian.sh"|"sh /opt/clawbot/app/guardian.sh "*|"/bin/sh /opt/clawbot/app/guardian.sh"|"/bin/sh /opt/clawbot/app/guardian.sh "*|"/usr/bin/sh /opt/clawbot/app/guardian.sh"|"/usr/bin/sh /opt/clawbot/app/guardian.sh "*|"sh $APP_DIR/guardian.sh"|"sh $APP_DIR/guardian.sh "*|"/bin/sh $APP_DIR/guardian.sh"|"/bin/sh $APP_DIR/guardian.sh "*|"/usr/bin/sh $APP_DIR/guardian.sh"|"/usr/bin/sh $APP_DIR/guardian.sh "*)
        GUARDIAN_PIDS="$GUARDIAN_PIDS $_p" ;;
    esac
    case "$_cmd" in
      *" /opt/clawbot/app/bot.mjs"*|*" $APP_DIR/bot.mjs"*)
        case "${_cmd%% *}" in node|*/node) BOT_PIDS="$BOT_PIDS $_p" ;; esac ;;
    esac
  done
fi

# v2.0.9：toybox ps 会截断长命令行（proot 命令行很长）→ ps 扫不到 proot 时用 /proc 补一次，保证诊断能看到 proot 真实状态
if [ -z "$PROOT_PIDS" ]; then
  for c in /proc/[0-9]*/cmdline; do
    [ -f "$c" ] || continue
    _pp="${c#/proc/}"; _pp="${_pp%/cmdline}"
    [ "$_pp" = "$$" ] && continue
    _pc=$(tr '\000' ' ' < "$c" 2>/dev/null) || continue
    case "$_pc" in
      "$PROOT "*"-r $ROOTFS "*) PROOT_PIDS="$PROOT_PIDS $_pp"; break ;;
    esac
  done
fi

# 18022 = 0x4666；/proc/net/tcp(tcp6) 里本地端口列形如 0100007F:4666，状态 0A = LISTEN（只读一次）
port_listening() {
  for f in /proc/net/tcp /proc/net/tcp6; do
    [ -r "$f" ] || continue
    while read -r sl local rem st rest; do
      case "$local" in
        *":4666") [ "$st" = "0A" ] && return 0 ;;
      esac
    done < "$f"
  done
  return 1
}
PORT=0; port_listening && PORT=1

count_words() { # 纯 shell 计数，不 fork wc
  _n=0
  for _x in $1; do _n=$((_n + 1)); done
  echo "$_n"
}
N_PROOT=$(count_words "$PROOT_PIDS")
N_GUARDIAN=$(count_words "$GUARDIAN_PIDS")
N_BOT=$(count_words "$BOT_PIDS")

if [ "$1" = "quick" ]; then
  echo "proot=$N_PROOT guardian=$N_GUARDIAN bot=$N_BOT port=$PORT"
  exit 0
fi

echo "== config.data（只读）=="
if [ -f "$CFG" ]; then cat "$CFG"; else echo "(缺少 $CFG)"; fi
echo
echo "== 进程情况（单次快照，匹配方式=$SCAN_MODE）=="
echo "proot   : $N_PROOT 个 [${PROOT_PIDS# }]  (cmdline 匹配: $PROOT … -r $ROOTFS …)"
echo "guardian: $N_GUARDIAN 个 [${GUARDIAN_PIDS# }]"
echo "bot.mjs : $N_BOT 个 [${BOT_PIDS# }]"
echo "18022   : $([ "$PORT" = "1" ] && echo '已监听 (0A)' || echo '未监听')"
echo "loader  : proot-loader=$([ -f "$PROOT_LOADER" ] && echo 存在 || echo '缺失(旧rootfs!需重装)') proot-loader32=$([ -f "$PROOT_LOADER_32" ] && echo 存在 || echo 缺失)  PROOT_TMP_DIR=$APP_FILES/.proot-tmp"
G_PF=$(read_pidfile "$APP_DIR/guardian.pid")
B_PF=$(read_pidfile "$APP_DIR/bot.pid")
echo "pid 文件 : proot.pid=$(read_pidfile "$BASE/proot.pid") guardian.pid=$G_PF bot.pid=$B_PF"
# v2.0.8：把「旧 rootfs 残留」直接点出来，免得只看到 proot=0 摸不着头脑
STALE=0
if [ -n "$GUARDIAN_PIDS" ]; then
  case " $GUARDIAN_PIDS " in *" $G_PF "*) [ -n "$G_PF" ] || STALE=1 ;; *) STALE=1 ;; esac
fi
if [ -n "$BOT_PIDS" ]; then
  case " $BOT_PIDS " in *" $B_PF "*) [ -n "$B_PF" ] || STALE=1 ;; *) STALE=1 ;; esac
fi
if [ "$STALE" = "1" ]; then
  echo "⚠ 疑似旧 rootfs 残留进程：guardian/bot 在跑但当前 rootfs 的 pid 文件为空或对不上（通常是覆盖升级/重装 rootfs 时旧桥接没停干净）。点「停止」或「重启」让新版脚本按进程扫描清理即可。"
fi
if [ -n "$GUARDIAN_PIDS$BOT_PIDS" ] && [ ! -f "$APP_DIR/bot.log" ]; then
  echo "⚠ 当前 rootfs 里没有 bot.log：日志很可能还写在已被替换的旧 rootfs 里 → 基本可确认是旧 rootfs 残留进程，点「停止」清理。"
fi
echo
echo "== 相关进程行（来自本次快照，最多 12 行）=="
if [ "$SCAN_MODE" = "ps" ]; then
  echo "PID ARGS"
  _shown=0
  _allp=" $PROOT_PIDS $GUARDIAN_PIDS $BOT_PIDS "
  while IFS= read -r line; do
    _l="$line"
    while :; do case "$_l" in ' '*) _l="${_l#?}" ;; *) break ;; esac; done
    _lp="${_l%% *}"
    case "$_lp" in ''|*[!0-9]*) continue ;; esac
    case "$_allp" in
      *" $_lp "*) echo "$line"; _shown=$((_shown + 1)); [ "$_shown" -ge 12 ] && break ;;
    esac
  done <<EOF
$SNAP
EOF
  [ "$_shown" -eq 0 ] && echo "(快照里没有 proot/guardian/bot.mjs 相关进程)"
else
  echo "proot=[${PROOT_PIDS# }] guardian=[${GUARDIAN_PIDS# }] bot=[${BOT_PIDS# }]"
fi
echo
echo "== start.log（最后 40 行）=="
if [ -f "$LOG" ]; then tail -n 40 "$LOG" 2>/dev/null; else echo "(没有 start.log)"; fi
echo
echo "== bot.log（最后 40 行）=="
if [ -f "$APP_DIR/bot.log" ]; then tail -n 40 "$APP_DIR/bot.log" 2>/dev/null; else echo "(没有 bot.log：$APP_DIR/bot.log)"; fi
echo
echo "== guardian.log（最后 20 行）=="
if [ -f "$APP_DIR/guardian.log" ]; then tail -n 20 "$APP_DIR/guardian.log" 2>/dev/null; else echo "(没有 guardian.log)"; fi
#!/system/bin/sh
# /data/adb/clawbot/stop.sh —— ClawBot 独立版停止脚本（v2.0.7 加固）
# 修复 v2.0.6 真机反馈「停止关不掉 / 重启没反应」：
#   * 不再只信 pid 文件（rootfs 覆盖升级、旧进程残留时 pid 文件会丢/失效）
#   * 直接扫描 /proc 精确识别 guardian.sh、bot.mjs、proot 外壳（兼容 guest 路径与宿主路径），全部收掉
#   * 先停 guardian（会带走 bot），再补停残留 bot、proot；最后复核进程 + 18022 端口，没停干净就返回 ERR（不再假报 OK）
# 安全：只杀 cmdline 精确匹配自己 rootfs / bot.mjs / guardian.sh 的进程，不 pkill -f 宽匹配，不误伤别的进程
BASE=/data/adb/clawbot
CFG="$BASE/config.data"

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
[ -n "$APP_FILES" ] || { echo "ERR: $CFG 缺少合法的 APP_FILES"; exit 2; }

ROOTFS="$APP_FILES/rootfs"
PROOT="$APP_FILES/proot"
APP_DIR="$ROOTFS/opt/clawbot/app"

pid_alive() {
  case "$1" in ''|0|1|*[!0-9]*) return 1 ;; esac
  kill -0 "$1" 2>/dev/null
}

kind_match() { # $1=pid $2=guardian|bot|proot；用当前 cmdline 再确认身份，防 pid 复用误杀
  _kp="$1"; _kk="$2"
  case "$_kp" in ''|0|1|*[!0-9]*) return 1 ;; esac
  [ -r "/proc/$_kp/cmdline" ] || return 1
  _kc=$(tr '\000' ' ' < "/proc/$_kp/cmdline" 2>/dev/null) || return 1
  case "$_kk" in
    guardian)
      case "$_kc" in
        "sh /opt/clawbot/app/guardian.sh"|"sh /opt/clawbot/app/guardian.sh "*|"/bin/sh /opt/clawbot/app/guardian.sh"|"/bin/sh /opt/clawbot/app/guardian.sh "*|"/usr/bin/sh /opt/clawbot/app/guardian.sh"|"/usr/bin/sh /opt/clawbot/app/guardian.sh "*|"sh $APP_DIR/guardian.sh"|"sh $APP_DIR/guardian.sh "*|"/bin/sh $APP_DIR/guardian.sh"|"/bin/sh $APP_DIR/guardian.sh "*|"/usr/bin/sh $APP_DIR/guardian.sh"|"/usr/bin/sh $APP_DIR/guardian.sh "*) return 0 ;;
      esac ;;
    bot)
      case "$_kc" in
        *" /opt/clawbot/app/bot.mjs"*|*" $APP_DIR/bot.mjs"*)
          case "${_kc%% *}" in node|*/node) return 0 ;; esac ;;
      esac ;;
    proot)
      case "$_kc" in "$PROOT "*"-r $ROOTFS "*) return 0 ;; esac ;;
  esac
  return 1
}

append_pids() { # $1=现有列表 $2=新列表 -> 输出合并去重后的空格分隔 pid 列表
  _out="$1"
  for _np in $2; do
    case "$_np" in ''|0|1|*[!0-9]*) continue ;; esac
    case " $_out " in *" $_np "*) ;; *) _out="$_out $_np" ;; esac
  done
  printf '%s' "$_out"
}

classify_cmd() { # $1=pid $2=cmdline；把匹配到的 pid 追加到 SNAP_G / SNAP_B / SNAP_P
  _cp="$1"; _cc="$2"
  [ "$_cp" = "$$" ] && return 0
  case "$_cc" in
    "sh /opt/clawbot/app/guardian.sh"|"sh /opt/clawbot/app/guardian.sh "*|"/bin/sh /opt/clawbot/app/guardian.sh"|"/bin/sh /opt/clawbot/app/guardian.sh "*|"/usr/bin/sh /opt/clawbot/app/guardian.sh"|"/usr/bin/sh /opt/clawbot/app/guardian.sh "*|"sh $APP_DIR/guardian.sh"|"sh $APP_DIR/guardian.sh "*|"/bin/sh $APP_DIR/guardian.sh"|"/bin/sh $APP_DIR/guardian.sh "*|"/usr/bin/sh $APP_DIR/guardian.sh"|"/usr/bin/sh $APP_DIR/guardian.sh "*)
      SNAP_G=$(append_pids "$SNAP_G" "$_cp") ;;
  esac
  case "$_cc" in
    *" /opt/clawbot/app/bot.mjs"*|*" $APP_DIR/bot.mjs"*)
      case "${_cc%% *}" in node|*/node) SNAP_B=$(append_pids "$SNAP_B" "$_cp") ;; esac ;;
  esac
  case "$_cc" in
    "$PROOT "*"-r $ROOTFS "*) SNAP_P=$(append_pids "$SNAP_P" "$_cp") ;;
  esac
}

PS_CMD=""
for cand in "ps -A -ww -o PID,ARGS" "ps -A -o PID,ARGS" "ps -A -ww -o pid,args" "ps -A -o pid,args" "ps -A -o PID,CMD" "ps -A -ww -o pid,command" "ps -A -o pid,command"; do
  if $cand >/dev/null 2>&1; then PS_CMD="$cand"; break; fi
done

scan_pids() { # 设置 SNAP_G / SNAP_B / SNAP_P（去重）；/proc 与 ps 快照都扫、结果取并集，避免任一来源权限/截断漏进程
  SNAP_G=""; SNAP_B=""; SNAP_P=""
  # 1) 直接扫 /proc 的 cmdline（最准，不受 ps 截断影响）
  for c in /proc/[0-9]*/cmdline; do
    [ -f "$c" ] || continue
    p="${c#/proc/}"; p="${p%/cmdline}"
    _c=$(tr '\000' ' ' < "$c" 2>/dev/null) || continue
    [ -n "$_c" ] || continue
    classify_cmd "$p" "$_c"
  done
  # 2) ps 快照补充（某些系统 /proc/<pid>/cmdline 读不到时兜底；读到也取并集）
  if [ -n "$PS_CMD" ]; then
    _snap=$($PS_CMD 2>/dev/null)
    if [ -n "$_snap" ]; then
      _oldifs=$IFS; IFS='
'
      for _line in $_snap; do
        IFS=$_oldifs
        while :; do case "$_line" in ' '*) _line="${_line#?}" ;; *) break ;; esac; done
        _cp="${_line%% *}"
        _cc="${_line#* }"
        case "$_cp" in ''|*[!0-9]*) continue ;; esac
        classify_cmd "$_cp" "$_cc"
      done
      IFS=$_oldifs
    fi
  fi
}

send_signal() { # $1=list $2=kind $3=sig(TERM|KILL)；列表里的 pid 都已按 cmdline 精确分类，直接发信号
  for _p in $1; do
    case "$_p" in ''|0|1|*[!0-9]*) continue ;; esac
    [ "$_p" = "$$" ] && continue
    if [ "$3" = "KILL" ]; then
      kill -9 "$_p" 2>/dev/null && echo "KILL -9 -> $_p ($2)"
    else
      kill "$_p" 2>/dev/null && echo "TERM -> $_p ($2)"
    fi
  done
}

port_listening() { # 18022 = 0x4666；状态 0A = LISTEN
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

# 先放停止标记：即使 TERM 延迟，guardian 下一轮也会自己退出
[ -d "$APP_DIR" ] && : > "$APP_DIR/.guardian.stop" 2>/dev/null

# 收集候选：pid 文件先按 cmdline 校验（防陈旧 pid 误杀；/proc 不可读时忽略，交给实时扫描）+ 实时扫描（关键兜底）
G_LIST=""
B_LIST=""
_gpf=$(read_pidfile "$APP_DIR/guardian.pid")
if [ -n "$_gpf" ] && kind_match "$_gpf" guardian; then G_LIST="$_gpf"; fi
_bpf=$(read_pidfile "$APP_DIR/bot.pid")
if [ -n "$_bpf" ] && kind_match "$_bpf" bot; then B_LIST="$_bpf"; fi
scan_pids
G_LIST=$(append_pids "$G_LIST" "$SNAP_G")
B_LIST=$(append_pids "$B_LIST" "$SNAP_B")
P_LIST="$SNAP_P"

# 1) 先停 guardian（它收到 TERM 会自己带走 bot）
send_signal "$G_LIST" guardian TERM
sleep 1
send_signal "$G_LIST" guardian KILL

# 2) 再补停剩余/刚被拉起的 bot
scan_pids
B_LIST=$(append_pids "$B_LIST" "$SNAP_B")
P_LIST=$(append_pids "$P_LIST" "$SNAP_P")
send_signal "$B_LIST" bot TERM
sleep 1
send_signal "$B_LIST" bot KILL

# 3) 最后停 proot 外壳
scan_pids
P_LIST=$(append_pids "$P_LIST" "$SNAP_P")
send_signal "$P_LIST" proot TERM
sleep 1
send_signal "$P_LIST" proot KILL

# 4) 复核：还活着就再补一轮 KILL，仍不干净则报 ERR
sleep 1
scan_pids
if [ -n "$SNAP_G$SNAP_B$SNAP_P" ]; then
  send_signal "${SNAP_G# }" guardian KILL
  send_signal "${SNAP_B# }" bot KILL
  send_signal "${SNAP_P# }" proot KILL
  sleep 1
  scan_pids
fi

if [ -n "$SNAP_G$SNAP_B$SNAP_P" ]; then
  echo "ERR: 仍有进程未停止（guardian=${SNAP_G# } bot=${SNAP_B# } proot=${SNAP_P# }），请查看 diag.sh 或重启手机后再试"
  exit 1
fi
if port_listening; then
  echo "ERR: 进程已清掉但 18022 端口仍被占用（可能是别的程序占用 18022，请查看 diag.sh）"
  exit 1
fi

rm -f "$APP_DIR/bot.pid" "$APP_DIR/guardian.pid" "$APP_DIR/.guardian.stop" "$BASE/proot.pid" 2>/dev/null
echo "OK: stopped (guardian/bot/proot 已停止，18022 已释放)"
exit 0
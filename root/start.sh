#!/system/bin/sh
# /data/adb/clawbot/start.sh —— ClawBot 独立版启动脚本（root 执行：su -c "sh /data/adb/clawbot/start.sh"）
# 安全约定：
#   * 不 source / 不 eval 任何配置；config.data 是纯 KEY=VALUE 数据，逐行读 + 白名单校验（值必须是合法绝对路径）
#   * proot 的路径/参数全部经位置参数 "$@" 原样传给 proot，绝不拼进 shell 命令字符串
#   * 所有路径都按「App 私有目录 + rootfs 固定布局」直接拼出
#   * 启动前逐项校验：rootfs 目录存在、proot 可执行、node/bot.mjs/guardian.sh/proot-start-inner.sh 存在
# 幂等（v2.0.1）：只在「确实活着」时才返回 already running：
#       - 真正的 guardian 进程（宿主路径 $APP_DIR/guardian.sh 或 proot 内 guest argv /opt/clawbot/app/guardian.sh）
#       - 或 node 跑着 bot.mjs
#       - 或 18022 端口在监听
#     不把带 proot-start-inner.sh 参数的 proot 父进程当成「活着」。
# 性能（v2.0.2）：不再「每个 pid fork 一个 tr 扫 /proc」；优先用一次 `ps -A -o PID,ARGS` 快照（纯 shell 解析，零额外 fork），
#     没有 ps -o 时用 pgrep -f（一次一个模式），再不行才退回单次 /proc 快照；
#     v2.0.9：等待循环 30 次 × 1s（最多约 30 秒），每次只做一次进程快照 + 必要时读一次 /proc/net/tcp；启动脚本用 mkdir 锁串行，避免连续点击并发互杀。
BASE=/data/adb/clawbot
CFG="$BASE/config.data"
LOG="$BASE/start.log"

say() { echo "$1"; echo "[$(date '+%F %T')] $1" >> "$LOG"; }
fail() { say "ERR: $1"; exit "${2:-1}"; }

# ---------------- v2.0.9 启动锁：同一时间只允许一个 start.sh 做「扫描→启动→等待」，避免并发/连点互相把刚拉起的进程当残留杀掉 ----------------
LOCK_DIR="$BASE/.start.lock"
LOCK_OWNER=""
cleanup_start_lock() {
  if [ -n "$LOCK_OWNER" ]; then
    _lp=$(cat "$LOCK_DIR/pid" 2>/dev/null)
    if [ -z "$_lp" ] || [ "$_lp" = "$$" ]; then rm -rf "$LOCK_DIR" 2>/dev/null; fi
  fi
}
trap cleanup_start_lock 0
acquire_start_lock() {
  _waited=0
  while ! mkdir "$LOCK_DIR" 2>/dev/null; do
    _lp=$(cat "$LOCK_DIR/pid" 2>/dev/null)
    _ts=$(cat "$LOCK_DIR/ts" 2>/dev/null)
    _now=$(date +%s 2>/dev/null)
    _stale=0
    if [ -n "$_lp" ]; then kill -0 "$_lp" 2>/dev/null || _stale=1; fi
    if [ -n "$_ts" ] && [ -n "$_now" ]; then
      case "$_ts" in *[!0-9]*) ;; *) [ $((_now - _ts)) -gt 120 ] && _stale=1 ;; esac
    fi
    if [ -z "$_lp" ] && [ -z "$_ts" ]; then
      _mt=$(stat -c %Y "$LOCK_DIR" 2>/dev/null)
      if [ -n "$_mt" ] && [ -n "$_now" ]; then
        case "$_mt" in *[!0-9]*) ;; *) [ $((_now - _mt)) -gt 120 ] && _stale=1 ;; esac
      fi
    fi
    if [ "$_stale" = "1" ]; then rm -rf "$LOCK_DIR" 2>/dev/null; continue; fi
    if [ "$_waited" -ge 45 ]; then
      say "ERR: 另一个 start.sh 还在进行（等待启动锁超过 45 秒），请稍后再试"
      exit 6
    fi
    sleep 1
    _waited=$((_waited + 1))
  done
  echo "$$" > "$LOCK_DIR/pid" 2>/dev/null
  date +%s > "$LOCK_DIR/ts" 2>/dev/null
  LOCK_OWNER=1
}
acquire_start_lock

valid_abs_path() {
  case "$1" in /*) ;; *) return 1 ;; esac
  case "$1" in *..*|*//*) return 1 ;; esac
  # 只允许 ASCII 字母数字和 / . _ -；空格、引号、$、反引号、;、|、&、换行一律拒绝
  bad=$(printf '%s' "$1" | LC_ALL=C tr -d 'A-Za-z0-9/._-' 2>/dev/null)
  [ -z "$bad" ] || return 1
  return 0
}

# 读 pid 文件：文件不存在时不报错（修复 "can't open .../bot.pid: No such file or directory" 噪音）
read_pidfile() {
  if [ -f "$1" ]; then tr -dc '0-9' < "$1" 2>/dev/null; fi
}

[ -f "$CFG" ] || fail "缺少 $CFG（请先在 App「状态」页点「安装 root 脚本」）" 2

APP_FILES=""; CONFIG_DST=""
while IFS='=' read -r k v || [ -n "$k" ]; do
  case "$k" in
    ''|\#*) continue ;;
    APP_FILES)
      if valid_abs_path "$v"; then APP_FILES="$v"; else fail "config.data 的 APP_FILES 不是合法路径（只能含字母数字 / . _ - 且为绝对路径）" 3; fi ;;
    CONFIG_DST)
      if valid_abs_path "$v"; then CONFIG_DST="$v"; else fail "config.data 的 CONFIG_DST 不是合法路径" 3; fi ;;
    *) say "WARN: 忽略 config.data 里未知的键: $k" ;;
  esac
done < "$CFG"
[ -n "$APP_FILES" ] || fail "config.data 缺少 APP_FILES" 3
[ -n "$CONFIG_DST" ] || CONFIG_DST="/root/.clawbot/config.json"

PROOT="$APP_FILES/proot"
PROOT_LOADER="$APP_FILES/proot-loader"
PROOT_LOADER_32="$APP_FILES/proot-loader32"
PROOT_TMP_DIR="$APP_FILES/.proot-tmp"
ROOTFS="$APP_FILES/rootfs"
APP_DIR="$ROOTFS/opt/clawbot/app"
NODE_BIN="$ROOTFS/opt/node/bin/node"

[ -d "$APP_FILES" ] || fail "App 私有目录不存在：$APP_FILES（先打开一次 App）" 4
[ -d "$ROOTFS" ] || fail "rootfs 未安装：$ROOTFS 不存在（请在 App「状态」页点「下载并安装 rootfs」）" 4
[ -f "$PROOT" ] || fail "找不到 proot：$PROOT（请重新安装 rootfs）" 4
[ -x "$PROOT" ] || fail "proot 不可执行：$PROOT（请重新安装 rootfs）" 4
# v2.0.3：Termux proot 需要配套的 loader（默认写死 Termux 路径 /data/data/com.termux/files/usr/libexec/proot/loader，
# 独立版里不存在 → 会报 execve("/usr/bin/env"): No such file or directory）；loader 随新版 rootfs 装在 App 私有目录，用 PROOT_LOADER 指给 proot
[ -f "$PROOT_LOADER" ] || fail "rootfs 不完整：找不到 $PROOT_LOADER（这是旧版 rootfs；请点「② 下载并安装 rootfs」安装新版 rootfs，内置 proot-loader）" 4
[ -x "$PROOT_LOADER" ] || fail "proot loader 不可执行：$PROOT_LOADER（请重新安装新版 rootfs）" 4
[ -f "$PROOT_LOADER_32" ] || fail "rootfs 不完整：找不到 $PROOT_LOADER_32（请重新安装新版 rootfs）" 4
[ -d "$APP_DIR" ] || fail "rootfs 不完整：找不到 $APP_DIR" 4
[ -f "$APP_DIR/bot.mjs" ] || fail "rootfs 不完整：找不到 $APP_DIR/bot.mjs" 4
[ -f "$APP_DIR/guardian.sh" ] || fail "rootfs 不完整：找不到 $APP_DIR/guardian.sh" 4
[ -f "$APP_DIR/proot-start-inner.sh" ] || fail "rootfs 不完整：找不到 $APP_DIR/proot-start-inner.sh" 4
[ -f "$NODE_BIN" ] || fail "rootfs 不完整：找不到 $NODE_BIN" 4
[ -x "$NODE_BIN" ] || fail "rootfs 不完整：找不到可执行的 $NODE_BIN" 4

# ---------------- 进程快照（一次取全量，不再每 pid fork tr） ----------------
# 选择最快的可用方式：ps -A -o PID,ARGS（Android toybox / 也兼容其他写法）> pgrep -f > 单次 /proc 扫
PS_CMD=""
for cand in "ps -A -ww -o PID,ARGS" "ps -A -o PID,ARGS" "ps -A -ww -o pid,args" "ps -A -o pid,args" "ps -A -o PID,CMD" "ps -A -ww -o pid,command" "ps -A -o pid,command"; do
  if $cand >/dev/null 2>&1; then PS_CMD="$cand"; break; fi
done
if [ -n "$PS_CMD" ]; then
  SCAN_MODE=ps
elif command -v pgrep >/dev/null 2>&1; then
  SCAN_MODE=pgrep
else
  SCAN_MODE=proc
fi

# pgrep 模式用的 ERE 转义（把路径里的 . 换成 [.]，等价固定字符串匹配）
ERE_PROOT=$(printf '%s' "$PROOT " | sed 's/[.]/[.]/g')
ERE_GUARDIAN=$(printf '%s' "/opt/clawbot/app/guardian.sh" | sed 's/[.]/[.]/g')

PROOT_PIDS=""; GUARDIAN_PIDS=""; BOT_PIDS=""

parse_snapshot() { # $1 = ps 快照（每行 "<pid> <args>"）；纯 shell 解析，不 fork
  PROOT_PIDS=""; GUARDIAN_PIDS=""; BOT_PIDS=""
  _snap="$1"
  while IFS= read -r line; do
    [ -n "$line" ] || continue
    # 去掉行首空格
    while :; do case "$line" in ' '*) line="${line#?}" ;; *) break ;; esac; done
    pid="${line%% *}"
    cmd="${line#* }"
    case "$pid" in ''|*[!0-9]*) continue ;; esac
    [ "$pid" = "$$" ] && continue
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
  done <<EOF
$_snap
EOF
}

# pgrep 候选 pid 用 /proc/<pid>/cmdline 再确认一次（候选很少，防止 pgrep 匹配到命令行文本）
confirm_pid() { # $1=pid $2=kind(proot|guardian|bot) 命中则 echo pid
  _c=$(tr '\000' ' ' < "/proc/$1/cmdline" 2>/dev/null) || return 1
  case "$2" in
    proot) case "$_c" in "$PROOT "*"-r $ROOTFS "*) echo "$1" ;; *) return 1 ;; esac ;;
    guardian) case "$_c" in
        "sh /opt/clawbot/app/guardian.sh"|"sh /opt/clawbot/app/guardian.sh "*|"/bin/sh /opt/clawbot/app/guardian.sh"|"/bin/sh /opt/clawbot/app/guardian.sh "*|"/usr/bin/sh /opt/clawbot/app/guardian.sh"|"/usr/bin/sh /opt/clawbot/app/guardian.sh "*|"sh $APP_DIR/guardian.sh"|"sh $APP_DIR/guardian.sh "*|"/bin/sh $APP_DIR/guardian.sh"|"/bin/sh $APP_DIR/guardian.sh "*|"/usr/bin/sh $APP_DIR/guardian.sh"|"/usr/bin/sh $APP_DIR/guardian.sh "*) echo "$1" ;; *) return 1 ;; esac ;;
    bot) case "$_c" in *" /opt/clawbot/app/bot.mjs"*|*" $APP_DIR/bot.mjs"*) case "${_c%% *}" in node|*/node) echo "$1" ;; *) return 1 ;; esac ;; *) return 1 ;; esac ;;
  esac
  return 0
}

scan_now() { # 一次快照填 PROOT_PIDS / GUARDIAN_PIDS / BOT_PIDS（纯 shell 匹配，不 fork 子命令）
  PROOT_PIDS=""; GUARDIAN_PIDS=""; BOT_PIDS=""
  case "$SCAN_MODE" in
    ps)
      _snap=$($PS_CMD 2>/dev/null)
      parse_snapshot "$_snap"
      return 0 ;;
    pgrep)
      _g=$(pgrep -f "$ERE_GUARDIAN" 2>/dev/null) || _g=""
      _p=$(pgrep -f "$ERE_PROOT" 2>/dev/null) || _p=""
      _b=$(pgrep -f "bot[.]mjs" 2>/dev/null) || _b=""
      for _x in $_g; do [ "$_x" = "$$" ] && continue; _v=$(confirm_pid "$_x" guardian) && GUARDIAN_PIDS="$GUARDIAN_PIDS $_v"; done
      for _x in $_p; do [ "$_x" = "$$" ] && continue; _v=$(confirm_pid "$_x" proot) && PROOT_PIDS="$PROOT_PIDS $_v"; done
      for _x in $_b; do [ "$_x" = "$$" ] && continue; _v=$(confirm_pid "$_x" bot) && BOT_PIDS="$BOT_PIDS $_v"; done
      return 0 ;;
    *)
      # 最后兜底：单次 /proc 快照（只在设备既没 ps -o 又没 pgrep 时才会走到）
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
      return 0 ;;
  esac
}

scan_proot_proc() { # v2.0.9：toybox ps 可能截断长命令行导致 proot 永远扫不到；需要准确 proot 列表时用 /proc 补一遍（只在启动前/结束后各一次，不进等待循环）
  [ -n "$PROOT_PIDS" ] && return 0
  for c in /proc/[0-9]*/cmdline; do
    [ -f "$c" ] || continue
    _pp="${c#/proc/}"; _pp="${_pp%/cmdline}"
    [ "$_pp" = "$$" ] && continue
    _pc=$(tr '\000' ' ' < "$c" 2>/dev/null) || continue
    case "$_pc" in
      "$PROOT "*"-r $ROOTFS "*) PROOT_PIDS="$PROOT_PIDS $_pp"; return 0 ;;
    esac
  done
  return 0
}

port_listening() { # 18022 = 0x4666；/proc/net/tcp(tcp6) 状态 0A = LISTEN（纯 shell read，很快）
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

proot_pid_alive() { # 读 proot.pid 用 kill -0 快检（不 fork 进程，kill 是 shell 内建）
  [ -f "$BASE/proot.pid" ] || return 1
  read -r _pp < "$BASE/proot.pid" 2>/dev/null || return 1
  case "$_pp" in ''|*[!0-9]*|0|1) return 1 ;; esac
  kill -0 "$_pp" 2>/dev/null
}

# ---------------- 幂等判定：只有确实活着才算 already running（只做 1 次快照） ----------------
scan_now
scan_proot_proc

# v2.0.8：识别「旧 rootfs 残留进程」——rootfs 被覆盖升级/重装后，旧 guardian/bot 可能没有停掉（当前 rootfs 里 pid 文件为空或对不上、也看不到它的日志），
# 但它们仍占着 18022 跑旧代码。此时不能直接 already running，必须先 stop.sh 清理再启动新 rootfs 的进程。
G_PF=$(read_pidfile "$APP_DIR/guardian.pid")
B_PF=$(read_pidfile "$APP_DIR/bot.pid")
ORPHAN=0
if [ -n "$GUARDIAN_PIDS" ]; then
  case " $GUARDIAN_PIDS " in
    *" $G_PF "*) [ -n "$G_PF" ] || ORPHAN=1 ;;
    *) ORPHAN=1 ;;
  esac
fi
if [ -n "$BOT_PIDS" ]; then
  case " $BOT_PIDS " in
    *" $B_PF "*) [ -n "$B_PF" ] || ORPHAN=1 ;;
    *) ORPHAN=1 ;;
  esac
fi
if [ "$ORPHAN" = "1" ]; then
  say "WARN: 发现旧 rootfs 残留 guardian/bot（guardian=${GUARDIAN_PIDS# } bot=${BOT_PIDS# }；当前 pid 文件 guardian=${G_PF:-无} bot=${B_PF:-无}），先执行 stop.sh 清理"
  sh "$BASE/stop.sh" >> "$LOG" 2>&1
  sleep 2
  scan_now
  scan_proot_proc
fi

if [ -n "$GUARDIAN_PIDS" ] || [ -n "$BOT_PIDS" ]; then
  say "OK: already running (guardian=${GUARDIAN_PIDS# } bot=${BOT_PIDS# } proot=${PROOT_PIDS# })"
  exit 0
fi
if port_listening; then
  say "OK: already running (port 18022 listening; proot=${PROOT_PIDS# })"
  exit 0
fi

# 有 proot 外壳但 guardian/bot 都没了（上次启动残缺）：先精确清理残留再启动
if [ -n "$PROOT_PIDS" ]; then
  say "WARN: 发现残留 proot（guardian/bot 未运行，pid=${PROOT_PIDS# }），先执行 stop.sh 清理"
  sh "$BASE/stop.sh" >> "$LOG" 2>&1
  sleep 1
fi

# 把 App 里的最新 config.json 同步进 rootfs（失败不阻塞启动，bot 会继续用旧配置）
if [ -f "$APP_FILES/clawbot/config.json" ]; then
  if ! sh "$BASE/apply-config.sh" >> "$LOG" 2>&1; then
    say "WARN: 配置同步失败（继续启动；可在 App 再点一次保存）"
  fi
fi

# 关键：用位置参数把 proot 的参数逐个放进去，最后 "$@" 原样 exec，不经过任何 shell 解析
# 说明：proot 的初始进程（proot-start-inner.sh）会前台 exec guardian.sh，所以 proot 会一直活着直到 stop.sh / 被杀
# v2.0.4 修复：guest 里运行的脚本参数必须用 proot 内路径（/opt/clawbot/app/...），不能传宿主路径 $APP_DIR/...（guest 看不到 /data/user/0/...）
set -- "$PROOT" --link2symlink -0 -r "$ROOTFS" -b /dev -b /proc -b /sys -w /root \
  /usr/bin/env -i HOME=/root PATH=/opt/node/bin:/usr/local/bin:/usr/bin:/bin TERM=dumb LANG=C.UTF-8 CLAWBOT_CONFIG="$CONFIG_DST" \
  /bin/sh /opt/clawbot/app/proot-start-inner.sh

# 双保险：除 patchelf 写入的 $ORIGIN RUNPATH 外，再明确告诉 Android 动态链接器 proot 的依赖库（libtalloc/libandroid-shmem）在 $APP_FILES
LD_LIBRARY_PATH="$APP_FILES${LD_LIBRARY_PATH:+:$LD_LIBRARY_PATH}"
export LD_LIBRARY_PATH

# v2.0.3：proot 的 loader 与临时目录都显式指到 App 私有目录（不再依赖 Termux 的 /data/data/com.termux/files/usr/...）
mkdir -p "$PROOT_TMP_DIR" 2>/dev/null
chmod 700 "$PROOT_TMP_DIR" 2>/dev/null
OWNER=$(stat -c '%u:%g' "$APP_FILES" 2>/dev/null)
[ -n "$OWNER" ] && chown "$OWNER" "$PROOT_TMP_DIR" 2>/dev/null
export PROOT_LOADER PROOT_LOADER_32 PROOT_TMP_DIR

say "start: launching proot (rootfs=$ROOTFS, scan=$SCAN_MODE)"
if command -v setsid >/dev/null 2>&1; then
  setsid "$@" < /dev/null >> "$LOG" 2>&1 &
else
  nohup "$@" < /dev/null >> "$LOG" 2>&1 &
fi
LAUNCH_PID=$!
if [ -f "$BASE/proot.pid" ] && ! proot_pid_alive; then rm -f "$BASE/proot.pid" 2>/dev/null; fi
echo "$LAUNCH_PID" > "$BASE/proot.pid" 2>/dev/null

# ---------------- 等待启动结果（v2.0.9：30 次 × 1s，最多约 30 秒；每次仅 1 次 ps 快照） ----------------
# 不再根据「proot 扫不到 / proot.pid 不在了」提前判失败：Android 上 toybox ps 会截断长命令行 + setsid 可能换 pid，
# 真机上 proot 启动到 guardian 就绪约 11–15 秒，提前 break 会误报失败并诱发连续重试。
i=0
READY=0
while [ "$i" -lt 30 ]; do
  sleep 1
  scan_now
  # 只有 guardian 或 bot 出现后才去读 /proc/net/tcp（读一次很快）
  if [ -n "$GUARDIAN_PIDS" ] || [ -n "$BOT_PIDS" ]; then
    if port_listening; then READY=1; break; fi
  fi
  i=$((i + 1))
done

# 结束后补一次 /proc 的 proot 识别（只用于报告 proot_pid/诊断，不影响成功判定）
[ -z "$PROOT_PIDS" ] && scan_proot_proc

# 记录实际 proot pid（优先快照里第一个 proot 外壳）
_first_proot=""
for _x in $PROOT_PIDS; do _first_proot="$_x"; break; done
[ -n "$_first_proot" ] && echo "$_first_proot" > "$BASE/proot.pid" 2>/dev/null

G_OK=0; [ -n "$GUARDIAN_PIDS" ] && G_OK=1
B_OK=0; [ -n "$BOT_PIDS" ] && B_OK=1
P_OK=0; port_listening && P_OK=1
BPID=$(read_pidfile "$APP_DIR/bot.pid")

if [ "$READY" = "1" ]; then
  B_SHOW="$BPID"
  [ -n "$B_SHOW" ] || B_SHOW="${BOT_PIDS# }"
  P_SHOW="$_first_proot"
  [ -n "$P_SHOW" ] || P_SHOW="$LAUNCH_PID"
  say "OK: started (proot_pid=$P_SHOW guardian=$G_OK bot_pid=$B_SHOW port=18022 listening)"
  exit 0
fi

# 失败：给出明确中文诊断 + 日志尾部
say "ERR: 启动后等待约 30 秒仍未就绪（proot=${PROOT_PIDS# } guardian=$G_OK bot=$B_OK port18022=$P_OK）"
if [ -z "$PROOT_PIDS" ] && ! proot_pid_alive; then
  say "ERR: proot 进程已退出 —— 看下面 start.log / guardian.log 尾部（常见：proot 无法执行 / rootfs 不完整 / 权限不足 / 厂商 SELinux 限制）"
fi
if [ "$B_OK" = "0" ]; then
  say "ERR: bot.mjs 没有运行 —— 看下面 bot.log / guardian.log 尾部（常见：config.json 损坏 / Node 缺库 / 端口被别的进程占用）"
fi
say "-- start.log 最后 10 行 --"
tail -n 10 "$LOG" 2>/dev/null
say "-- guardian.log 最后 10 行 --"
tail -n 10 "$APP_DIR/guardian.log" 2>/dev/null
say "-- bot.log 最后 10 行 --"
tail -n 10 "$APP_DIR/bot.log" 2>/dev/null
exit 5
#!/system/bin/sh
# /data/adb/clawbot/install-rootfs.sh —— 在 root 下把 App 下载并校验好的 rootfs.tar.gz 安装到 App 私有目录
# 输入（固定路径，无参数）：$APP_FILES/rootfs.tar.gz
# 输出（固定路径）：
#   $APP_FILES/rootfs/                  Ubuntu 24.04 arm64 + Node + /opt/clawbot/app 运行时代码
#   $APP_FILES/proot  $APP_FILES/proot-loader  $APP_FILES/proot-loader32  $APP_FILES/libtalloc.so.2  $APP_FILES/libandroid-shmem.so
# 安全措施：解包前检查归档内成员名（拒绝绝对路径 / 含 .. 的条目）、先解到暂存目录校验完整后再原子替换旧 rootfs
BASE=/data/adb/clawbot
CFG="$BASE/config.data"
LOG="$BASE/start.log"

say() { echo "$1"; echo "[$(date '+%F %T')] install-rootfs: $1" >> "$LOG"; }
fail() { say "ERR: $1"; exit "${2:-1}"; }

valid_abs_path() {
  case "$1" in /*) ;; *) return 1 ;; esac
  case "$1" in *..*|*//*) return 1 ;; esac
  bad=$(printf '%s' "$1" | LC_ALL=C tr -d 'A-Za-z0-9/._-' 2>/dev/null)
  [ -z "$bad" ] || return 1
  return 0
}

[ -f "$CFG" ] || fail "缺少 $CFG" 2
APP_FILES=""
while IFS='=' read -r k v || [ -n "$k" ]; do
  case "$k" in
    ''|\#*) continue ;;
    APP_FILES) if valid_abs_path "$v"; then APP_FILES="$v"; fi ;;
  esac
done < "$CFG"
[ -n "$APP_FILES" ] || fail "config.data 缺少合法的 APP_FILES" 2
[ -d "$APP_FILES" ] || fail "App 私有目录不存在：$APP_FILES" 2

ARCHIVE="$APP_FILES/rootfs.tar.gz"
STAGE="$APP_FILES/rootfs.stage"
STAGE_TAR="$APP_FILES/rootfs.stage.tar"
STAGE_LIST="$APP_FILES/rootfs.stage.list"
OLD="$APP_FILES/rootfs.old"
ROOTFS="$APP_FILES/rootfs"

[ -f "$ARCHIVE" ] || fail "找不到 $ARCHIVE（请先在 App 里下载 rootfs 压缩包）" 3
SIZE=$(stat -c '%s' "$ARCHIVE" 2>/dev/null)
[ -n "$SIZE" ] || SIZE=0
[ "$SIZE" -ge 1000000 ] || fail "rootfs 压缩包太小（$SIZE 字节），可能没下载完整，请重新下载" 3

# 清理上次中断留下的暂存
rm -rf "$STAGE" "$STAGE_TAR" "$STAGE_LIST" 2>/dev/null
mkdir -p "$STAGE" || fail "无法创建暂存目录 $STAGE（空间不足？）" 4

# 1) 解 gzip（toybox gzip；没有就试 busybox gzip）
if command -v gzip >/dev/null 2>&1; then
  gzip -dc "$ARCHIVE" > "$STAGE_TAR" || fail "解压 gzip 失败（压缩包损坏或空间不足）" 5
elif command -v busybox >/dev/null 2>&1; then
  busybox gzip -dc "$ARCHIVE" > "$STAGE_TAR" || fail "解压 gzip 失败（压缩包损坏或空间不足）" 5
else
  fail "系统里找不到 gzip 命令" 5
fi

# 2) 列出成员并做路径穿越检查
tar -t -f "$STAGE_TAR" > "$STAGE_LIST" 2>/dev/null || fail "读取归档清单失败（压缩包损坏？）" 5
if grep -Eq '(^/|(^|/)\.\.($|/))' "$STAGE_LIST"; then
  rm -f "$STAGE_TAR" "$STAGE_LIST"
  fail "压缩包内含绝对路径或 .. 路径，拒绝解压" 6
fi

# 3) 解包到暂存目录
tar -x -f "$STAGE_TAR" -C "$STAGE" || { rm -f "$STAGE_TAR" "$STAGE_LIST"; fail "解压归档失败（空间不足或包损坏）" 7; }
rm -f "$STAGE_TAR" "$STAGE_LIST"

# 4) 校验解出来的东西是否齐全
[ -d "$STAGE/rootfs" ] || fail "归档结构不对：缺少 rootfs/ 目录" 8
[ -f "$STAGE/rootfs/opt/clawbot/app/bot.mjs" ] || fail "归档不完整：缺少 rootfs/opt/clawbot/app/bot.mjs" 8
[ -f "$STAGE/rootfs/opt/clawbot/app/guardian.sh" ] || fail "归档不完整：缺少 guardian.sh" 8
[ -f "$STAGE/rootfs/opt/clawbot/app/proot-start-inner.sh" ] || fail "归档不完整：缺少 proot-start-inner.sh" 8
[ -x "$STAGE/rootfs/opt/node/bin/node" ] || fail "归档不完整：缺少可执行的 opt/node/bin/node" 8
[ -f "$STAGE/proot" ] || fail "归档不完整：缺少 proot 二进制" 8
[ -f "$STAGE/proot-loader" ] || fail "归档不完整：缺少 proot-loader（这是旧版 rootfs，请用新版 App 重新下载 rootfs）" 8
[ -f "$STAGE/proot-loader32" ] || fail "归档不完整：缺少 proot-loader32（请重新下载新版 rootfs）" 8
[ -f "$STAGE/libtalloc.so.2" ] || fail "归档不完整：缺少 libtalloc.so.2" 8
[ -f "$STAGE/libandroid-shmem.so" ] || fail "归档不完整：缺少 libandroid-shmem.so" 8

# 5) 权限：整个 rootfs 归 App 用户所有（proot 以 App uid 运行 + 伪造 root，写文件才不会 EACCES）；proot 二进制 755
OWNER=$(stat -c '%u:%g' "$APP_FILES" 2>/dev/null)
if [ -z "$OWNER" ]; then
  OWNER=$(ls -ldn "$APP_FILES" 2>/dev/null | tr -s ' ' | cut -d' ' -f3,4 | tr ' ' ':')
fi
chmod 755 "$STAGE/rootfs/opt/node/bin/node" "$STAGE/proot" "$STAGE/proot-loader" "$STAGE/proot-loader32" 2>/dev/null
chmod 755 "$STAGE/rootfs/opt/clawbot/app/guardian.sh" "$STAGE/rootfs/opt/clawbot/app/proot-start-inner.sh" 2>/dev/null
if [ -n "$OWNER" ]; then
  chown -R "$OWNER" "$STAGE/rootfs" 2>/dev/null || say "WARN: chown rootfs 失败（继续，可能部分目录不可写）"
  chown "$OWNER" "$STAGE/proot" "$STAGE/proot-loader" "$STAGE/proot-loader32" "$STAGE/libtalloc.so.2" "$STAGE/libandroid-shmem.so" 2>/dev/null
fi
chmod 700 "$STAGE/rootfs/root/.clawbot" "$STAGE/rootfs/root/.openclaw" 2>/dev/null

# 5.5) v2.0.7：替换 rootfs 前自己再确保桥接已彻底停止（不能只依赖 App 调用；旧 stop.sh 可能漏杀残留进程导致新 rootfs 的 pid 文件对不上）
if [ -f "$BASE/stop.sh" ]; then
  STOP_OUT=$(sh "$BASE/stop.sh" 2>&1)
  STOP_RC=$?
  if [ "$STOP_RC" != "0" ]; then
    say "ERR: 无法停止正在运行的桥接，已取消替换 rootfs（退出码 $STOP_RC）"
    say "$STOP_OUT"
    exit 9
  fi
  say "安装前已确认旧桥接停止"
fi

# 6) 原子替换旧 rootfs
if [ -d "$ROOTFS" ]; then
  rm -rf "$OLD" 2>/dev/null
  mv "$ROOTFS" "$OLD" || fail "无法移走旧 rootfs（桥接还在运行？先去状态页停止再安装）" 9
fi
if ! mv "$STAGE/rootfs" "$ROOTFS"; then
  [ -d "$OLD" ] && mv "$OLD" "$ROOTFS"
  fail "替换 rootfs 失败" 9
fi

# 7) 安装顶层 proot 相关二进制（原子替换：先写 .new 再 mv）
for f in proot proot-loader proot-loader32 libtalloc.so.2 libandroid-shmem.so; do
  cp -f "$STAGE/$f" "$APP_FILES/$f.new" || fail "复制 $f 失败" 10
  chmod 755 "$APP_FILES/$f.new" 2>/dev/null
  [ -n "$OWNER" ] && chown "$OWNER" "$APP_FILES/$f.new" 2>/dev/null
  mv -f "$APP_FILES/$f.new" "$APP_FILES/$f" || fail "安装 $f 失败" 10
done

rm -rf "$OLD" "$STAGE" 2>/dev/null
say "OK: rootfs 已安装到 $ROOTFS"
exit 0

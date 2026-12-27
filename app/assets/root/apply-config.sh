#!/system/bin/sh
# 把 App 私有目录的 config.json 同步进 rootfs 的 $CONFIG_DST（权限 600，属主 = App 用户，rootfs 内可读）
# 固定路径：/data/adb/clawbot/apply-config.sh
BASE=/data/adb/clawbot
CFG="$BASE/config.data"

valid_abs_path() {
  case "$1" in /*) ;; *) return 1 ;; esac
  case "$1" in *..*|*//*) return 1 ;; esac
  bad=$(printf '%s' "$1" | LC_ALL=C tr -d 'A-Za-z0-9/._-' 2>/dev/null)
  [ -z "$bad" ] || return 1
  return 0
}

APP_FILES=""; CONFIG_DST=""
if [ -f "$CFG" ]; then
  while IFS='=' read -r k v || [ -n "$k" ]; do
    case "$k" in
      ''|\#*) continue ;;
      APP_FILES) if valid_abs_path "$v"; then APP_FILES="$v"; fi ;;
      CONFIG_DST) if valid_abs_path "$v"; then CONFIG_DST="$v"; fi ;;
    esac
  done < "$CFG"
fi
[ -n "$APP_FILES" ] || { echo "ERR: $CFG 缺少合法的 APP_FILES"; exit 2; }
[ -n "$CONFIG_DST" ] || CONFIG_DST="/root/.clawbot/config.json"
SRC="$APP_FILES/clawbot/config.json"
ROOTFS="$APP_FILES/rootfs"
[ -f "$SRC" ] || { echo "ERR: 找不到 App 配置 $SRC（先在 App 里点保存）"; exit 2; }
[ -d "$ROOTFS" ] || { echo "ERR: rootfs 未安装：$ROOTFS"; exit 3; }
DST_HOST="$ROOTFS$CONFIG_DST"
DST_DIR=$(dirname "$DST_HOST")
mkdir -p "$DST_DIR" || { echo "ERR: 无法创建 $DST_DIR"; exit 4; }
OWNER=$(stat -c '%u:%g' "$APP_FILES" 2>/dev/null)
if [ -z "$OWNER" ]; then
  OWNER=$(ls -ldn "$APP_FILES" 2>/dev/null | tr -s ' ' | cut -d' ' -f3,4 | tr ' ' ':')
fi
cp -f "$SRC" "$DST_HOST.tmp" || { echo "ERR: 写入失败 $DST_HOST.tmp"; exit 5; }
chmod 600 "$DST_HOST.tmp" || exit 5
if [ -n "$OWNER" ]; then chown "$OWNER" "$DST_HOST.tmp" 2>/dev/null; fi
mv -f "$DST_HOST.tmp" "$DST_HOST" || { echo "ERR: 替换 $DST_HOST 失败"; exit 6; }
if [ -n "$OWNER" ]; then
  chown "$OWNER" "$DST_DIR" 2>/dev/null
  chown "$OWNER" "$ROOTFS/root" 2>/dev/null
fi
chmod 700 "$DST_DIR" 2>/dev/null
echo "OK: config synced -> $DST_HOST"
exit 0

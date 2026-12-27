#!/system/bin/sh
# /data/adb/clawbot 安装脚本（root 执行）：把本目录的 root 脚本装到 /data/adb/clawbot，并装 service.d 开机兜底
# 用法：sh <本脚本所在目录>/install.sh          正常安装（含 service.d）
#       sh <本脚本所在目录>/install.sh --no-boot 不装 service.d
SRC=$(cd "$(dirname "$0")" 2>/dev/null && pwd)
DST=/data/adb/clawbot
[ -n "$SRC" ] && [ -d "$SRC" ] || { echo "ERR: 无法定位脚本目录"; exit 2; }
if [ "$SRC" = "$DST" ]; then echo "ERR: 已经在 $DST 里运行，无需重复安装"; exit 0; fi
mkdir -p "$DST" || { echo "ERR: 无法创建 $DST"; exit 3; }
chmod 700 "$DST" 2>/dev/null
for f in start.sh stop.sh restart.sh apply-config.sh install-rootfs.sh diag.sh config.data; do
  if [ ! -f "$SRC/$f" ]; then echo "ERR: 安装包缺少 $f"; exit 4; fi
  cp -f "$SRC/$f" "$DST/$f" || { echo "ERR: 复制 $f 失败"; exit 5; }
done
chmod 755 "$DST/start.sh" "$DST/stop.sh" "$DST/restart.sh" "$DST/apply-config.sh" "$DST/install-rootfs.sh" "$DST/diag.sh"
chmod 644 "$DST/config.data"
# 清理 v1.0 遗留的不安全脚本（env.conf 会被 source，detect-env/write-env 已废弃）
rm -f "$DST/env.conf" "$DST/detect-env.sh" "$DST/write-env.sh" 2>/dev/null
if [ "$1" != "--no-boot" ]; then
  if [ -f "$SRC/wechat-clawbot.sh" ]; then
    mkdir -p /data/adb/service.d
    cp -f "$SRC/wechat-clawbot.sh" /data/adb/service.d/wechat-clawbot.sh && chmod 755 /data/adb/service.d/wechat-clawbot.sh
  else
    echo "WARN: 缺少 wechat-clawbot.sh，跳过 service.d 开机脚本"
  fi
fi
echo "OK: root 脚本已安装到 $DST"
ls -l "$DST"
exit 0

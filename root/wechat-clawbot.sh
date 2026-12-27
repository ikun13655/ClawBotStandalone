#!/system/bin/sh
# /data/adb/service.d/wechat-clawbot.sh —— 开机兜底（Magisk / KernelSU / APatch 的 service.d）
# 等 sys.boot_completed=1 后再等 20 秒，然后调用固定路径 /data/adb/clawbot/start.sh（幂等：已在运行会直接返回）
# 用 setsid（没有就 nohup）完全脱离父进程，不用裸 `( ... ) &`
if command -v setsid >/dev/null 2>&1; then
  setsid sh -c 'i=0; while [ "$(getprop sys.boot_completed)" != "1" ] && [ $i -lt 180 ]; do sleep 2; i=$((i+1)); done; sleep 20; exec sh /data/adb/clawbot/start.sh >> /data/adb/clawbot/start.log 2>&1' < /dev/null > /dev/null 2>&1 &
else
  nohup sh -c 'i=0; while [ "$(getprop sys.boot_completed)" != "1" ] && [ $i -lt 180 ]; do sleep 2; i=$((i+1)); done; sleep 20; exec sh /data/adb/clawbot/start.sh >> /data/adb/clawbot/start.log 2>&1' < /dev/null > /dev/null 2>&1 &
fi
exit 0

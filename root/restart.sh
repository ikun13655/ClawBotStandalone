#!/system/bin/sh
# /data/adb/clawbot/restart.sh —— 停止后重新启动（固定路径，幂等）
# v2.0.7：停止脚本失败（还有残留进程/端口占用）时直接返回错误，不再假装重启成功
BASE=/data/adb/clawbot
OUT=$(sh "$BASE/stop.sh" 2>&1)
RC=$?
echo "$OUT"
if [ "$RC" != "0" ]; then
  echo "ERR: 重启中止：旧桥接没停干净（stop.sh 退出码 $RC）"
  exit "$RC"
fi
sleep 1
sh "$BASE/start.sh"
exit $?
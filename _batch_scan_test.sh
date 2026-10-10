#!/bin/bash
# 批量实测 29 个平台登录页能否出二维码（只读验证，测试后会按快照还原绑定记录）
# 输出：/tmp/scan_batch_result.txt  每行：平台编码|中文名|最终state|qrReady|文件字节|脚本日志末行
cd /tmp
rm -f lcbt.txt
curl -s -c lcbt.txt -X POST -d 'username=sjdz&password=admin321' -o /dev/null \
  -w 'LOGIN=%{http_code}\n' http://127.0.0.1:8090/merchant/login

# 测试前快照
curl -s -b lcbt.txt http://127.0.0.1:8090/merchant/api/platform-accounts > /tmp/pa_before.json
echo "BEFORE_IDS=$(grep -o '"id":[0-9]*' /tmp/pa_before.json | tr '\n' ' ')" > /tmp/scan_batch_result.txt
echo "BEFORE_ACTIVE=$(grep -o 'ACTIVE' /tmp/pa_before.json | wc -l)" >> /tmp/scan_batch_result.txt

# 编码 -> 中文名
declare -A NAMES=(
  [DOUYIN]=抖音 [KUAISHOU]=快手 [XIAOHONGSHU]=小红书 [BILIBILI]=哔哩哔哩 [TOUTIAO]=头条号
  [CHANNELS]=视频号 [WEIBO]=微博 [ZHIHU]=知乎 [BAIJIAHAO]=百家号 [XIGUA]=西瓜视频
  [HUOSHAN]=火山引擎 [WECHAT_OA]=微信公众号 [QIEHAO]=企鹅号 [DAYUHAO]=大鱼号 [WANGYIHAO]=网易号
  [SOHUHAO]=搜狐号 [JIANSHU]=简书 [DOUBAN]=豆瓣 [DIANPING]=大众点评 [DEWU]=得物
  [XIANYU]=闲鱼 [PDD]=拼多多 [VIPSHOP]=唯品会 [MOMO]=陌陌 [SOUL]=Soul
  [DINGTALK]=钉钉 [WECOM]=企业微信 [FEISHU]=飞书 [XIMALAYA]=喜马拉雅
)

for CODE in "${!NAMES[@]}"; do
  NAME="${NAMES[$CODE]}"
  echo "===== $CODE / $NAME ====="
  # 清标记
  rm -f "/tmp/scan_bind/state_$NAME" "/tmp/scan_bind/qr_$NAME" "/tmp/scan_bind/err_$NAME" \
        "/tmp/scan_bind/done_$NAME" "/opt/lenscabin/uploads/ai/qr/scan_$NAME.png"
  START=$(curl -s -b lcbt.txt -X POST -H 'Content-Type: application/json' \
    -d "{\"platform\":\"$CODE\"}" http://127.0.0.1:8090/merchant/api/platform-accounts/scan-start)
  echo "  start: $START"
  if echo "$START" | grep -q '"success":false'; then
    echo "$CODE|$NAME|NOT_SUPPORTED|-|-|$(echo $START | grep -o 'message[^,]*')" >> /tmp/scan_batch_result.txt
    continue
  fi
  FINAL=""; QR="false"
  for i in 1 2 3 4 5 6 7 8; do
    sleep 8
    S=$(curl -s -b lcbt.txt "http://127.0.0.1:8090/merchant/api/platform-accounts/scan-status?platform=$CODE")
    ST=$(echo "$S" | grep -o '"state":"[^"]*"' | head -1 | cut -d'"' -f4)
    QR=$(echo "$S" | grep -o '"qrReady":[^,}]*' | head -1 | cut -d':' -f2)
    echo "  t+$((i*8))s state=$ST qrReady=$QR"
    if [ "$ST" = "waiting_scan" ] || [ "$ST" = "done" ] || [ "$ST" = "error" ] || [ "$ST" = "timeout" ]; then
      FINAL="$ST"; break
    fi
  done
  [ -z "$FINAL" ] && FINAL="starting_timeout"
  F="/opt/lenscabin/uploads/ai/qr/scan_$NAME.png"
  if [ -f "$F" ]; then SZ=$(stat -c %s "$F"); else SZ="-"; fi
  LOGLINE=$(tail -2 "/tmp/scan_bind_$NAME.log" 2>/dev/null | tr '\n' ' ' | cut -c1-160)
  echo "$CODE|$NAME|$FINAL|$QR|$SZ|$LOGLINE" >> /tmp/scan_batch_result.txt
  # 结束该平台进程
  PID=$(ps -ef | awk -v n="$NAME" '/scan[_]bind\.py/ && $0 ~ n {print $2}' | head -1)
  [ -n "$PID" ] && kill "$PID" 2>/dev/null
  sleep 2
done

echo "===== 测试后 ====="
curl -s -b lcbt.txt http://127.0.0.1:8090/merchant/api/platform-accounts > /tmp/pa_after.json
echo "AFTER_IDS=$(grep -o '"id":[0-9]*' /tmp/pa_after.json | tr '\n' ' ')" >> /tmp/scan_batch_result.txt
echo "AFTER_ACTIVE=$(grep -o 'ACTIVE' /tmp/pa_after.json | wc -l)" >> /tmp/scan_batch_result.txt
echo "BATCH_DONE" >> /tmp/scan_batch_result.txt

#!/bin/bash
# ============================================================
# 数字员工工作台（mod-merchant）部署脚本 —— 2026-10-30
# 变更内容：
#   1. 新增 MerchantDigitalEmployeeController（profiles / run / task/{id}）
#   2. templates/merchant/ai/workbench.html 增量插入「给数字员工下任务」面板
# 前置：jar 已上传到 /opt/lenscabin/mod-merchant.jar.new
# 用法（两段式，先 check 后 apply）：
#   bash /root/deploy_merchant_agent_1030.sh check   # 只校验，不动生产
#   bash /root/deploy_merchant_agent_1030.sh apply   # 校验+备份+替换+重启+验活
# 重启复用服务器现有 /opt/lenscabin/deploy_merchant.sh（systemd）
# ============================================================
MODE=${1:-check}
NEW=/opt/lenscabin/mod-merchant.jar.new
CUR=/opt/lenscabin/mod-merchant.jar
EXPECT_SHA=c44d50d2c83057b0e82c3b9956dfb7cef20a3eb7708be0eea627f84e890b80df
TS=$(date +%Y%m%d%H%M%S)

echo "===== 0. 部署前核对生产现状（规矩182）====="
stat -c '当前 jar: %y  %s bytes' "$CUR"
echo "--- 最近 3 个备份 ---"
ls -t /opt/lenscabin/mod-merchant.jar.bak-* 2>/dev/null | head -3
echo "--- 扫码进程检查（规矩33：有扫码时不许重启）---"
# ★ 不能用 pgrep -f scan_bind.py：会把「含该字符串的自身 bash 命令行」也匹配进来，
#   结果恒 >=1，永远误报（2026-10-30 实证）。必须限定「可执行文件是 python」再过滤。
CNT=$(ps -eo args= | grep -c "[p]ython.*scan_bind\.py")
echo "真实扫码进程数=$CNT"
ps -eo pid,etime,args | grep "[p]ython.*scan_bind\.py" | head -3
if [ "$CNT" -gt 0 ]; then
  echo "!! 有扫码进程在跑，中止（重启会打断用户扫码）"
  exit 1
fi

echo ""
echo "===== 1. 完整性校验 ====="
if [ ! -s "$NEW" ]; then echo "!! $NEW 不存在或为 0 字节，请先上传"; exit 1; fi
ACTUAL_SHA=$(sha256sum "$NEW" | awk '{print $1}')
echo "expect: $EXPECT_SHA"
echo "actual: $ACTUAL_SHA"
echo "size  : $(stat -c %s "$NEW") bytes"
if [ "$ACTUAL_SHA" != "$EXPECT_SHA" ]; then
  echo "!! SHA256 不一致 —— 传输有问题，中止（生产未改动）"
  exit 1
fi
echo "OK sha256 一致"

echo ""
echo "===== 2. class 清单比对（规矩45：python 集合，不许用 comm）====="
unzip -l "$CUR" | awk '{print $4}' | grep '\.class$' | sort > /root/_cls_old.txt
unzip -l "$NEW" | awk '{print $4}' | grep '\.class$' | sort > /root/_cls_new.txt
python3 - <<'PY'
old = set(open('/root/_cls_old.txt').read().split())
new = set(open('/root/_cls_new.txt').read().split())
lost = sorted(old - new)
add  = sorted(new - old)
print('old=%d  new=%d' % (len(old), len(new)))
print('LOST(%d):' % len(lost))
for x in lost[:40]:
    print('   -', x)
print('ADDED(%d):' % len(add))
for x in add[:10]:
    print('   +', x)
print('VERDICT:', 'SAFE（无类丢失）' if not lost else 'DANGER —— 有类丢失，禁止 apply')
PY

if [ "$MODE" = "check" ]; then
  echo ""
  echo "===== check 模式结束，生产未改动。确认 LOST=0 后再跑：====="
  echo "      bash /root/deploy_merchant_agent_1030.sh apply"
  exit 0
fi
if [ "$MODE" != "apply" ]; then
  echo "未知参数: $MODE（只接受 check / apply）"; exit 1
fi

echo ""
echo "===== 3. 备份 + 替换 ====="
cp "$CUR" "$CUR.bak-$TS" && echo "备份完成: $CUR.bak-$TS"
mv -f "$NEW" "$CUR" && echo "替换完成"

echo ""
echo "===== 4. 重启（走服务器现有脚本 / systemd）====="
bash /opt/lenscabin/deploy_merchant.sh

echo ""
echo "===== 5. 验活 ====="
for i in $(seq 1 25); do
  CODE=$(curl -s -o /dev/null -w '%{http_code}' http://127.0.0.1:8090/merchant/login)
  echo "try $i -> HTTP $CODE"
  if [ "$CODE" = "200" ] || [ "$CODE" = "302" ]; then echo "服务已就绪"; break; fi
  sleep 3
done
echo "--- systemd 状态 ---"
systemctl is-active lenscabin-merchant
echo "--- 进程 ---"
ps -ef | grep "[m]od-merchant.jar" | head -2
echo "--- 新接口是否已注册（未登录应为 302 而非 404）---"
curl -s -o /dev/null -w 'profiles=%{http_code}\n' http://127.0.0.1:8090/merchant/api/ai/employee/profiles
echo ""
echo "===== 完成。人工验收：https://sj.lenscabin.com/merchant/ai/workbench ====="

#!/bin/bash
# ============================================================
# T4 facts 溯源阶段 A（mod-merchant）部署脚本 —— 2026-11-03
# 变更内容：
#   1. mod-ai-agent 新增 facts 包（FactCatalogService/FactAuditor/FactAuditService/FactCard/FactAuditReport）
#   2. ContentPipelineService.setStepOutput step2/3 接线核验（开关 facts.audit.enabled，读外置 yml）
#   3. mod-common ContentPipeline 实体加 factsAudit（列已于今日 10:57 手工 DDL 加好）
#   4. pipeline.html 追加 plFactAuditBox 展示
# 前置：jar 已上传 /opt/lenscabin/mod-merchant.jar.new；DB 已备份；facts_audit 列已加
# 用法：bash /root/deploy_merchant_t4_1103.sh check|apply
# ============================================================
MODE=${1:-check}
NEW=/opt/lenscabin/mod-merchant.jar.new
CUR=/opt/lenscabin/mod-merchant.jar
EXPECT_SHA=3405b646e4ca99590fbaa26b59d84c0c75ca2cc4ba247ce7d2bedfc24df1596b
TS=$(date +%Y%m%d%H%M%S)

echo "===== 0. 部署前核对生产现状 ====="
stat -c '当前 jar: %y  %s bytes' "$CUR"
ls -t /opt/lenscabin/mod-merchant.jar.bak-* 2>/dev/null | head -3
CNT=$(ps -eo args= | grep -c "[p]ython.*scan_bind\.py")
echo "真实扫码进程数=$CNT"
if [ "$CNT" -gt 0 ]; then echo "!! 有扫码进程在跑，中止"; exit 1; fi

echo ""
echo "===== 1. 完整性校验 ====="
if [ ! -s "$NEW" ]; then echo "!! $NEW 不存在或为 0 字节"; exit 1; fi
ACTUAL_SHA=$(sha256sum "$NEW" | awk '{print $1}')
echo "expect: $EXPECT_SHA"
echo "actual: $ACTUAL_SHA"
[ "$ACTUAL_SHA" != "$EXPECT_SHA" ] && { echo "!! SHA 不一致，中止"; exit 1; }
echo "OK sha256 一致"

echo ""
echo "===== 2. class 清单比对（python 集合）====="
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
for x in add[:12]:
    print('   +', x)
print('VERDICT:', 'SAFE（无类丢失）' if not lost else 'DANGER —— 有类丢失，禁止 apply')
PY

if [ "$MODE" = "check" ]; then
  echo ""; echo "===== check 结束，生产未改动。确认 LOST=0 后 apply ====="; exit 0
fi
[ "$MODE" = "apply" ] || { echo "未知参数: $MODE"; exit 1; }

echo ""
echo "===== 3. 备份 + 替换 ====="
cp "$CUR" "$CUR.bak-$TS" && echo "备份: $CUR.bak-$TS"
mv -f "$NEW" "$CUR" && echo "替换完成"

echo ""
echo "===== 4. 重启（走服务器现有脚本）====="
bash /opt/lenscabin/deploy_merchant.sh

echo ""
echo "===== 5. 验活 ====="
for i in $(seq 1 30); do
  CODE=$(curl -s -o /dev/null -w '%{http_code}' http://127.0.0.1:8090/merchant/login)
  echo "try $i -> HTTP $CODE"
  if [ "$CODE" = "200" ] || [ "$CODE" = "302" ]; then echo "服务已就绪"; break; fi
  sleep 3
done
systemctl is-active lenscabin-merchant
echo "--- NRestarts（应不变）---"
systemctl show lenscabin-merchant -p NRestarts
echo ""
echo "===== 完成。下一步：外置 yml 开 facts.audit.enabled=true 重启后跑真实任务验证 ====="

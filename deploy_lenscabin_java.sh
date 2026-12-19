#!/usr/bin/env bash
# ============================================================================
# LensCabin Java 服务发版脚本
# 严格遵循《天翼云宝塔服务器 开发接入与发版规范》OPS-SOP-2026-001 §5
#   - 步骤 2：scp 到 /tmp/<svc>-new.jar
#   - 步骤 3：备份当前运行包 cp -a -> .bak.<TS>
#   - 步骤 4：md5 比对（与本地不一致则中止）
#   - 步骤 5：替换 + chown root:root + systemctl restart
#   - 步骤 6：sleep 45 + is-active + 进程存活
#   - 步骤 7：actuator/health + 关键端点冒烟
#   - 步骤 8：tail 启动日志
#   - §5.3 启动失败立即回滚（cp -a 备份回位 + restart）
# 红线：不重试 SSH（封禁期间由运维解封）；不在生产 vi 改文件；先备份后变更。
# ============================================================================
set -u

# ---------- 参数 ----------
SVC="${1:-}"          # 服务标识：site-api | admin | merchant
LOCAL_JAR="${2:-}"    # 本地 jar 绝对路径
if [ -z "$SVC" ] || [ -z "$LOCAL_JAR" ]; then
  echo "用法: $0 <site-api|admin|merchant> <本地jar路径>"
  exit 2
fi
if [ ! -f "$LOCAL_JAR" ]; then
  echo "本地 jar 不存在: $LOCAL_JAR"
  exit 2
fi

# ---------- 映射（与规范 §3.5 一致）----------
case "$SVC" in
  site-api)  JAR=/opt/lenscabin/mod-site-api.jar;  UNIT=lenscabin-api;      PORT=8081; LOG=/opt/lenscabin/logs/api.log;                              SMOKE="/actuator/health /api/v1/auth/me" ;;
  admin)     JAR=/opt/lenscabin/mod-admin.jar;     UNIT=lenscabin-admin;    PORT=8089; LOG=/opt/lenscabin/logs/admin.log;                             SMOKE="/login /admin/store/customer" ;;
  merchant)  JAR=/opt/lenscabin/mod-merchant.jar;  UNIT=lenscabin-merchant; PORT=8090; LOG=/opt/lenscabin/logs/lenscabin-merchant/spring.log;         SMOKE="/merchant/login /merchant/" ;;
  *) echo "未知服务: $SVC"; exit 2 ;;
esac

REMOTE="tycloud"                 # ~/.ssh/config 中的 Host（OPS-SOP §2.3）
LOCAL_MD5=$(md5sum "$LOCAL_JAR" | awk '{print $1}')
TS=$(date +%Y%m%d_%H%M%S)
BACKUP="${JAR}.bak.${TS}"

echo "================================================================"
echo "[§5] 发版服务: $SVC  单元: $UNIT  端口: $PORT"
echo "[§5.1] 本地包: $LOCAL_JAR"
echo "[§5.1] 本地 md5: $LOCAL_MD5"
echo "================================================================"

# ---------- 步骤 2：上传到临时位置 ----------
echo ">> [§5.2 步骤2] 上传新包到 /tmp/${SVC}-new.jar"
scp "$LOCAL_JAR" tycloud:/tmp/${SVC}-new.jar
if [ $? -ne 0 ]; then echo "!! scp 失败，中止"; exit 1; fi

# ---------- 步骤 3：备份当前运行包 ----------
echo ">> [§5.2 步骤3] 备份运行包 -> $BACKUP"
ssh tycloud "cp -a ${JAR} ${BACKUP} && ls -lh ${BACKUP}"
if [ $? -ne 0 ]; then echo "!! 备份失败，中止（未做任何变更）"; exit 1; fi

# ---------- 步骤 4：校验新包完整性 ----------
echo ">> [§5.2 步骤4] 校验远端 md5 并与本地比对"
REMOTE_MD5=$(ssh tycloud "md5sum /tmp/${SVC}-new.jar" | awk '{print $1}')
echo "   远端 md5: $REMOTE_MD5"
if [ "$LOCAL_MD5" != "$REMOTE_MD5" ]; then
  echo "!! md5 不一致，疑似传输损坏，删除远端临时包并中止"
  ssh tycloud "rm -f /tmp/${SVC}-new.jar"
  exit 1
fi
echo "   md5 一致，继续。"

# ---------- 步骤 5：替换并重启 ----------
echo ">> [§5.2 步骤5] 替换 + chown root:root + systemctl restart $UNIT"
ssh tycloud "\
  cp /tmp/${SVC}-new.jar ${JAR} && \
  chown root:root ${JAR} && \
  systemctl restart ${UNIT}"
if [ $? -ne 0 ]; then
  echo "!! 替换/重启命令失败，执行回滚"
  ssh tycloud "cp -a ${BACKUP} ${JAR} && chown root:root ${JAR} && systemctl restart ${UNIT}"
  exit 1
fi

# ---------- 步骤 6：等待启动并确认进程存活 ----------
echo ">> [§5.2 步骤6] sleep 45 等待启动..."
sleep 45
STATUS=$(ssh tycloud "systemctl is-active ${UNIT}")
echo "   服务状态: $STATUS"
PROC=$(ssh tycloud "ps -ef | grep ${SVC}.jar | grep -v grep | wc -l")
echo "   进程数: $PROC"
if [ "$STATUS" != "active" ] || [ "$PROC" -lt 1 ]; then
  echo "!! 进程未存活，立即回滚（§5.3）"
  ssh tycloud "cp -a ${BACKUP} ${JAR} && chown root:root ${JAR} && systemctl restart ${UNIT}; sleep 45; systemctl is-active ${UNIT}"
  exit 1
fi

# ---------- 步骤 7：健康检查与冒烟 ----------
echo ">> [§5.2 步骤7] 健康检查 /actuator/health"
HEALTH=$(ssh tycloud "curl -sS --max-time 10 http://127.0.0.1:${PORT}/actuator/health" 2>/dev/null)
echo "   health: ${HEALTH:-<无响应>}"
echo ">> 关键端点冒烟 (200/302 为正常)"
for ep in $SMOKE; do
  CODE=$(ssh tycloud "curl -s -o /dev/null -w '%{http_code}' --max-time 8 -L http://127.0.0.1:${PORT}${ep}" 2>/dev/null)
  echo "   ${ep} -> HTTP ${CODE:-TIMEOUT}"
done

# ---------- 步骤 8：启动日志 ----------
echo ">> [§5.2 步骤8] 启动日志末 80 行"
ssh tycloud "tail -200 ${LOG} 2>/dev/null | grep -iE 'APPLICATION FAILED|BeanCreation|Port already|Started .* in |ERROR' | tail -20"

echo "================================================================"
echo "[§5] $SVC 发版完成。备份包保留于: $BACKUP（确认稳定后再清理）"
echo "================================================================"

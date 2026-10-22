# -*- coding: utf-8 -*-
"""在【线上真实页面】的 JS 环境里调用 plIsStuck / plFailedStep 验证判定。
只读：只调用页面函数，不写任何数据。"""
import sys, time
sys.path.insert(0, '.')
from _cdp import open_tab

BASE = "https://lenscabin.com/merchant"
c, _ = open_tab(BASE + "/login", wait_ms=2000)
if "login" in (c.js("location.href") or ""):
    c.type_text('input[name="username"]', "sjdz", wait_ms=300)
    c.type_text('input[name="password"]', "admin321", wait_ms=300)
    c.click('button[type="submit"]', wait_ms=3500)
c.goto(BASE + "/ai/pipeline?tab=pipeline", wait_ms=3500)

print("线上页面函数存在性:", c.js("({plIsStuck: typeof plIsStuck, plFailedStep: typeof plFailedStep, plRerun: typeof plRerun})"))

# 线上真实任务（当前选中/第一个）的判定
print("当前任务判定:", c.js("""(function(){
  if(typeof PL_TASK==='undefined'||!PL_TASK) return 'PL_TASK 未加载';
  return {taskId:PL_TASK.taskId, status:PL_TASK.status, lastError:PL_TASK.lastError||'(空)',
          stuck:plIsStuck(PL_TASK)};})()"""))

# 用线上真实函数判定「老失败任务形态」（status=FAILED、步骤仍PENDING、lastError空）
cases = {
  "老失败任务(CP886FEDCF 形态)": {"status": "FAILED", "currentStep": 2, "step1Status": "AUTO_APPROVED",
      "step2Status": "PENDING", "step3Status": "PENDING", "step4Status": "PENDING", "step5Status": "PENDING",
      "lastError": "", "retryCount": 0},
  "正常成功任务": {"status": "COMPLETED", "currentStep": 6, "step1Status": "AUTO_APPROVED",
      "step2Status": "APPROVED", "step3Status": "APPROVED", "step4Status": "APPROVED", "step5Status": "APPROVED",
      "lastError": "", "retryCount": 0},
  "步骤级失败(有lastError)": {"status": "REVIEW", "currentStep": 2, "step1Status": "AUTO_APPROVED",
      "step2Status": "FAILED", "step3Status": "PENDING", "step4Status": "PENDING", "step5Status": "PENDING",
      "lastError": "调用AI超时", "retryCount": 1},
}
for name, t in cases.items():
    r = c.js("(function(t){return {stuck:plIsStuck(t), targetStep:(typeof plFailedStep==='function'?plFailedStep(t):'-')};})(%s)"
             % __import__("json").dumps(t, ensure_ascii=False))
    print("  %-24s stuck=%-5s 重跑目标步骤=%s" % (name, r["stuck"], r["targetStep"]))
c.close()

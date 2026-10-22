# -*- coding: utf-8 -*-
"""抽出「审核通过并发布 → 选择账号」弹窗，生成独立静态预览页（离线可开）"""
import re, os

BASE = r"D:\workspace-java\lenscabin-platform"
SRC = os.path.join(BASE, "mod-merchant", "src", "main", "resources", "templates", "merchant", "ai", "pipeline.html")
OUT = os.path.join(BASE, "_preview_pubsel.html")

html = open(SRC, encoding="utf-8").read()

# 1) 弹窗 DOM
m = re.search(r"<!-- 审核通过并发布.*?(?=<!-- 全屏查看弹窗)", html, re.S)
modal = m.group(0) if m else ""

# 2) 相关 JS 函数
def grab(pat):
    mm = re.search(pat, html, re.S)
    return mm.group(0) if mm else ""

js_pub = grab(r"/\* ===== 审核通过并发布.*?(?=function auditContent\(action\) \{)")
js_esc = grab(r"function plEsc\(s\) \{.*?\n\}")
js_short = grab(r"function plShort\(s, n\) \{.*?\n\}")
js_icon = grab(r"var PL_PLAT_ICON = \{.*?\};")

demo = """var PUB_DEMO = {
  "抖音": [{"id": "69c92aac398e5ae930132536", "name": "门店主号"}, {"id": "69c92aac398e5ae930139999", "name": "员工小号"}],
  "快手": [{"id": "69c92af5546bcc77c0b1bd7b", "name": "门店主号"}],
  "小红书": [{"id": "69c92b95398e5ae9301332b6", "name": "门店种草号"}],
  "哔哩哔哩": [{"id": "69c92bbf1b69ccf11cfdf632", "name": ""}],
  "头条号": [{"id": "69c92bfd398e5ae9301339bb", "name": ""}]
};"""

page = """<!DOCTYPE html><html lang="zh-CN"><head><meta charset="utf-8"><title>发布账号选择 · 预览</title></head>
<body style="margin:0;font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,'PingFang SC','Microsoft YaHei',sans-serif;background:#f8fafc;">
<div style="background:#fffbeb;border-bottom:1px solid #fde68a;padding:10px 20px;font-size:12px;color:#92400e;">
静态预览：审核通过并发布时弹出的账号选择框。账号数据为示例（含一个编造的「员工小号」用于展示多账号形态），默认全选，可逐个取消。
</div>
<div style="padding:24px;">
  <div style="font-size:14px;color:#374151;margin-bottom:12px;">下面是弹窗本身（点「确认发布」不会真的发布，仅提示）：</div>
</div>
__MODAL__
<script>
function openModal(id){ document.getElementById(id).style.display='flex'; }
function closeModal(id){ document.getElementById(id).style.display='none'; }
function showToast(msg){ alert(msg); }
__ICON__
__ESC__
__SHORT__
__PUBJS__
__DEMO__
function plPublishDo(){
  var els=document.querySelectorAll('.pubSelBox'), accounts={}, platforms=[];
  for(var i=0;i<els.length;i++){ if(!els[i].checked) continue;
    var p=els[i].getAttribute('data-p'), id=els[i].getAttribute('data-id');
    if(!accounts[p]){ accounts[p]=[]; platforms.push(p); } accounts[p].push(id); }
  if(!platforms.length){ alert('至少选择一个账号'); return; }
  alert('本次将发布到：\\n'+Object.keys(accounts).map(function(p){ return p+'（'+accounts[p].length+' 个账号）'; }).join('\\n'));
}
plPublishConfirm(PUB_DEMO);
</script>
</body></html>
"""

page = (page.replace("__MODAL__", modal)
            .replace("__ICON__", js_icon)
            .replace("__ESC__", js_esc)
            .replace("__SHORT__", js_short)
            .replace("__PUBJS__", js_pub)
            .replace("__DEMO__", demo))

open(OUT, "w", encoding="utf-8").write(page)
print("pubsel preview:", OUT, len(page), "chars")
print("modal dom:", len(modal), "| js:", len(js_pub))

# -*- coding: utf-8 -*-
"""数字员工中心 V2 版面预览（2026-12-11 23:58，按用户确认截图）

用途：不发版的前提下，把「已改好的生产模板」渲染成可目视的样子。
  1) DOM 真源 = 生产模板里新增的三块（页面头 / 实时概览 / 派活卡头）；
  2) JS 真源 = 模板里的 V2 胶水层（正则抽出，预览与生产同一份）；
  3) 数据真源 = 线上同账号 GET 的真实返回（roster / profiles / automation 夹具）；
  4) CSS = 本地 6 层 + workbench-v2-layout.css。
输出：_preview/_design/workbench-v2-preview.html / _preview/_shots-v2/workbench-v2-preview.png
"""
import json
import os
import re
import subprocess
import sys
from pathlib import Path

ROOT = Path(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
TPL = ROOT / "mod-merchant/src/main/resources/templates/merchant/ai/workbench.html"
BASE = ROOT / "_preview/_render_workbench_fixed.html"      # 线上 DOM + 本地浅色层
OUT = ROOT / "_preview/_design/workbench-v2-preview.html"
PNG = ROOT / "_preview/_shots-v2/workbench-v2-preview.png"
CSS = ROOT / "_preview/_design/workbench-v2-layout.css"
FIX = ROOT / "_preview/_fixtures"
EDGE = r"C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe"


def extract_glue():
    t = TPL.read_text(encoding="utf-8")
    i = t.index("V2 版面胶水层")
    a = t.rindex("<script>", 0, i)
    b = t.index("</script>", i) + len("</script>")
    return t[a:b]


def fixtures():
    def load(n):
        return json.load(open(FIX / n, encoding="utf-8"))
    return {
        "/merchant/api/ai/employee/roster": load("employee_roster.json"),
        "/merchant/api/ai/employee/profiles": load("employee_profiles.json"),
        "/merchant/api/ai/automation": load("automation.json"),
    }


def build():
    t = BASE.read_text(encoding="utf-8")
    tpl = TPL.read_text(encoding="utf-8")

    # 1) 版面层
    anchor = [l for l in t.split("\n") if "workbench-light-v3.css" in l and "<link" in l]
    if not anchor:
        raise RuntimeError("找不到 workbench-light-v3.css 锚点")
    t = t.replace(anchor[0], anchor[0] + '\n    <link rel="stylesheet" href="file:///%s">'
                  % str(CSS).replace("\\", "/"), 1)

    # 2) 接口夹具（去掉原来的悬挂桩）
    t = re.sub(r"<script>window\.fetch=function\(\)\{return new Promise\(function\(\)\{\}\);?\};?</script>", "", t)
    shim = ("<script>(function(){var F=%s;window.fetch=function(u){var s=String(u);"
            "for(var k in F){if(s.indexOf(k)>=0){return Promise.resolve({ok:true,status:200,"
            "json:function(){return Promise.resolve(F[k]);},text:function(){return Promise.resolve(JSON.stringify(F[k]));}});}}"
            "return new Promise(function(){});};})();</script>") % json.dumps(fixtures(), ensure_ascii=False)
    t = t.replace("<head>", "<head>\n" + shim, 1)

    # 3) 三块 DOM 直接从模板抽（预览与生产同一份标记）
    ph_a = tpl.index('<div class="v2-page-head">')
    ph_b = tpl.index('<!-- 二级导航', ph_a)
    page_head = tpl[ph_a:ph_b]

    kp_a = tpl.index('<div class="v2-kpis"')
    kp_b = tpl.index('<!-- 顶栏 -->', kp_a)
    kpis = tpl[kp_a:kp_b]

    dh_a = tpl.index('<div class="dispatch-head">')
    dh_b = tpl.index('</div>', dh_a) + len('</div>')
    dispatch_head = tpl[dh_a:dh_b]

    nav = t.index('<!-- 二级导航')
    t = t[:nav] + page_head + t[nav:]

    i = t.index('<div class="ops-wrap">') + len('<div class="ops-wrap">')
    t = t[:i] + "\n" + kpis + t[i:]

    t = t.replace('<section class="dispatch" aria-label="下达任务">\n        <div class="dispatch-row">',
                  '<section class="dispatch" aria-label="下达任务">\n' + dispatch_head
                  + '\n        <div class="dispatch-row">', 1)

    # 4) 同一份胶水 JS
    t = t.replace("</body>", extract_glue() + "</body>", 1)

    OUT.write_text(t, encoding="utf-8")
    print("BUILD", OUT, len(t))


def shot():
    PNG.parent.mkdir(parents=True, exist_ok=True)
    if PNG.exists():
        PNG.unlink()
    subprocess.run([EDGE, "--headless", "--disable-gpu", "--no-sandbox", "--hide-scrollbars",
                    "--window-size=1440,1000", "--force-device-scale-factor=1", "--virtual-time-budget=7000",
                    "--screenshot=" + str(PNG), "file:///" + str(OUT).replace("\\", "/")],
                   stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=90)
    print("SHOT ", PNG, PNG.exists())


if __name__ == "__main__":
    build()
    shot()
    sys.exit(0 if PNG.exists() else 1)

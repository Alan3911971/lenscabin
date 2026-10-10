# -*- coding: utf-8 -*-
"""以生产 15:21 基线为底，叠加本会话独有增量（操作过程条 + 生成过程时间线）。
函数体从本地当前 pipeline.html 抽取，避免手写出错。锚点替换，保留基线上他人全部改动。
用法： python _build_v2.py           # 生成 _preview_v2.html 预览
       python _build_v2.py --write   # 正式写回 pipeline.html
"""
import io, os, re, sys

ROOT = os.path.dirname(os.path.abspath(__file__))
BASE = os.path.join(ROOT, "_prod_baseline", "pipeline_1521.html")
CUR = os.path.join(ROOT, "mod-merchant", "src", "main", "resources",
                   "templates", "merchant", "ai", "pipeline.html")
OUT_PREVIEW = os.path.join(ROOT, "_preview_v2.html")


def read(p):
    return io.open(p, encoding="utf-8").read()


def grab_fn(src, name):
    m = re.search(r'\nfunction ' + name + r'\(', src)
    if not m:
        raise SystemExit("本地模板里找不到函数 " + name)
    i = src.index("{", m.start())
    d, k = 0, i
    while k < len(src):
        if src[k] == "{":
            d += 1
        elif src[k] == "}":
            d -= 1
            if d == 0:
                break
        k += 1
    return src[m.start():k + 1]


def rep(text, old, new, label):
    if text.count(old) != 1:
        raise SystemExit("[%s] 锚点命中 %d 次（应为 1），中止" % (label, text.count(old)))
    return text.replace(old, new, 1)


base = read(BASE)
cur = read(CUR)

fns = "\n\n".join([grab_fn(cur, n) for n in ("plProcessBar", "plGenProcess", "plToggleGen")])

# A. 骨架：操作过程条容器
base = rep(base,
           '请从「内容列表」中选择一条内容</h2>',
           '请从「内容列表」中选择一条内容</h2>\n'
           '                    <div id="detailProc" style="margin-bottom:12px;"></div>',
           "A detailProc")

# B. 骨架：生成过程容器
base = rep(base,
           '<div id="detailPub" style="margin-top:12px;"></div>',
           '<div id="detailPub" style="margin-top:12px;"></div>\n'
           '                <div id="detailGen"></div>',
           "B detailGen")

# C. renderDetail 顶部补声明
base = rep(base,
           "    var opsEl = document.getElementById('detailOps');",
           "    var opsEl = document.getElementById('detailOps');\n"
           "    var procEl = document.getElementById('detailProc');\n"
           "    var genEl = document.getElementById('detailGen');",
           "C 声明")

# D. 未选中时清空
base = rep(base,
           "        if (opsEl) opsEl.innerHTML = '';\n        return;",
           "        if (opsEl) opsEl.innerHTML = '';\n"
           "        if (procEl) procEl.innerHTML = '';\n"
           "        if (genEl) genEl.innerHTML = '';\n        return;",
           "D 清空")

# E. 选中时渲染操作过程条
base = rep(base,
           "    var step = PL_STEPS.filter(function (s) { return s.n === PL_STEP; })[0] || PL_STEPS[0];",
           "    if (procEl) procEl.innerHTML = plProcessBar(PL_TASK);\n"
           "    var step = PL_STEPS.filter(function (s) { return s.n === PL_STEP; })[0] || PL_STEPS[0];",
           "E 渲染proc")

# F. renderDetail 末尾渲染生成过程 + 追加函数
base = rep(base,
           "    if (pubEl) pubEl.innerHTML = plPublishBox(PL_TASK);\n}",
           "    if (pubEl) pubEl.innerHTML = plPublishBox(PL_TASK);\n"
           "    if (genEl) genEl.innerHTML = plGenProcess(PL_TASK);\n}\n\n" + fns,
           "F 渲染gen+函数")

write = "--write" in sys.argv
target = CUR if write else OUT_PREVIEW
io.open(target, "w", encoding="utf-8").write(base)
print("%s -> %s" % ("已写回正式模板" if write else "预览已生成", target))
print("行数:", base.count("\n"))
for k in ("detailProc", "detailGen", "plProcessBar", "plGenProcess", "plToggleGen",
          "openItemMenu(event, 'keyword'", "deleteWxAccount", "plVideoBox", "wxWsPath"):
    print("  %-32s %d" % (k, base.count(k)))

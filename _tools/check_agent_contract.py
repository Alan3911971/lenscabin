# -*- coding: utf-8 -*-
"""Agent 能力表契约守卫（常驻检查，勿删）：

比对前端 page-ai.js 的 APP_AGENTS 能力表 与 后端 AppAgentCatalog 的 Kind/redirectScreen 是否一致，
并校验 go 目标是否在 screens.js 的 NAV_SCREENS 里登记。

前后端能力表是「双份维护」，历史上出过 TECH 后端标 ENGINE、前端标 REDIRECT 的不一致
（2026-11-18 QA 发现 1），直调接口会绕过前端判定去建任务。任何一方改动能力表后都要跑这个脚本。

用法（必须在仓库根执行）：
    python _tools/check_agent_contract.py
期望输出：backend codes 与 frontend codes 相等、双向零差集、kind/redirect mismatch 为 (none)、
所有 go 目标均 OK。
"""
import re

cat = open('mod-merchant/src/main/java/com/lenscabin/merchant/support/AppAgentCatalog.java', encoding='utf-8').read()
be = {}
for m in re.finditer(r'new AgentSpec\("([A-Z]+)",\s*"([^"]*)",\s*Kind\.([A-Z]+),\s*"([^"]*)"', cat):
    be[m.group(1)] = (m.group(3), m.group(4))

fe_txt = open('_app_v2/split-src/page-ai.js', encoding='utf-8').read()
blk = fe_txt[fe_txt.find('var APP_AGENTS = {'):]
blk = blk[:blk.find('\n  };')]
fe = {}
pat = re.compile(r"([A-Z]+):\s*\{\s*kind:\s*'([A-Z]+)'(?:,\s*go:\s*'([a-z]+)')?")
for m in pat.finditer(blk):
    fe[m.group(1)] = (m.group(2), m.group(3) or '')

print("backend codes: %d  frontend codes: %d" % (len(be), len(fe)))
print("only in backend :", sorted(set(be) - set(fe)))
print("only in frontend:", sorted(set(fe) - set(be)))

print("--- kind / redirect mismatch ---")
bad = 0
for k in sorted(set(be) & set(fe)):
    bk, bg = be[k]
    fk, fg = fe[k]
    if bk != fk or (bg or '') != (fg or ''):
        print("  MISMATCH %s: backend kind=%s go=%r | frontend kind=%s go=%r" % (k, bk, bg, fk, fg))
        bad += 1
if not bad:
    print("  (none)")

nav = open('_app_v2/split/screens.js', encoding='utf-8').read()
print("--- go 目标是否在 NAV_SCREENS 登记 ---")
for k, (fk, fg) in sorted(fe.items()):
    if fg:
        ok = ('"s-%s"' % fg) in nav
        print("  %s -> %s : %s" % (k, fg, 'OK' if ok else '* NAV_SCREENS 里没有 s-%s' % fg))

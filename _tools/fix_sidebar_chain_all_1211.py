# -*- coding: utf-8 -*-
"""商家后台「自建 head + 母版 V2 侧栏」页面补 CSS 链路（2026-12-11 23:30）

背景：12-11 20:30 侧栏 V2 上线时，母版 layout.html 的 head 里加了 5 层 CSS；
      但有 14 个页面自建 <head>（不引 layout :: head(...)），只引到 layout-v2.css，
      于是它们拿的是母版的新 V2 侧栏 DOM、却没有 V2 侧栏样式 → 侧栏散架。
      数字员工中心（ai/workbench.html）就是最显眼的一个。

做法：在每页 head 内 layout-v2.css 那一行之后，按母版同序补 5 条 link。
      幂等、保持原行尾、写入前备份到 _backups/sidebar-chain-20261211/。

用法：python _tools/fix_sidebar_chain_all_1211.py apply|verify|rollback
"""
import os
import re
import shutil
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
TPL = os.path.join(ROOT, "mod-merchant/src/main/resources/templates/merchant")
BAKDIR = os.path.join(ROOT, "_backups/sidebar-chain-20261211")

CHAIN = ["theme-ybg-v3.css", "design-ybg-v3.css", "sidebar-v2.css",
         "sidebar-v2-fix.css", "design-v2-system.css"]
HEAD_RE = re.compile(r"layout\s*::\s*head\s*\(")
SIDE_MARK = ("layout :: sidebar", "merchant-sidebar", "admin-sidebar")


def targets():
    out = []
    for dp, _, fs in os.walk(TPL):
        for f in sorted(fs):
            if not f.endswith(".html"):
                continue
            p = os.path.join(dp, f)
            t = open(p, encoding="utf-8", errors="ignore").read()
            if not t.lstrip("\ufeff").startswith("<!DOCTYPE") and "<head>" not in t:
                continue
            if HEAD_RE.search(t):                       # 走母版 head，天然继承
                continue
            if not any(m in t for m in SIDE_MARK):
                continue
            if all(c in t for c in CHAIN):
                continue
            if "</head>" not in t:
                continue
            out.append(p)
    return out


def line_ending(text):
    crlf = text.count("\r\n")
    lf = text.count("\n") - crlf
    return "\r\n" if crlf > lf else "\n"


def apply():
    ps = targets()
    print("TARGETS", len(ps))
    os.makedirs(BAKDIR, exist_ok=True)
    for p in ps:
        rel = os.path.relpath(p, TPL).replace("\\", "/")
        raw = open(p, "rb").read()
        bak = os.path.join(BAKDIR, rel.replace("/", "__"))
        if not os.path.exists(bak):
            open(bak, "wb").write(raw)
        text = raw.decode("utf-8")
        eol = line_ending(text)
        lines = text.split(eol)
        # 找 layout-v2.css 那一行
        idx = [i for i, l in enumerate(lines) if "layout-v2.css" in l and "<link" in l]
        if len(idx) != 1:
            raise RuntimeError("%s: layout-v2.css 锚点 %d 处" % (rel, len(idx)))
        i = idx[0]
        indent = lines[i][:len(lines[i]) - len(lines[i].lstrip())]
        add = []
        for c in CHAIN:
            if c in text:
                continue
            add.append('%s<link rel="stylesheet" th:href="@{/static/merchant/%s}">' % (indent, c))
        if not add:
            print("  SKIP", rel)
            continue
        lines[i + 1:i + 1] = add
        open(p, "wb").write(eol.join(lines).encode("utf-8"))
        print("  ADD  %-42s +%d" % (rel, len(add)))
    return 0


def verify():
    ps = targets()
    ok = 0
    bad = []
    allpages = 0
    for dp, _, fs in os.walk(TPL):
        allpages += sum(1 for f in fs if f.endswith(".html"))
    if ps:
        bad.append("仍有 %d 页缺链路" % len(ps))
    for dp, _, fs in os.walk(TPL):
        for f in fs:
            if not f.endswith(".html"):
                continue
            p = os.path.join(dp, f)
            t = open(p, encoding="utf-8", errors="ignore").read()
            rel = os.path.relpath(p, TPL).replace("\\", "/")
            if HEAD_RE.search(t) or not any(m in t for m in SIDE_MARK):
                continue
            pos = [t.find('<link rel="stylesheet" th:href="@{/static/merchant/%s}">' % c) for c in CHAIN]
            cond = all(x >= 0 for x in pos) and pos == sorted(pos)
            if cond:
                ok += 1
            else:
                bad.append(rel)
    print("自建 head 用母版侧栏页面：%d 页链路齐全，模板总数 %d" % (ok, allpages))
    if bad:
        print("FAIL:")
        for b in bad:
            print("  -", b)
        return 1
    print("RESULT PASS")
    return 0


def rollback():
    n = 0
    for f in os.listdir(BAKDIR):
        rel = f.replace("__", "/")
        dst = os.path.join(TPL, rel)
        shutil.copy2(os.path.join(BAKDIR, f), dst)
        n += 1
    print("ROLLED BACK", n)
    return 0


if __name__ == "__main__":
    mode = sys.argv[1] if len(sys.argv) > 1 else "verify"
    if mode == "apply":
        apply()
        sys.exit(verify())
    if mode == "rollback":
        sys.exit(rollback())
    sys.exit(verify())

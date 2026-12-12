# -*- coding: utf-8 -*-
"""V2 页头注入器（幂等，默认 dry-run）

背景：162 模板里 90 页没有页头（只有母版顶栏一行 page-title）。V2 语言（workbench 已确认）
      要求「页头承载 这是什么 / 状态 / 主操作」，且顶栏不再重复标题。
做法：给有 pv2 结构或业务列表页补标准页头块；标题取母版 `layout :: header(...)` 的实参，
      变量形如 ${pageTitle} 则注入 th:text，字面量则直接写入（不做任何数据伪造）。
跳过：已有页头、无侧栏页（login/factory login/h5/test/chat 等）、大屏、看板、表单页。
用法：python _tools/inject_page_head_1212.py            # dry-run 打清单
      python _tools/inject_page_head_1212.py apply      # 写入（带备份）
"""
import re, shutil, sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
TPL = ROOT / "mod-merchant/src/main/resources/templates/merchant"
BAK = ROOT / "_backups/page-head-20261212"

SKIP_NAME = re.compile(r"(login|test|chat|geo-frag|board-fullscreen|-board-|fullscreen|h5/|"
                       r"kanban|workbench|agent-workbench|store-board-preview)", re.I)

HEAD_BLOCK = '''    <!-- V2 页头（2026-12-12 统一）：页内标题承载层级，母版顶栏退为面包屑 -->
    <div class="pv2-head">
      <div class="pv2-head-titles">
        <h1 class="pv2-title"><span{th_attr}>{text}</span></h1>
      </div>
    </div>

'''

SNAP_BLOCK = '''    <!-- V2 页头（快照） -->
    <div class="pv2-head">
      <div class="pv2-head-titles">
        <h1 class="pv2-title"><span>页面标题</span></h1>
      </div>
    </div>

'''


def header_arg(t):
    """取 layout :: header(...) 的实参"""
    m = re.search(r'layout\s*::\s*header\(\s*(.*?)\s*\)\s*\}?"', t)
    return m.group(1).strip() if m else None


def build(rel, t, arg):
    if arg is None:
        return None, "no-header-fragment"
    if 'pv2-head' in t or 'v2-page-head' in t:
        return None, "already-has-head"
    m = re.search(r'\$\{\s*pageTitle\s*\}', arg)
    if m:
        return HEAD_BLOCK.format(th_attr=' th:text="${pageTitle}"', text="页面标题"), "var-pageTitle"
    lit = re.search(r"['\"]([^'\"]+)['\"]", arg)
    if lit:
        return HEAD_BLOCK.format(th_attr="", text=lit.group(1)), "literal"
    return None, "unknown-arg:" + arg[:40]


def anchor_of(t):
    """内容区第一个子元素的插入点：<div class="merchant-content ..."> 之后"""
    m = re.search(r'<div class="merchant-content[^"]*"[^>]*>\s*\n', t)
    return m.end() if m else None


SNAP = ROOT / "_preview/_perpage"


def snap_path(rel):
    """快照文件名：ai/pipeline.html -> _preview/_perpage/ai__pipeline.html"""
    return SNAP / rel.replace("/", "__")


def main():
    apply = "apply" in sys.argv
    done, skipped = [], []
    for p in sorted(TPL.rglob("*.html")):
        rel = p.relative_to(TPL).as_posix()
        t = p.read_text(encoding="utf-8")
        if 'th:fragment="sidebar"' in t:
            continue
        if SKIP_NAME.search(rel):
            skipped.append((rel, "skip-name"))
            continue
        if 'merchant-content' not in t:
            skipped.append((rel, "no-content"))
            continue
        arg = header_arg(t)
        block, why = build(rel, t, arg)
        if block is None:
            skipped.append((rel, why))
            continue
        a = anchor_of(t)
        if a is None:
            skipped.append((rel, "no-anchor"))
            continue
        done.append((rel, why, arg[:40]))
        if apply:
            bak = BAK / rel
            bak.parent.mkdir(parents=True, exist_ok=True)
            if not bak.exists():
                shutil.copy2(p, bak)
            p.write_text(t[:a] + block + t[a:], encoding="utf-8", newline="")
            # 同步快照（快照是伪渲染的静态版，不含 th:*）
            sp = snap_path(rel)
            if sp.exists():
                st = sp.read_text(encoding="utf-8", errors="ignore")
                if 'pv2-head' not in st:
                    sm = re.search(r'<div class="merchant-content[^"]*"[^>]*>\s*\n', st)
                    if sm:
                        sb = sp.parent / "_bak" / sp.name
                        if not sb.exists():
                            sb.parent.mkdir(parents=True, exist_ok=True)
                            shutil.copy2(sp, sb)
                        sp.write_text(st[:sm.end()] + SNAP_BLOCK + st[sm.end():],
                                      encoding="utf-8", newline="")
    print("将注入 %d 页；跳过 %d 页" % (len(done), len(skipped)))
    for rel, why, arg in done:
        print("  + %-44s %-14s %s" % (rel, why, arg))
    print("\n-- 跳过（前 30） --")
    for rel, why in skipped[:30]:
        print("  - %-44s %s" % (rel, why))
    if apply:
        print("\nAPPLIED, backups ->", BAK)


if __name__ == "__main__":
    main()

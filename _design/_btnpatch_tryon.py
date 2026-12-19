# -*- coding: utf-8 -*-
"""tryon.html 按钮细节统一 —— 只改实测到的矩形按钮，圆形/胶囊/容器/标签一律不碰。

规则（与前 18 页同一套，来自 _pc_site_preview.html）：
  高度→圆角 48/14 · 44/14 · 40/12 · 36/11 · 32/10 · 28/9 · 24/7，字重 650

刻意不动：
  - 圆形/w==h 的控件（50% / 999px）——改圆角会把圆变方
  - <span id="param*"> 这类参数标签（不是按钮，属于禁止触碰的非按钮元素）
  - 实测没渲染出来、无法验证的按钮（如 resetSendCodeBtn）
  - ts-tab / login-tab：带 border-bottom 指示器的 Tab
"""
import os, re, shutil, sys

ROOT = r"D:\workspace-java\lenscabin-platform\_design"
P = os.path.join(ROOT, 'tryon.html')

# (内联 style 片段原文, 期望出现次数, 目标圆角, 是否补字重)
INLINE = [
    (b'style="flex:1;min-width:70px;padding:8px 12px;border:1px solid var(--line);'
     b'border-radius:4px;background:#fff;color:var(--ink);font-size:14px;cursor:pointer"',
     5, '12px', True),
    (b'style="flex:1;min-width:70px;padding:8px 12px;border:1px solid var(--gilt);'
     b'border-radius:4px;background:var(--gilt);color:#fff;font-size:14px;cursor:pointer"',
     2, '12px', True),
    (b'style="flex:1;padding:8px 12px;border:1px solid var(--line);'
     b'border-radius:4px;background:#fff;color:var(--ink);font-size:14px;cursor:pointer"',
     2, '12px', True),
    (b'style="flex:1;padding:10px 16px;border:none;border-radius:4px;'
     b'background:var(--ink);color:#fff;font-size:14px;cursor:pointer"',
     1, '14px', True),
]

RULE = re.compile(rb'([^{}]+)\{([^{}]*)\}', re.S)
STYLE = re.compile(rb'(<style[^>]*>)(.*?)(</style>)', re.S | re.I)


def patch_rule(css, selector, prop, newval):
    want = selector.encode()
    hits = []
    for m in RULE.finditer(css):
        sel = re.sub(rb'\s+', b' ', m.group(1)).strip()
        if b'*/' in sel:
            sel = sel.split(b'*/')[-1].strip()
        if sel == want:
            hits.append(m)
    if not hits:
        return css, 'NOT-FOUND'
    target = hits[-1]
    body = target.group(2)
    pat = re.compile((r'((?:^|;)\s*' + prop + r'\s*:\s*)([^;]*)').encode())
    if pat.search(body):
        nb, note = pat.sub(lambda m: m.group(1) + newval.encode(), body, count=1), 'replaced'
    else:
        tail = b';' if not body.rstrip().endswith(b';') else b''
        nb = body.rstrip() + tail + ('%s:%s' % (prop, newval)).encode() + b';'
        note = 'added'
    return css[:target.start(2)] + nb + css[target.end(2):], note


CSS_PLAN = [
    ('.ts-card .try-btn', 'border-radius', '12px'),
    ('.ts-card .try-btn', 'font-weight', '650'),
    ('.ts-zoom-ctrl button', 'border-radius', '7px'),   # 11px 小号触控微调，字重不统以免糊
]


def main():
    apply = '--apply' in sys.argv
    print('MODE:', 'APPLY' if apply else 'DRY-RUN')
    orig = open(P, 'rb').read()
    html = orig
    total = 0
    for frag, cnt, radius, addfw in INLINE:
        got = html.count(frag)
        if got != cnt:
            print('  !! 锚点次数不符 %d != %d，跳过' % (got, cnt))
            continue
        # 4px -> 目标圆角
        new = frag.replace(b'border-radius:4px', ('border-radius:%s' % radius).encode())
        if addfw:
            new = new.replace(b'cursor:pointer"', b'cursor:pointer;font-weight:650"')
        html = html.replace(frag, new)
        total += got
        print('  [内联 x%d] 4px -> %s  +font-weight:650' % (got, radius))
    for sel, prop, val in CSS_PLAN:
        notes = []

        def _repl(mo, sel=sel, prop=prop, val=val):
            css, nt = patch_rule(mo.group(2), sel, prop, val)
            notes.append(nt)
            return mo.group(1) + css + mo.group(3)

        html = STYLE.sub(_repl, html)
        ok = [n for n in notes if n != 'NOT-FOUND']
        print('  [CSS] %-26s %-14s -> %-5s (%s)' % (sel, prop, val, ok[0] if ok else '未找到'))
        if ok:
            total += 1
    print('%d 处改动  (%d -> %d 字节)' % (total, len(orig), len(html)))
    if apply and html != orig:
        bak = P + '.bak-btn'
        if not os.path.exists(bak):
            shutil.copyfile(P, bak)
        open(P, 'wb').write(html)
        print('written')


if __name__ == '__main__':
    main()

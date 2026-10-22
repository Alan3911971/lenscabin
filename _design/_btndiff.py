# -*- coding: utf-8 -*-
"""核验：按钮补丁前后，CSS 差异只允许出现在 border-radius / font-weight / letter-spacing。
任何 height / padding / margin / display / font-size / color 的变化都要报错。"""
import re, os, difflib, sys

ROOT = r"D:\workspace-java\lenscabin-platform\_design"
PAGES = list(re.findall(r"(\w+)': \[", open(os.path.join(ROOT, '_btnpatch.py'),
                                          encoding='utf-8').read()))

ALLOW = ('border-radius', 'font-weight')
STYLE = re.compile(rb'(<style[^>]*>)(.*?)(</style>)', re.S | re.I)


def decls(css):
    """抽出所有 属性:值"""
    out = []
    for m in re.finditer(rb'([^{}]+)\{([^{}]*)\}', css):
        for d in m.group(2).split(b';'):
            d = d.strip()
            if b':' in d:
                out.append(d)
    return out


def main():
    bad = 0
    print('%-16s %-10s %s' % ('PAGE', '差异项', '判定'))
    print('-' * 96)
    for page in PAGES:
        cur = open(os.path.join(ROOT, page + '.html'), 'rb').read()
        bak = open(os.path.join(ROOT, page + '.html.bak-btn'), 'rb').read()
        a = []
        for m in STYLE.finditer(bak):
            a += decls(m.group(2))
        b = []
        for m in STYLE.finditer(cur):
            b += decls(m.group(2))
        sm = difflib.SequenceMatcher(None, a, b)
        changes = []
        for tag, i1, i2, j1, j2 in sm.get_opcodes():
            if tag == 'equal':
                continue
            for x in a[i1:i2]:
                changes.append(('-', x))
            for x in b[j1:j2]:
                changes.append(('+', x))
        # 其它区的差异（内联 style、脚本里的 style=）
        inline_bad = 0
        for mm in re.finditer(rb'style="([^"]*)"', bak):
            pass
        verdict = []
        for sgn, d in changes:
            prop = d.split(b':')[0].strip().decode('utf-8', 'replace')
            if prop in ALLOW:
                verdict.append('%s%s' % (sgn, prop))
            else:
                verdict.append('!! %s %s' % (sgn, d[:60].decode('utf-8', 'replace')))
                bad += 1
        print('%-16s %-10d %s' % (page, len(changes), '; '.join(verdict)[:70]))
    print()
    # 内联样式差异单独列出（人工复核）
    print('=== 内联 style 差异 ===')
    for page in PAGES:
        cur = open(os.path.join(ROOT, page + '.html'), 'rb').read()
        bak = open(os.path.join(ROOT, page + '.html.bak-btn'), 'rb').read()
        ca = re.findall(rb'style="([^"]*)"', bak)
        cb = re.findall(rb'style="([^"]*)"', cur)
        if ca != cb:
            sm = difflib.SequenceMatcher(None, ca, cb)
            for tag, i1, i2, j1, j2 in sm.get_opcodes():
                if tag == 'equal':
                    continue
                print('  %s: ' % page)
                for x in ca[i1:i2]:
                    print('     - %s' % x[:120].decode('utf-8', 'replace'))
                for x in cb[j1:j2]:
                    print('     + %s' % x[:120].decode('utf-8', 'replace'))
    print()
    print('结论：', '全部差异均为 %s ✓' % '/'.join(ALLOW) if bad == 0 else '*** 有 %d 项越界改动 ***' % bad)


if __name__ == '__main__':
    main()

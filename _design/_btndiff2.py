# -*- coding: utf-8 -*-
"""核验：按钮补丁前后，CSS 只允许 border-radius / font-weight 变化。
做法：把声明按 (属性, 值) 做成多重集做差 —— 不受声明顺序影响，比行 diff 可靠。
同时检查 height/padding/margin/display/font-size/color/background/border 的数量与内容完全一致。"""
import re, os, collections, importlib.util, sys

ROOT = r"D:\workspace-java\lenscabin-platform\_design"
spec = importlib.util.spec_from_file_location('bp', os.path.join(ROOT, '_btnpatch.py'))
bp = importlib.util.module_from_spec(spec)
spec.loader.exec_module(bp)
PAGES = list(bp.PLAN.keys())

ALLOW = ('border-radius', 'font-weight')
STYLE = re.compile(rb'(<style[^>]*>)(.*?)(</style>)', re.S | re.I)


def decls(data):
    out = []
    for m in STYLE.finditer(data):
        for m2 in re.finditer(rb'([^{}]+)\{([^{}]*)\}', m.group(2)):
            for d in m2.group(2).split(b';'):
                d = d.strip()
                if b':' in d:
                    out.append(d)
    return out


def main():
    bad = 0
    print('%-16s %-8s %-8s %s' % ('PAGE', '允许差异', '越界', '明细'))
    print('-' * 100)
    for page in PAGES:
        cur = open(os.path.join(ROOT, page + '.html'), 'rb').read()
        bak = open(os.path.join(ROOT, page + '.html.bak-btn'), 'rb').read()
        ca, cb = collections.Counter(decls(bak)), collections.Counter(decls(cur))
        minus = ca - cb
        plus = cb - ca
        oddR = []
        for d in list(minus) + list(plus):
            prop = d.split(b':')[0].strip().decode('utf-8', 'replace')
            if prop not in ALLOW:
                oddR.append(d.decode('utf-8', 'replace'))
                bad += 1
        detail = []
        for d in sorted(set(minus) | set(plus)):
            detail.append('%s→%s' % (d.decode('utf-8', 'replace'),
                                     (plus[d] and '有') or '丢'))
        # 所有非允许属性的取值集合必须不变
        sa = {d for d in ca if d.split(b':')[0].strip().decode() not in ALLOW}
        sb = {d for d in cb if d.split(b':')[0].strip().decode() not in ALLOW}
        gone, came = sa - sb, sb - sa
        if gone or came:
            oddR += ['丢失:%s' % x.decode('utf-8', 'replace')[:50] for x in gone]
            oddR += ['新增:%s' % x.decode('utf-8', 'replace')[:50] for x in came]
            bad += len(gone) + len(came)
        print('%-16s %-8d %-8d %s' % (page, len(minus) + len(plus), len(oddR),
                                      '; '.join(detail)[:56]))
        if oddR:
            for o in oddR[:6]:
                print('       !! %s' % o)
    print()
    print('=== after-sale 额外修复（样式块注释恢复）单独确认 ===')
    cur = open(os.path.join(ROOT, 'after-sale.html'), 'rb').read()
    print('  `*/*:before` 是否还在：', b'*/*:before' in cur)
    print('  `*,*:before` 是否写入：', b'*,*:before' in cur)
    print()
    print('=== 内联 style 差异 ===')
    for page in PAGES:
        cur = open(os.path.join(ROOT, page + '.html'), 'rb').read()
        bak = open(os.path.join(ROOT, page + '.html.bak-btn'), 'rb').read()
        ca, cb = re.findall(rb'style="([^"]*)"', bak), re.findall(rb'style="([^"]*)"', cur)
        if ca != cb:
            for x, y in zip(ca, cb):
                if x != y:
                    print('  %s' % page)
                    print('     - %s' % x.decode('utf-8', 'replace')[:130])
                    print('     + %s' % y.decode('utf-8', 'replace')[:130])
                    for p in not_alllow(x, y):
                        bad += 1
    print()
    print('结论：', '全部差异均为 %s ✓' % '/'.join(ALLOW) if bad == 0
          else '*** 有 %d 项越界改动 ***' % bad)


def not_alllow(x, y):
    out = []
    dx = dict(d.split(b':', 1) for d in x.split(b';') if b':' in d)
    dy = dict(d.split(b':', 1) for d in y.split(b';') if b':' in d)
    for k in set(dx) | set(dy):
        kk = k.strip().decode('utf-8', 'replace')
        if dx.get(k) != dy.get(k) and kk not in ALLOW:
            out.append(kk)
    return out


if __name__ == '__main__':
    main()

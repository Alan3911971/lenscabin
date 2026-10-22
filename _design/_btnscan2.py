# -*- coding: utf-8 -*-
"""扫描 19 页里所有"按钮类" CSS 规则的 圆角/字重/描边 现状（只读）"""
import re, os, collections

ROOT = r"D:\workspace-java\lenscabin-platform\_design"
PAGES = ["index", "products", "product", "cart", "checkout", "orders", "order",
         "member", "login", "addresses", "profile", "after-sale", "tryon",
         "brand-story", "discover", "new-launch", "fission", "fission-member", "shop"]

BTN_SEL = re.compile(r'\.btn[A-Za-z0-9_-]*|\bbutton\b|input\[type=[\'"]?submit')
PROPS = ('border-radius', 'font-weight', 'border', 'box-shadow', 'transition',
         'letter-spacing', 'cursor')
RULE = re.compile(r'([^{}]+)\{([^{}]*)\}', re.S)


def scan_page(name):
    src = open(os.path.join(ROOT, name + '.html'), encoding='utf-8', errors='replace').read()
    styles = re.findall(r'<style[^>]*>(.*?)</style>', src, re.S | re.I)
    res = []
    for st in styles:
        for m in RULE.finditer(st):
            sel = re.sub(r'\s+', ' ', m.group(1)).strip()
            if not sel or sel.startswith('@') or '@' in sel:
                continue
            body = m.group(2)
            if not BTN_SEL.search(sel):
                continue
            props = []
            for line in body.split(';'):
                line = line.strip()
                if not line or ':' not in line:
                    continue
                k, v = line.split(':', 1)
                k, v = k.strip(), v.strip()
                if k in PROPS:
                    props.append((k, v))
            res.append((sel, props))
    return res


if __name__ == '__main__':
    selcat = collections.defaultdict(set)
    rows = []
    for p in PAGES:
        for sel, props in scan_page(p):
            selcat[sel].add(p)
            for k, v in props:
                rows.append((p, sel, k, v))
    print("=== 按钮类选择器（跨页） ===")
    for k, v in sorted(selcat.items(), key=lambda x: -len(x[1])):
        print("  %-52s %d页 %s" % (k[:52], len(v), ",".join(sorted(v))[:64]))
    print()
    print("=== 属性取值分布 ===")
    agg = collections.defaultdict(set)
    for p, sel, k, v in rows:
        agg[(k, v)].add(p)
    for (k, v), ps in sorted(agg.items(), key=lambda x: (x[0][0], -len(x[1]))):
        print("%-14s %-40s %2d页 %s" % (k, v[:40], len(ps), ",".join(sorted(ps))[:66]))

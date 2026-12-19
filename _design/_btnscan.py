# -*- coding: utf-8 -*-
"""扫描 19 页里所有"按钮类" CSS 规则的 圆角/字重/描边/hover 现状（只读，不改）"""
import re, os, collections

ROOT = r"D:\workspace-java\lenscabin-platform\_design"
PAGES = ["index", "products", "product", "cart", "checkout", "orders", "order",
         "member", "login", "addresses", "profile", "after-sale", "tryon",
         "brand-story", "discover", "new-launch", "fission", "fission-member", "shop"]

# 只认"可点击的按钮"选择器：含 btn/button/submit 或 <button>/input[type=submit] 元素选择器
SEL_RE = re.compile(r'^\s*([^{}]+?)\s*\{([^{}]*)\}\s*$', re.M | re.S)
BTN_HINT = ('btn', 'button', 'submit', '-cta', 'buynow', 'buy-now', 'addcart', 'add-cart')

PROPS = ('border-radius', 'font-weight', 'border', 'box-shadow', 'transition')


def split_top(s):
    """把 <style> 内容按顶层 {} 切成 (selector, body)"""
    out, depth, buf, i = [], 0, [], 0
    while i < len(s):
        c = s[i]
        if c == '{':
            depth += 1
            if depth == 1:
                sel = ''.join(buf).strip()
                j = s.find('}', i)
                # 找配对的 }（CSS 顶层无嵌套，足够）
                k, d = i + 1, 1
                while k < len(s) and d:
                    if s[k] == '{':
                        d += 1
                    elif s[k] == '}':
                        d -= 1
                        if d == 0:
                            break
                    k += 1
                body = s[i + 1:k]
                out.append((sel, body))
                i = k + 1
                buf = []
                continue
            buf.append(c)
        else:
            if depth == 0 and c == '}':
                buf = []
            else:
                buf.append(c)
        i += 1
    return out


if __name__ == '__main__':
    agg = collections.defaultdict(dict)   # page -> {sel: {...}}
    allsel = {}
    for p in PAGES:
        src = open(os.path.join(ROOT, p + '.html'), encoding='utf-8', errors='replace').read()
        styles = re.findall(r'<style[^>]*>(.*?)</style>', src, re.S | re.I)
        for st in styles:
            for sel, body in split_top(st):
                low = sel.lower()
                if not any(h in low for h in BTN_HINT):
                    continue
                if '@' in low or 'animation' in low:
                    continue
                props = {}
                for pr in PROPS:
                    for m in re.finditer(r'(?m)(?:^|;)\s*(-?' + pr + r')\s*:\s*([^;]+)', body):
                        props[m.group(1)] = m.group(2).strip()
                key = re.sub(r'\s+', ' ', sel)
                allsel.setdefault(key, set()).add(p)
                if props:
                    agg[p].setdefault(key, {}).update(props)
    print("=== 出现过的按钮类选择器（跨页汇总） ===")
    for k, v in sorted(allsel.items(), key=lambda x: -len(x[1])):
        print("  %-58s %d页: %s" % (k[:58], len(v), ",".join(sorted(v))[:70]))
    print()
    print("=== 各页按钮规则的 圆角/字重/描边 分布 ===")
    vals = collections.defaultdict(list)
    for p in PAGES:
        if p not in agg:
            continue
        for sel, props in agg[p].items():
            for k, v in props.items():
                vals[(k, v)].append(p)
    for (k, v), ps in sorted(vals.items(), key=lambda x: (x[0][0], x[0][1])):
        print("%-15s %-42s %2d页 %s" % (k, v[:42], len(set(ps)), ",".join(sorted(set(ps)))[:60]))

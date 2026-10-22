# -*- coding: utf-8 -*-
"""按已确认的预览标准统一 PC 站按钮细节。
严格只改 圆角 / 字重 —— 不动 height、padding、margin、display、font-size。

规格（沿用小程序，来自 _pc_site_preview.html 注释）：
    高度/圆角对应：48/14 · 44/14 · 40/12 · 36/11 · 32/10 · 28/9 · 24/7
    字重统一 --w-btn: 650
    h>=42→14 | 38~41→12 | 34~37→11 | 30~33→10 | 26~29→9 | 22~25→7
"""
import re, os, sys, io

ROOT = r"D:\workspace-java\lenscabin-platform\_design"
RULE = re.compile(rb'([^{}]+)\{([^{}]*)\}', re.S)

# 页面 -> [(选择器, 属性, 新值, 实测高度)]
PLAN = {
    'index': [
        ('.btn-primary', 48), ('.btn-outline', 48), ('.newsletter-form button', 48),
        ('.zhiyu-banner .zy-btn', 40),
        ('.product-actions .btn', 33), ('.product-tryon-btn', 31),
    ],
    'products': [
        ('.product-actions .tryon-btn', 38), ('.product-actions .add-cart-btn', 39),
        ('.product-actions .buy-now-btn', 39), ('.pagination button', 38),
        ('.filter-trigger', 37),
    ],
    'product': [
        ('.rv-helpful button', 25), ('.reviews-pager button', 32),
    ],
    'cart': [
        ('.checkout-btn', 43), ('.coupon-input button', 32), ('.cart-item .qty button', 28),
    ],
    'checkout': [
        ('.place-order-btn', 48),
    ],
    'login': [('.login-btn', 49)],
    'orders': [('.tab-btn', 39)],
    'order': [('.btn-outline', 33), ('.btn-primary', 31)],
    'member': [('.logout-btn', 50)],
    'profile': [('.save-bar .primary', 48)],
    'addresses': [('.add-btn', 35), ('.addr-card .actions button', 25)],
    'after-sale': [('.tab-btn', 23)],
    'discover': [('.cta-banner .btn', 46)],
    'shop': [('.filter-btn', 29)],
    'fission': [('.hero .cta-btn', 57), ('.share-link button', 43)],
    'fission-member': [('.tab', 42)],
    'brand-story': [('.btn-pri', 48), ('.btn-out', 48), ('.pv-btn', 49)],
    'new-launch': [('.btn-pri', 48), ('.btn-out', 48), ('.pv-btn', 49)],
}


def radius_for(h):
    if h >= 42:
        return '14px'
    if h >= 38:
        return '12px'
    if h >= 34:
        return '11px'
    if h >= 30:
        return '10px'
    if h >= 26:
        return '9px'
    if h >= 22:
        return '7px'
    raise ValueError('高度 %d 太小，不应纳入' % h)


STYLE = re.compile(rb'(<style[^>]*>)(.*?)(</style>)', re.S | re.I)


def patch_rule(css, selector, prop, newval):
    """在某段 CSS 里找选择器精确等于 selector 的规则，替换/追加属性。返回 (新css, 说明)"""
    want = selector.encode()
    hits = []
    for m in RULE.finditer(css):
        sel = re.sub(rb'\s+', b' ', m.group(1)).strip()
        # 去掉前置注释
        if b'*/' in sel:
            sel = sel.split(b'*/')[-1].strip()
        if sel == want:
            hits.append(m)
    if not hits:
        return css, 'NOT-FOUND'
    cand = [m for m in hits if re.search((prop + r'\s*:').encode(), m.group(2))]
    target = cand[0] if cand else hits[-1]
    body = target.group(2)
    if re.search((r'(?:^|;)\s*' + prop + r'\s*:\s*').encode(), body):
        nb = re.sub((r'((?:^|;)\s*' + prop + r'\s*:\s*)([^;]*)').encode(),
                    lambda mm: mm.group(1) + newval.encode(), body, count=1)
        note = 'replaced ' + re.search((prop + r'\s*:\s*([^;]*)').encode(), body).group(1).decode()
    else:
        tail = b';' if not body.rstrip().endswith(b';') else b''
        nb = body.rstrip() + tail + ('%s:%s' % (prop, newval)).encode() + b';'
        note = 'added'
    out = css[:target.start(2)] + nb + css[target.end(2):]
    return out, note


def main():
    apply = '--apply' in sys.argv
    print('MODE:', 'APPLY' if apply else 'DRY-RUN')
    total = 0
    for page, sels in PLAN.items():
        p = os.path.join(ROOT, page + '.html')
        orig = open(p, 'rb').read()
        html = orig
        logs = []
        # after-sale 先修复被注释吞掉的整段 CSS
        if page == 'after-sale' and b'*/*:before' in html:
            html = html.replace(b'*/*:before', b'*,*:before', 1)
            logs.append('  [修复] `*/*:before` -> `*,*:before`（原整段 1841B CSS 被注释吞掉）')
        for sel, h in sels:
            r = radius_for(h)
            for prop, val in (('border-radius', r), ('font-weight', '650')):
                notes = []

                def _repl(mo, prop=prop, val=val, sel=sel):
                    css, nt = patch_rule(mo.group(2), sel, prop, val)
                    notes.append(nt)
                    return mo.group(1) + css + mo.group(3)

                new_html = STYLE.sub(_repl, html)
                ok = [n for n in notes if n != 'NOT-FOUND']
                if not ok:
                    logs.append('  !! %-34s %s -> %s  规则未找到' % (sel, prop, val))
                    continue
                html = new_html
                logs.append('  %-36s %-14s -> %-5s  (%s)' % (sel, prop, val, ok[0]))
                total += 1
        # checkout 内联样式的「立即登录」按钮
        if page == 'checkout':
            old = b'padding:12px 48px;border-radius:8px;font-size:16px;cursor:pointer'
            new = b'padding:12px 48px;border-radius:14px;font-size:16px;font-weight:650;cursor:pointer'
            if old in html:
                html = html.replace(old, new, 1)
                logs.append('  [内联] 立即登录按钮 border-radius 8px->14px, font-weight 650')
                total += 1
            else:
                logs.append('  !! [内联] 立即登录按钮锚点未找到')
        print('\n### %s.html  (%d -> %d 字节)' % (page, len(orig), len(html)))
        for l in logs:
            print(l)
        if apply and html != orig:
            bak = p + '.bak-btn'
            if not os.path.exists(bak):
                open(bak, 'wb').write(orig)
            open(p, 'wb').write(html)
    print('\n共 %d 处改动  (%s)' % (total, 'APPLY' if apply else 'DRY-RUN'))


if __name__ == '__main__':
    main()

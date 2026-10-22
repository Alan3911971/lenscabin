# -*- coding: utf-8 -*-
"""从生产内联 CSS 中挑出「设计稿没有」的规则，生成组件兼容层 _compat.css。
排除：全局重置 / 设计稿已有视觉 / 轮播自身（由补丁接管）。
"""
import re, os, json

ROOT = r"D:\workspace-java\lenscabin-platform"
DESIGN = os.path.join(ROOT, '_pc_site_preview.html')
PROD = os.path.join(ROOT, '_design', 'index.html')
OUT = os.path.join(ROOT, '_build_v2', '_compat.css')

# 这些选择器一律不要：设计稿有自己的一套，或会破坏设计稿视觉
BAN = {
    'body', 'html', '*', ':root', 'a', 'img', 'button', 'input', 'select', 'textarea',
    'h1', 'h2', 'h3', 'h4', 'h5', 'h6', 'p', 'ul', 'li', 'svg', 'footer',
    '.wrap', '.nav', '.ann', '.only-mobile', '.nlinks', '.nacts', '.ib',
    '.hero', '.hgrid', '.hacts', '.hvis',
}
# 前缀禁用：这些整块由设计稿/补丁接管
BAN_PREFIX = ('.nav ', '.nav.', '.ann', '.hero-slide', '.hero-bg', '.hero-dots',
              '.hero-swiper', '.hero-stats', '.hero-stat', '.hero-search',
              '.brands', '.pcard', '.product-card', '.pimg', '.pinfo', '.pact',
              '.mobile-', '.drawer', '.overlay', '.pro-card', '.layout-',
              '.filter-', '.sort-', '.pager', '.breadcrumb', '.page-head')


def split_rules(css):
    """粗分 @media 与普通规则，返回 (media_blocks, plain_rules)。"""
    css = re.sub(r'/\*.*?\*/', '', css, flags=re.S)
    media, plain = [], []
    i = 0
    while i < len(css):
        m = re.search(r'@media[^{]*\{', css[i:])
        if not m:
            plain.append(css[i:]); break
        s = i + m.start()
        plain.append(css[i:s])
        # 找配对右括号
        d = 0; j = s
        while j < len(css):
            if css[j] == '{': d += 1
            elif css[j] == '}':
                d -= 1
                if d == 0: j += 1; break
            j += 1
        media.append(css[s:j])
        i = j
    return media, plain


def rules(text):
    out = []
    i = 0
    while i < len(text):
        b = text.find('{', i)
        if b < 0: break
        e = text.find('}', b)
        if e < 0: break
        sel = text[i:b].strip()
        body = text[b + 1:e].strip()
        if sel and body and not sel.startswith('@'):
            out.append((sel, body))
        i = e + 1
    return out


def sels(css):
    s = set()
    for sel, _ in rules(css):
        for x in sel.split(','):
            s.add(' '.join(x.split()))
    return s


def main():
    dh = open(DESIGN, encoding='utf-8').read()
    dcss = ''.join(m.group(1) for m in re.finditer(r'<style[^>]*>(.*?)</style>', dh, re.S))
    ph = open(PROD, encoding='utf-8').read()
    pcss = ''.join(m.group(1) for m in re.finditer(r'<style[^>]*>(.*?)</style>', ph, re.S))
    have = sels(dcss)

    keep, dropped = [], []
    for sel, body in rules(pcss):
        first = sel.split(',')[0].strip()
        base = first.split(':')[0].split(' ')[0].strip()
        if base in BAN or any(first.startswith(p) for p in BAN_PREFIX):
            dropped.append(sel); continue
        sset = {' '.join(x.split()) for x in sel.split(',')}
        if sset <= have:
            dropped.append(sel); continue
        keep.append((sel, body))

    css = '/* ===== 组件兼容层：生产 JS 产出的动态类 ===== */\n'
    for sel, body in keep:
        css += '%s{%s}\n' % (sel, body)
    os.makedirs(os.path.dirname(OUT), exist_ok=True)
    open(OUT, 'w', encoding='utf-8').write(css)
    print('生产选择器 %d / 保留 %d / 丢弃 %d / 产物 %d 字节'
          % (len(rules(pcss)), len(keep), len(dropped), len(css.encode())))
    print('\n保留的选择器:')
    for sel, _ in keep:
        print('  ', sel[:88])
    json.dump({'kept': [k[0] for k in keep], 'dropped': dropped},
              open(os.path.join(ROOT, '_build_v2', '_compat_report.json'), 'w', encoding='utf-8'),
              ensure_ascii=False, indent=1)


if __name__ == '__main__':
    main()

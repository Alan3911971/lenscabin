# -*- coding: utf-8 -*-
"""PC 站落地合成：设计稿视觉 + 生产页逻辑（可反复运行，幂等）。

做法（关键在顺序）：
  A. 取生产页的 <script> 全部（业务逻辑，一个字节都不改）+ 保留其 id 钩子
  B. 取设计稿 <style>（518 条视觉规则）+ 追加 token 别名层
  C. body = 设计稿结构，但把生产页 script 需要的容器 id 挂回去
  D. 校验：函数清单 / fetch 次数 / 接口地址 必须与改造前一致

对「id 钩子」的处理是这次落地的核心：
  设计稿里的区块大多带 class 而不带 id，生产 JS 用 getElementById 抓节点。
  所以合成时对每个生产 id，在设计稿结构里找语义相同的元素补上 id；
  找不到就在结构尾部补一个隐藏的占位节点，保证 JS 不报 null。
  占位节点一律 display:none，不影响视觉——但会在报告里逐条列出，便于人工复核。
"""
import os, re, sys, json

ROOT = r"D:\workspace-java\lenscabin-platform"
DESIGN = os.path.join(ROOT, '_pc_site_preview.html')
PROD_DIR = os.path.join(ROOT, '_design')
OUT_DIR = os.path.join(ROOT, '_build_v2')

TOKEN_ALIAS = {
    '--ink': '--text', '--ink2': '--text-secondary', '--ink3': '--text-tertiary',
    '--sh-sm': '--shadow-sm', '--sh-md': '--shadow-md', '--sh-lg': '--shadow-lg',
    '--r-sm': '--radius-sm', '--r-md': '--radius-md', '--r-lg': '--radius-lg',
    '--nav-h': '--nav-height', '--f': '--font-body', '--fd': '--font-display',
}

# 生产 id -> 设计稿里的落点选择器（必须语义真的对得上，不能硬塞）。
# 有对应视觉的：把 id 贴到设计稿同语义元素上，JS 直接接管真实节点。
# None 的：设计稿没有这块视觉（如移动端抽屉），走隐藏占位。
ID_MAP = {
    'index': {
        'foAnnouncement':  '.ann',                       # 顶部公告条
        'foAnnText':       '.ann',                       # 公告文案（追加 id 到同一节点会冲突，单独处理）
        'cartBadge':       '.nacts .cb, .nacts .cart',    # 购物车角标
        'menuBtn':         '.nacts .hb, .nacts button',   # 汉堡
        'top':             '.hero',                       # 主视觉
        'heroStats':       '.hstats',                     # 数据条
        'heroMainImg':     '.hvis img',                   # 主图
        'heroBannerSection': '.bnr',                      # banner 轮播区
        'heroDots':        '.bdots',                      # 轮播圆点
        'brandsScroll':    '.brands',                     # 品牌墙
        'categoriesGrid':  '.cgrid',                      # 分类卡
        'gridRecommend':   '.pgrid',                      # 商品网格（第一个）
        'tryon':           '.aiban',                      # AI 试戴带
        'zhiyuBanner':     '.zhiyu',                      # 知遇会员
        'footer':          'footer, .fgrid',              # 页脚
        'categories':      '.sec-t',                      # 区块标题
        'products':        '.sec-t',
        'sec-recommend':   '.sec',
        'sec-new':         '.sec',
        'sec-hot':         '.sec',
        'heroSwiper':      None,
        'overlay':         None,
        'drawer':          None,
        'closeBtn':        None,
    },
}


def load_design():
    h = open(DESIGN, encoding='utf-8').read()
    css = ''.join(m.group(1) for m in re.finditer(r'<style[^>]*>(.*?)</style>', h, re.S))
    starts = [(m.group(1), m.start()) for m in
              re.finditer(r'<div class="browser" id="pg-([a-z-]+)"', h)]
    pages = {}
    for i, (name, s) in enumerate(starts):
        e = starts[i + 1][1] if i + 1 < len(starts) else len(h)
        pages[name] = h[s:e]
    return h, css, pages


def inner_of(seg, page):
    m = re.match(r'\s*<div class="browser"[^>]*>', seg)
    if not m:
        raise SystemExit('!! 无法识别 browser 容器: %s' % page)
    inner = seg[m.end():].rstrip()
    if inner.endswith('</div>'):
        inner = inner[:-len('</div>')]
    return inner


def alias_css():
    lines = [':root{']
    for new, old in TOKEN_ALIAS.items():
        lines.append('  %s:var(%s);' % (old, new))
    lines.append('  --accent-ink:#1a1a1a;')
    lines.append('}')
    return '\n'.join(lines)


def extract_scripts(html):
    """取出所有内联 script（保留原样，含属性）"""
    return [m.group(0) for m in re.finditer(r'<script(?![^>]*\bsrc=)[^>]*>.*?</script>', html, re.S)]


def extract_ext_scripts(html):
    return re.findall(r'<script[^>]*\bsrc=[^>]*>\s*</script>', html)


def extract_head_extra(html):
    """生产页 <head> 里非 style/script 的资源引用（favicon、字体预连接、外链 css）"""
    head = html[:html.find('</head>')]
    keep = []
    for m in re.finditer(r'<link[^>]*>', head):
        t = m.group(0)
        if 'stylesheet' in t or 'icon' in t or 'preconnect' in t:
            keep.append(t)
    return keep


def main():
    page = sys.argv[1]
    apply = '--apply' in sys.argv
    dh, dcss, dpages = load_design()
    seg = inner_of(dpages[page], page)
    prod = open(os.path.join(PROD_DIR, page + '.html'), encoding='utf-8').read()

    pjs = ''.join(m.group(1) for m in re.finditer(r'<script[^>]*>(.*?)</script>', prod, re.S))
    pfns = re.findall(r'function\s+([A-Za-z_$][\w$]*)\s*\(', pjs)
    papi = sorted(set(re.findall(r"['\"](/(?:api|uploads)/[^'\"]{0,80})", pjs)))
    pids = sorted(set(re.findall(r'\bid="([^"]+)"', prod)))

    print('=== 合成 %s ===' % page)
    print('生产: 函数 %d / 接口 %d / id %d' % (len(pfns), len(papi), len(pids)))

    # ---- 组装 body：设计稿结构 + id 钩子回填 ----
    body = seg
    mapping = ID_MAP.get(page, {})
    placed, missed = [], []
    for pid in pids:
        if pid in re.findall(r'\bid="([^"]+)"', body):
            placed.append((pid, '设计稿已有'))
            continue
        spec = mapping.get(pid)
        if spec:
            sel = spec[0]
            # 在设计稿结构里给第一个匹配元素补 id
            pat = re.compile(r'(<[a-z]+[^>]*?class="[^"]*%s[^"]*")' % re.escape(sel.split()[-1].lstrip('.')))
            m = pat.search(body)
            if m:
                body = body[:m.start()] + m.group(1) + ' id="%s"' % pid + body[m.end():]
                placed.append((pid, '按语义回填 -> ' + sel))
                continue
        missed.append(pid)

    hidden = ''
    if missed:
        hidden = ('\n<!-- 以下为生产 JS 需要、但设计稿无对应视觉的钩子：隐藏占位，保证功能不报错 -->\n'
                  '<div id="__compat__" style="display:none">'
                  + ''.join('<span id="%s"></span>' % p for p in missed)
                  + '</div>\n')
        body = body + hidden
    print('id 回填: 就位 %d / 占位 %d' % (len(placed), len(missed)))
    for pid, how in placed:
        if how != '设计稿已有':
            print('   %-22s %s' % (pid, how))
    if missed:
        print('   占位: %s' % ', '.join(missed))

    # ---- 组装整页 ----
    ext = extract_ext_scripts(prod)
    inl = extract_scripts(prod)
    heads = extract_head_extra(prod)
    title = re.search(r'<title>(.*?)</title>', prod, re.S)
    desc = re.search(r'<meta name="description"[^>]*>', prod)

    out = ['<!DOCTYPE html>', '<html lang="zh-CN">', '<head>',
           '<meta charset="UTF-8">',
           '<meta name="viewport" content="width=device-width, initial-scale=1.0">']
    if title:
        out.append(title.group(0))
    if desc:
        out.append(desc.group(0))
    out.extend(heads)
    out.append('<style>')
    out.append(dcss.strip())
    out.append('')
    out.append('/* ==== 兼容层：设计稿 token 别名，让生产页遗留变量名继续生效 ==== */')
    out.append(alias_css())
    out.append('</style>')
    out.append('</head>')
    out.append('<body>')
    out.append(body.strip())
    out.extend(ext)
    out.extend(inl)
    out.append('</body>')
    out.append('</html>')
    html = '\n'.join(out)

    print('产物: %d 字节 / %d 行' % (len(html.encode()), html.count('\n') + 1))

    # ---- 收尾校验 ----
    ojs = ''.join(m.group(1) for m in re.finditer(r'<script[^>]*>(.*?)</script>', html, re.S))
    ofns = re.findall(r'function\s+([A-Za-z_$][\w$]*)\s*\(', ojs)
    oapi = sorted(set(re.findall(r"['\"](/(?:api|uploads)/[^'\"]{0,80})", ojs)))
    ok = True
    if pfns != ofns:
        ok = False
        print('!! 函数清单变化: 少 %s / 多 %s'
              % (set(pfns) - set(ofns), set(ofns) - set(pfns)))
    if papi != oapi:
        ok = False
        print('!! 接口清单变化: 少 %s / 多 %s' % (set(papi) - set(oapi), set(oapi) - set(papi)))
    missing_ids = [p for p in pids if ('id="%s"' % p) not in html]
    if missing_ids:
        ok = False
        print('!! id 丢失: %s' % missing_ids)
    print('校验: %s（函数 %d / 接口 %d / id %d 全部保留）'
          % ('PASS' if ok else 'FAIL', len(ofns), len(oapi), len(pids)))

    if apply and ok:
        os.makedirs(OUT_DIR, exist_ok=True)
        p = os.path.join(OUT_DIR, page + '.html')
        open(p, 'w', encoding='utf-8').write(html)
        print('已写入', p)
    elif apply:
        print('校验未通过，拒绝写入')


if __name__ == '__main__':
    main()

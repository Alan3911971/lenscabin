# -*- coding: utf-8 -*-
"""首页完整版落地（方案 C）。一次跑完：骨架换新 + 逻辑接管 + 商品卡换新样式。

★ 设计要点
  设计稿 `.bnr` 是「单图 + 文案」的静态壳，生产 renderHero 产的是「多 slide 轮播」。
  这里让 renderHero 继续产出多 slide，但套进 .bnr 的视觉（.ov 遮罩 + .bdots 圆点），
  并把 goSlide 的圆点选择器从 `#heroDots button` 改成 `.bdots i`，与设计稿一致。

★ 契约（少一条即失败）
  · 23 个函数名
  · /api/v1 接口地址 3 处
  · data-id / data-name / data-price / data-image（data-price 仍为「分」）
  · .btn-add-cart / .btn-buy-now 事件锚点
  · 27 个 getElementById id 落到真实可见节点
"""
import os, re, sys

ROOT = r"D:\workspace-java\lenscabin-platform"
DESIGN = os.path.join(ROOT, '_pc_site_preview.html')
PROD = os.path.join(ROOT, '_design', 'index.html')
OUT = os.path.join(ROOT, '_build_v2', 'index.html')

ALIAS = {
    '--ink': '--text', '--ink2': '--text-secondary', '--ink3': '--text-tertiary',
    '--sh-sm': '--shadow-sm', '--sh-md': '--shadow-md', '--sh-lg': '--shadow-lg',
    '--r-sm': '--radius-sm', '--r-md': '--radius-md', '--r-lg': '--radius-lg',
    '--nav-h': '--nav-height', '--f': '--font-body', '--fd': '--font-display',
}

# ── 骨架：生产 id 精确挂到设计稿节点 ─────────────────────────────
ID_ATTACH = [
    ('<div class="ann">', '<div class="ann" id="foAnnouncement"><span id="foAnnText">'),
    ('<a href="#">立即选购 ›</a></div>', '<a href="#">立即选购 ›</a></span></div>'),
    ('<a class="ib" data-go="cart" title="购物车">',
     '<a class="ib" data-go="cart" title="购物车" href="/cart.html">'),
    ('<span class="badge">2</span>', '<span class="badge" id="cartBadge">0</span>'),
    ('<div class="nacts">',
     '<div class="nacts"><button class="ib only-mobile" id="menuBtn" aria-label="菜单">☰</button>'),
    ('<section class="hero"><div class="wrap"><div class="hgrid">',
     '<section class="hero" id="top"><div class="wrap"><div class="hgrid">'),
    # ★ 与生产一致：统计条默认隐藏，接口返回真实数据才由 fillHeroStats 置为 flex
    #   （接口目前不返回 stats 字段，绝不能露出三行空占位，更不能沿用设计稿的 12,000+ 假数字）
    ('<div class="hstats">', '<div class="hstats" id="heroStats" style="display:none">'),
    ('<div><h3>12,000+</h3><p>累计订单</p></div>',
     '<div><h3 data-stat="orders">&mdash;</h3><p>累计订单</p></div>'),
    ('<div><h3>8,600+</h3><p>注册会员</p></div>',
     '<div><h3 data-stat="members">&mdash;</h3><p>注册会员</p></div>'),
    ('<div><h3>11</h3><p>在售镜框</p></div>',
     '<div><h3 data-stat="products">&mdash;</h3><p>在售镜框</p></div>'),
    ('<div class="hvis"><img src="https://lenscabin.com/uploads/round_229.jpg" alt="LensCabin 精选眼镜">',
     '<div class="hvis"><img id="heroMainImg" src="https://lenscabin.com/uploads/round_229.jpg" alt="LensCabin 精选眼镜">'),
    ('<div class="bnr">', '<div class="bnr" id="heroBannerSection">'),
    # 轮播：设计稿单图+文案 -> 变成 renderHero 的挂载点
    ('<div class="brands" style="margin-top:34px">',
     '<div class="brands brands-scroll" id="brandsScroll" style="margin-top:34px">'),
    ('<div class="cgrid">', '<div class="cgrid" id="categoriesGrid">'),
    ('<div class="sec-t">按风格选购</div>', '<div class="sec-t" id="categories">按风格选购</div>'),
    ('<div class="sec-t">🔥 精品</div>', '<div class="sec-t" id="products">🔥 精品</div>'),
    ('<div class="aiban">', '<div class="aiban" id="tryon">'),
    ('<div class="zhiyu">', '<div class="zhiyu" id="zhiyuBanner">'),
]

# 把设计稿的 .bnr 内容（单图+静态文案）整体换成 renderHero 的容器
BNR_OLD_START = '<div class="bnr" id="heroBannerSection">'
BNR_NEW = '''<div class="bnr" id="heroBannerSection">
  <div class="hero-swiper-wrap" id="heroSwiper"><div class="hero-slide active">
    <img class="hero-bg" src="https://lenscabin.com/uploads/banners/banner1.jpg" alt="">
    <div class="ov">
      <div class="sub">OCEAN &amp; FRAMES</div>
      <h2>大海与眼镜</h2>
      <p>夏日海边，时尚随行，防晒护眼两不误</p>
      <div class="ba"><a class="btn btn-w btn-s" href="/products.html">开始选镜 →</a></div>
    </div>
  </div></div>
  <div class="bdots" id="heroDots"></div>
</div>'''


def design_index():
    h = open(DESIGN, encoding='utf-8').read()
    starts = [(m.group(1), m.start()) for m in
              re.finditer(r'<div class="browser" id="pg-([a-z-]+)"', h)]
    for i, (n, s) in enumerate(starts):
        if n == 'index':
            seg = h[s:starts[i + 1][1]]
            break
    m = re.match(r'\s*<div class="browser"[^>]*>', seg)
    inner = seg[m.end():].rstrip()
    if inner.endswith('</div>'):
        inner = inner[:-6]
    css = ''.join(x.group(1) for x in re.finditer(r'<style[^>]*>(.*?)</style>', h, re.S))
    return inner, css


def cut_bnr(html):
    """把设计稿 .bnr 整块（含原本静态的 bimg/ov/bdots/bstrip）替换成 BNR_NEW。"""
    i = html.find(BNR_OLD_START)
    if i < 0:
        return html, False
    # 从 .bnr 开始做 div 配对，找到它的闭合
    depth = 0
    j = i
    n = len(html)
    while j < n:
        if html.startswith('<div', j):
            depth += 1
            j = html.find('>', j) + 1
            continue
        if html.startswith('</div>', j):
            depth -= 1
            j += 6
            if depth == 0:
                break
            continue
        j += 1
    return html[:i] + BNR_NEW + html[j:], True


CARD_OLD = """'<div class="product-card">' +
      '<a href="/product.html?id=' + p.id + '" class="product-image-link">' +
        '<div class="product-image"><img src="' + esc(img) + '" alt="' + esc(p.name) + '" loading="lazy">' + tag + '</div>' +
      '</a>' +
      '<div class="product-info">' +
        '<div class="product-brand">' + esc(brand) + '</div>' +
        '<div class="product-name">' + esc(p.name) + '</div>' +
        '<div class="product-price"><span class="current">¥' + money(price) + '</span>' + origHtml + '</div>' +
        '<a href="/tryon.html?v=20260907" class="product-tryon-btn">✨ AI 试戴</a>' +
        '<div class="product-actions">' +
          '<button class="btn btn-add-cart" data-id="' + p.id + '" data-name="' + esc(p.name) + '" data-price="' + priceInCent + '" data-image="' + esc(img) + '">🛒 加入购物车</button>' +
          '<button class="btn btn-buy-now" data-id="' + p.id + '">⚡ 立即购买</button>' +
        '</div>' +
      '</div></div>'"""

CARD_NEW = """'<div class="pcard">' +
      '<a href="/product.html?id=' + p.id + '" class="pimg">' +
        '<img src="' + esc(img) + '" alt="' + esc(p.name) + '" loading="lazy">' + tag + '</a>' +
      '<div class="pinfo">' +
        '<div class="pbrand">' + esc(brand) + '</div>' +
        '<div class="pname">' + esc(p.name) + '</div>' +
        metaHtml +
        colorsHtml +
        '<div class="pprice"><span class="cur">¥' + money(price) + '</span>' + origHtml + '</div>' +
        '<div class="pact">' +
          '<a href="/tryon.html?v=20260907" class="ai">✨ AI 试戴</a>' +
          '<div class="pactrow">' +
            '<button class="btn btn-add-cart buy" data-id="' + p.id + '" data-name="' + esc(p.name) + '" data-price="' + priceInCent + '" data-image="' + esc(img) + '">加入购物车</button>' +
            '<button class="btn btn-buy-now" data-id="' + p.id + '">立即购买</button>' +
          '</div>' +
        '</div>' +
      '</div></div>'"""

# ── 分类卡：生产 .category-card -> 设计稿 .ccard ──
CAT_OLD = """      return '<div class="category-card" data-cat="' + esc(key) + '">' +
        (img ? '<img src="' + esc(img) + '" alt="' + esc(c.name) + '" loading="lazy">' : '') +
        '<div class="category-overlay"></div>' +
        '<span class="category-label">' + esc(c.name) + '</span>' +
        '<span class="category-count">' + n + ' 款</span>' +
        '</div>';"""
CAT_NEW = """      return '<div class="ccard" data-cat="' + esc(key) + '">' +
        (img ? '<img src="' + esc(img) + '" alt="' + esc(c.name) + '" loading="lazy">' : '') +
        '<div class="cov"></div>' +
        '<div class="clab">' + esc(c.name) + '</div>' +
        '<div class="ccnt">' + n + ' 款</div>' +
        '</div>';"""
CAT_BIND_OLD = "el.querySelectorAll('.category-card').forEach"
CAT_BIND_NEW = "el.querySelectorAll('.ccard').forEach"

# ── 评价卡：生产 .review-card -> 设计稿 .rcard/.rstar/.rtxt/.rwho ──
REV_OLD = """    var grid = document.querySelector('.reviews-grid');
    if (!grid) return;
    grid.innerHTML = reviews.map(function (r) {
      var av = r.avatar
        ? '<img src="' + esc(absImg(r.avatar)) + '" alt="' + esc(r.name) + '" style="width:40px;height:40px;border-radius:50%;object-fit:cover">'
        : '<span style="width:40px;height:40px;border-radius:50%;background:#f0ede8;display:flex;align-items:center;justify-content:center;font-weight:600">' + esc(r.initial || (r.name || '?').charAt(0)) + '</span>';
      return '<div class="review-card"><div class="review-stars">★★★★★</div>' +
        '<div class="review-text">"' + esc(r.text || '') + '"</div>' +
        '<div style="display:flex;align-items:center;gap:10px">' + av +
        '<div><div style="font-weight:600;font-size:14px">' + esc(r.name || '') + '</div>' +
        '<div style="font-size:12px;color:var(--text-tertiary)">' + esc(r.product || '') + '</div></div></div></div>';
    }).join('');"""
REV_NEW = """    var grid = document.querySelector('.reviews-grid, .rgrid');
    if (!grid) return;
    grid.innerHTML = reviews.map(function (r) {
      var av = r.avatar
        ? '<div class="rav" style="padding:0;overflow:hidden"><img src="' + esc(absImg(r.avatar)) + '" alt="' + esc(r.name) + '" style="width:100%;height:100%;object-fit:cover;border-radius:50%"></div>'
        : '<div class="rav">' + esc(r.initial || (r.name || '?').charAt(0)) + '</div>';
      return '<div class="rcard"><div class="rstar">★★★★★</div>' +
        '<div class="rtxt">' + esc(r.text || '') + '</div>' +
        '<div class="rwho">' + av +
        '<div><div class="rname">' + esc(r.name || '') + '</div>' +
        '<div class="rmeta">' + esc(r.product || '') + '</div></div></div></div>';
    }).join('');"""

# ── Hero：生产 .hero-overlay/.hero-content -> 设计稿 .ov/.sub/h2/p/.ba ──
HERO_OLD = """      return '<div class="hero-slide' + (i === 0 ? ' active' : '') + '">' +
        (img ? '<img class="hero-bg" src="' + esc(img) + '" alt="' + title + '"' + (i === 0 ? ' loading="eager"' : ' loading="lazy"') + '>' : '') +
        '<div class="hero-overlay"></div>' +
        '<div class="hero-content">' +
          '<h1>' + title + '</h1>' +
          '<p class="hero-desc">' + esc(b.desc || '') + '</p>' +
          '<div class="hero-actions">' +
            '<a href="/products.html" class="btn-primary">开始选镜</a>' +
            '<a href="/tryon.html?v=20260907" class="btn-outline">AI 试戴体验</a>' +
          '</div>' +
        '</div></div>';"""
HERO_NEW = """      return '<div class="hero-slide' + (i === 0 ? ' active' : '') + '">' +
        (img ? '<img class="hero-bg" src="' + esc(img) + '" alt="' + title + '"' + (i === 0 ? ' loading="eager"' : ' loading="lazy"') + '>' : '') +
        '<div class="ov">' +
          '<div class="sub">LENSCABIN</div>' +
          '<h2>' + title + '</h2>' +
          '<p>' + esc(b.desc || '') + '</p>' +
          '<div class="ba"><a class="btn btn-w btn-s" href="/products.html">开始选镜 →</a>' +
            '<a class="btn btn-o btn-s" href="/tryon.html?v=20260907">AI 试戴体验</a></div>' +
        '</div></div>';"""

# ── 品牌墙：生产复制两份做无缝滚动，但设计稿 .brands 是静态 space-between，会看出重复 ──
BRANDS_OLD = "    el.innerHTML = html + html;"
BRANDS_NEW = "    el.innerHTML = html;"
# ★ 生产页有两处圆点状态绑定，写法不同，必须两处都换：
#   ① renderHero 内  dots.querySelectorAll('button')          ← 绑点击
#   ② goSlide   内  document.querySelectorAll('#heroDots button') ← 切 active
DOTS_OLD = "document.querySelectorAll('#heroDots button')"
DOTS_NEW = "document.querySelectorAll('#heroDots i')"
DOTS_BIND_OLD = "dots.querySelectorAll('button').forEach"
DOTS_BIND_NEW = "dots.querySelectorAll('i').forEach"
# ★ 圆点 active 状态的类名：渲染用 'on'，goSlide 里 toggle 的是 'active'，必须统一成 'on'
DOTS_CLS_OLD = "el.classList.toggle('active', k === i);\n    });\n  }"
DOTS_CLS_NEW = "el.classList.toggle('on', k === i);\n    });\n  }"
DOTS_RENDER_OLD = """        return '<button type="button" class="' + (i === 0 ? 'active' : '') + '" data-i="' + i + '" aria-label="第' + (i + 1) + '张"></button>';"""
DOTS_RENDER_NEW = """        return '<i class="' + (i === 0 ? 'on' : '') + '" data-i="' + i + '"></i>';"""


def main():
    apply = '--apply' in sys.argv
    inner, dcss = design_index()
    prod = open(PROD, encoding='utf-8').read()
    pjs = ''.join(m.group(1) for m in re.finditer(r'<script[^>]*>(.*?)</script>', prod, re.S))
    pfns = re.findall(r'function\s+([A-Za-z_$][\w$]*)\s*\(', pjs)

    def apis(text):
        """全页扫描 /api/v1 路径。拼接口径：`var API='/api/v1'` + '/store/decoration'
        这种写法抓不到整串，所以额外收集 API 变量定义，作为存在性校验的一条。"""
        s = set(re.findall(r"/api/v1/[A-Za-z0-9/_\-]+", text))
        if re.search(r"API\s*=\s*['\"]/api/v1['\"]", text):
            s.add('API=/api/v1')
        return sorted(s)

    papis = apis(prod)

    body = inner
    for old, new in ID_ATTACH:
        if old in body:
            body = body.replace(old, new, 1)
        else:
            print('  MISS id 锚点:', old[:52])

    body, okbnr = cut_bnr(body)
    print('轮播壳替换:', 'OK' if okbnr else 'MISS（.bnr 未找到）')

    # 三个 pgrid 依次给 id
    k = [0]
    ids = ['gridRecommend', 'gridNew', 'gridHot']
    def pg(m):
        i = k[0]; k[0] += 1
        return '<div class="pgrid"%s>' % (' id="%s"' % ids[i] if i < len(ids) else '')
    body = re.sub(r'<div class="pgrid">', pg, body)
    print('商品网格 id: %d 个' % k[0])

    # 三个商品 section 给 id
    sid = ['sec-recommend', 'sec-new', 'sec-hot']
    parts = body.split('<section class="sec"')
    out = [parts[0]]; j = 0
    for seg in parts[1:]:
        if 'class="pgrid"' in seg and j < len(sid):
            out.append('<section class="sec" id="%s"' % sid[j] + seg[len('<section class="sec"'):])
            j += 1
        else:
            out.append('<section class="sec"' + seg)
    body = ''.join(out)
    print('商品区块 id: %d 个' % j)

    if 'id="footer"' not in body:
        body = re.sub(r'<footer([^>]*)>', r'<footer\1 id="footer">', body, count=1)
        print('footer id: 已注入')

    # 抽屉（设计稿没有移动端抽屉）
    drawer_html = '''
<div class="mobile-overlay" id="overlay"></div>
<div class="mobile-drawer" id="drawer">
  <div class="mobile-drawer-header"><span>菜单</span><button id="closeBtn" aria-label="关闭">✕</button></div>
  <div class="nav-links" style="display:flex;flex-direction:column;gap:18px;padding:24px">
    <a href="/index.html">首页</a><a href="/products.html">全部商品</a>
    <a href="/tryon.html">AI 试戴</a><a href="/discover.html">发现</a>
    <a href="/member.html">会员</a>
  </div>
</div>'''
    body += drawer_html

    # ── JS 改造（只改 block 1 内部，绝不能整体重塞，否则 drawer 函数会重复）──
    ext = re.findall(r'<script[^>]*\bsrc=[^>]*>\s*</script>', prod)
    inl = re.findall(r'<script(?![^>]*\bsrc=)[^>]*>.*?</script>', prod, re.S)
    changed = []
    new_inl = []
    hit_card = False
    for blk in inl:
        if 'function productCard' not in blk:
            new_inl.append(blk)
            continue
        hit_card = True
        open_tag = blk[:blk.find('>') + 1]
        js = blk[len(open_tag):]
        if js.rstrip().endswith('</script>'):
            js = js.rstrip()[:-len('</script>')]
        if CARD_OLD in js:
            js = js.replace(CARD_OLD, CARD_NEW, 1); changed.append('商品卡模板')
        else:
            print('!! 商品卡模板未命中')
        # ★ 三个渲染函数改成设计稿结构，避免"生产类名 + 设计稿 CSS"两边不认
        for tag, o, n in [('分类卡', CAT_OLD, CAT_NEW), ('评价卡', REV_OLD, REV_NEW),
                          ('Hero', HERO_OLD, HERO_NEW)]:
            if o in js:
                js = js.replace(o, n, 1); changed.append(tag)
            else:
                print('!! %s 结构未命中' % tag)
        if CAT_BIND_OLD in js:
            js = js.replace(CAT_BIND_OLD, CAT_BIND_NEW, 1); changed.append('分类卡绑定')
        else:
            print('!! 分类卡绑定未命中')
        if BRANDS_OLD in js:
            js = js.replace(BRANDS_OLD, BRANDS_NEW, 1); changed.append('品牌墙去重')
        else:
            print('!! 品牌墙复制未命中')
        if DOTS_RENDER_OLD in js:
            js = js.replace(DOTS_RENDER_OLD, DOTS_RENDER_NEW, 1); changed.append('圆点渲染')
        else:
            print('!! 圆点渲染未命中')
        if js.count(DOTS_OLD) == 1:
            js = js.replace(DOTS_OLD, DOTS_NEW); changed.append('圆点选择器')
        else:
            print('!! 圆点选择器出现 %d 次（预期 1）' % js.count(DOTS_OLD))
        if js.count(DOTS_BIND_OLD) == 1:
            js = js.replace(DOTS_BIND_OLD, DOTS_BIND_NEW); changed.append('圆点点击绑定')
        else:
            print('!! 圆点点击绑定出现 %d 次（预期 1）' % js.count(DOTS_BIND_OLD))
        if js.count(DOTS_CLS_OLD) == 1:
            js = js.replace(DOTS_CLS_OLD, DOTS_CLS_NEW); changed.append('圆点类名统一')
        else:
            print('!! 圆点类名段出现 %d 次（预期 1）' % js.count(DOTS_CLS_OLD))
        new_inl.append(open_tag + js + '</script>')
    inl = new_inl
    if not hit_card:
        print('!! 未找到含 productCard 的 script 块')
    print('JS 改造:', ' / '.join(changed) if changed else '无')

    # ── 组装 ──
    heads = re.findall(r'<link[^>]*(?:stylesheet|icon|preconnect)[^>]*>', prod)
    title = re.search(r'<title>.*?</title>', prod, re.S).group(0)
    desc = re.search(r'<meta name="description"[^>]*>', prod)

    o = ['<!DOCTYPE html>', '<html lang="zh-CN">', '<head>',
         '<meta charset="UTF-8">',
         '<meta name="viewport" content="width=device-width, initial-scale=1.0">',
         title]
    if desc:
        o.append(desc.group(0))
    o.extend(heads)
    o.append('<style>')
    o.append(dcss.strip())
    o.append('')
    o.append('/* ===== token 兼容层：设计稿变量名 -> 生产遗留变量名 ===== */')
    o.append(':root{' + ''.join('%s:var(%s);' % (v, k) for k, v in ALIAS.items()) + '}')
    o.append('/* ===== 首页专用补丁 ===== */')
    o.append('''
/* 移动端汉堡：桌面隐藏 */
.only-mobile{display:none!important}
/* ★ 设计稿是纯桌面稿（0 条 @media），移动端需补齐：隐藏桌面链接、收紧导航间距 */
@media(max-width:900px){
  .only-mobile{display:inline-flex!important}
  .nlinks{display:none!important}
  .nav .wrap{gap:12px}
  .hero .hgrid{grid-template-columns:1fr}
  /* ★ 设计稿 h1 是固定 56px（不是 clamp），375 宽下会两行占 175px，必须收小 */
  .hero h1{font-size:34px!important;line-height:1.2;letter-spacing:-.3px}
  .hero .hdesc{font-size:14px;line-height:1.75}
  .hvis{margin-top:26px}
  .hvis img{width:100%;height:auto;border-radius:var(--r-md)}
  /* ★ 桌面 72px 的区块留白在手机上太空 */
  .sec{padding:44px 0}
  .cgrid{grid-template-columns:repeat(2,1fr)!important}
  .pgrid{grid-template-columns:repeat(2,1fr)!important}
  .fgrid3{grid-template-columns:1fr!important}
  .rgrid{grid-template-columns:1fr!important}
  /* ★ footer 四栏 grid 不折列会把整页撑宽 100px+ */
  .fgrid{grid-template-columns:1fr!important;gap:28px}
  .brands-scroll{overflow:hidden}
  .brands{gap:14px}
  .brands span{font-size:13px}
  .bnr{aspect-ratio:4/3!important}
  .hero-slide .ov{padding:24px 20px}
  .aiban{flex-direction:column}
  .ann span{font-size:11.5px}
}
/* ★ 生产商品卡有一个 <button hidden> 占位，被 .btn{display:inline-flex} 覆盖会重新占位 */
[hidden]{display:none!important}
/* ★ 无 GPU 环境（服务器内 Chromium）下 backdrop-filter 会在 sticky 导航上留下白色合成伪影，
   提升为独立合成层可消除，视觉与设计稿毛玻璃一致 */
.nav{transform:translateZ(0)}
/* 轮播：生产 JS 产多张 .hero-slide，套进设计稿 .bnr 视觉 */
.bnr{position:relative;border-radius:var(--r-lg);overflow:hidden;aspect-ratio:21/8;background:#1c1a17;margin-top:34px}
.hero-swiper-wrap{position:absolute;inset:0}
/* ★ 靠 display 切换（生产 gotoSlide 只改 class，不改 opacity），transition 补淡入 */
.hero-slide{position:absolute;inset:0;display:none}
.hero-slide.active{display:block;animation:heroFade .55s ease both}
@keyframes heroFade{from{opacity:0}to{opacity:1}}
.hero-slide .hero-bg{width:100%;height:100%;object-fit:cover;opacity:.82;display:block}
.hero-slide .ov{position:absolute;inset:0;display:flex;flex-direction:column;justify-content:flex-end;
  padding:44px 48px;background:linear-gradient(to top,rgba(0,0,0,.62),rgba(0,0,0,.05) 62%)}
/* ★ 设计稿缺陷：.btn 未定义 border，.btn-o 只写 border-color 等于没边框 → 补实体描边 */
.btn-o{border:1px solid var(--ink)}
.bnr .ov .btn-o{border-color:rgba(255,255,255,.62);color:#fff}
.bnr .ov .btn-o:hover{background:#fff;color:var(--ink);border-color:#fff}
.bnr .bdots i{width:7px;height:7px;border-radius:50%;background:rgba(255,255,255,.45);display:block;cursor:pointer;transition:.3s}
.bnr .bdots i.on{background:#fff;width:20px;border-radius:4px}
/* 商品卡：设计稿 pcard 结构 + 生产事件按钮共用 */
.pcard .pimg{display:block;position:relative;aspect-ratio:3/2;background:#fff;overflow:hidden}
/* ★ 电商白底产品图必须 contain：cover 会把镜框裁掉一半（镜腿超出画幅）
   ★ background 必须覆盖：设计稿有全局 img{background:#f0ede8}，会在 padding 区露米灰边
   ★ 2026-10-22：比例与留白三段演进。①设计稿原值 7/4+cover（cover 裁镜腿）；
     ②方案C落地改 1:1+contain（不裁但窗口偏高，用户反馈"商品图窗口偏高"）；
     ③7/4+contain（不裁但偏扁太满，用户给参考图要 3:2+松弛留白）；
     ④最终 3/2+padding32+contain：贴合用户参考图（3:2 窗口、图居中留白约60%、
     镜腿完整不裁）。padding 32px 是关键——撑出参考图的松弛呼吸感，首页商品卡
     经 Playwright 注入多比例对比+JS 实测确认（pimg 330×220 ratio1.5、img padding32、
     object-fit contain 全部生效）。勿改回 1:1 或 7/4，勿减 padding。 */
.pcard .pimg img{width:100%;height:100%;object-fit:contain;background:#fff;padding:32px;box-sizing:border-box;transition:transform .5s}
.pcard:hover .pimg img{transform:scale(1.04)}
.pcard .pinfo{padding:16px 18px 18px}
.pcard .pbrand{font-size:10.5px;letter-spacing:1.6px;color:var(--ink3);text-transform:uppercase;margin-bottom:6px}
.pcard .pname{font-size:14.5px;font-weight:600;line-height:1.4;margin-bottom:8px;min-height:40px;
  display:-webkit-box;-webkit-line-clamp:2;-webkit-box-orient:vertical;overflow:hidden}
/* 2026-10-22 材质/颜色行：metaHtml 由 productCard() 内按接口 material / color 拼出，
   任一为空则省略该项、两者皆空不渲染整行（接口 12 个商品里约 8 个 color 为空）。
   接口字段是 material / color，不是 DB 列名 frame_material / frame_color。 */
.pcard .pmeta{font-size:11.5px;color:var(--ink3);margin:0 0 8px;letter-spacing:.3px}
/* ★ 2026-10-22：颜色选择（对齐小程序 detail 页固定 4 色板）
   色点 20px 圆 + 2px 灰边，选中改黑边；小程序是 72rpx 外圈 / 48rpx 内点，PC 卡片内等比缩小。
   colorsHtml / PICK_COLORS 定义在 renderProducts 内（生产 index.html），色值固定：
   #1a1a1a 黑色 / #8b7355 棕色 / #c0c0c0 银色 / #d4a574 金色，默认选中第 1 个。
   ★ .pmeta 只显示材质、不再拼 color —— 否则商品真实颜色（如"粉白"）与色板默认选中
     （黑色）会给出互相矛盾的两个答案。 */
.pcard .pcolors{display:flex;gap:9px;align-items:center;margin:0 0 10px}
.pcard .pcolors .cdot{width:20px;height:20px;border-radius:50%;border:2px solid #e5e5e5;
  box-sizing:border-box;cursor:pointer;display:inline-block;transition:border-color .15s,transform .15s;flex:0 0 auto}
.pcard .pcolors .cdot:hover{transform:scale(1.08)}
.pcard .pcolors .cdot.on{border-color:#1a1a1a}
.pcard .pcolors .cname{font-size:11px;color:var(--ink3);margin-left:2px;letter-spacing:.3px}
.pcard .pprice{display:flex;align-items:baseline;gap:8px;margin-bottom:12px}
.pcard .pprice .cur{font-size:17px;font-weight:700;font-family:var(--fd)}
.pcard .pprice .original{font-size:12px;color:var(--ink3);text-decoration:line-through}
/* ★ 2026-10-22：按钮布局按用户参考图重排为两行
   第一行 AI 试戴（黑填充 --ink，占满整行）；第二行 加入购物车（白底描边）+ 立即购买
   （红填充 --accent #b3322a）等宽并排。btn-buy-now 原本带 hidden（方案C 时隐藏），
   现放开显示——生产 JS 第1183行已有 closest('.btn-buy-now') 事件绑定，可直接使用。 */
.pcard .pact{display:flex;flex-direction:column;gap:8px}
.pcard .pact .ai{display:block;width:100%;background:var(--ink);color:#fff;border:none;border-radius:var(--r-btn-xs);
  font-size:12.5px;font-weight:650;padding:8px 0;text-align:center;white-space:nowrap;transition:.2s}
.pcard .pact .ai:hover{background:#333;color:#fff}
.pcard .pact .pactrow{display:flex;gap:8px}
.pcard .pact .pactrow .buy{flex:1;background:#fff;color:var(--ink);border:1px solid var(--line);border-radius:var(--r-btn-xs);
  font-size:12.5px;font-weight:650;padding:8px 0;cursor:pointer;transition:.2s;font-family:inherit}
.pcard .pact .pactrow .buy:hover{border-color:var(--ink)}
.pcard .pact .pactrow .btn-buy-now{flex:1;background:var(--accent);color:#fff;border:none;border-radius:var(--r-btn-xs);
  font-size:12.5px;font-weight:650;padding:8px 0;cursor:pointer;transition:.2s;font-family:inherit}
.pcard .pact .pactrow .btn-buy-now:hover{background:#9c2b24}
.pcard .product-tag{position:absolute;top:10px;left:10px;background:var(--accent);color:#fff;
  font-size:10.5px;font-weight:600;padding:3px 8px;border-radius:6px;z-index:2}
/* 移动端抽屉（沿用生产页既有类名） */
.mobile-overlay{position:fixed;inset:0;background:rgba(0,0,0,.45);opacity:0;visibility:hidden;transition:.3s;z-index:200}
.mobile-overlay.open{opacity:1;visibility:visible}
.mobile-drawer{position:fixed;top:0;left:0;width:280px;height:100%;background:#fff;transform:translateX(-100%);
  transition:transform .3s;z-index:201;overflow-y:auto}
.mobile-drawer.open{transform:translateX(0)}
.mobile-drawer-header{display:flex;justify-content:space-between;align-items:center;padding:20px 24px;
  border-bottom:1px solid var(--border);font-weight:600}
.mobile-drawer-header button{border:none;background:none;font-size:18px;cursor:pointer}
.mobile-drawer .nav-links a{color:var(--ink);text-decoration:none;font-size:15px}
''')
    o.append('</style>')
    o.append('</head>')
    o.append('<body>')
    o.append(body.strip())
    o.extend(ext)
    o.extend(inl)
    o.append('</body>')
    o.append('</html>')
    html = '\n'.join(o)

    # ── 终检 ──
    ojs = ''.join(m.group(1) for m in re.finditer(r'<script[^>]*>(.*?)</script>', html, re.S))
    ofns = re.findall(r'function\s+([A-Za-z_$][\w$]*)\s*\(', ojs)
    oapis = apis(html)
    fails = []
    lost = sorted(set(pfns) - set(ofns))
    if lost:
        fails.append('函数丢失 ' + ','.join(lost))
    if papis != oapis:
        fails.append('接口变化 %s -> %s' % (papis, oapis))
    # 圆点契约：渲染出 <i>、点击绑定 <i>、切 active 用 <i>，且不得残留 button 写法
    if "'<i class=\"'" not in js:
        fails.append('圆点渲染不是 <i>')
    if "heroDots button" in ojs:
        fails.append('仍残留 #heroDots button 选择器')
    if DOTS_CLS_OLD in ojs or "'active'" in js and DOTS_NEW in js and "toggle('on'" not in js:
        fails.append('圆点 active 类名未统一为 on')
    for key in ['data-id', 'data-name', 'data-price', 'data-image']:
        if key not in ojs:
            fails.append('dataset 丢失 ' + key)
    for c in ['btn-add-cart', 'btn-buy-now']:
        if c not in ojs:
            fails.append('事件锚点丢失 ' + c)
    ids = ['foAnnouncement','foAnnText','cartBadge','menuBtn','overlay','drawer','closeBtn','top',
           'heroStats','heroMainImg','heroBannerSection','heroSwiper','heroDots','brandsScroll',
           'categories','categoriesGrid','sec-recommend','products','gridRecommend','sec-new',
           'gridNew','sec-hot','gridHot','tryon','zhiyuBanner','footer']
    miss_ids = [i for i in ids if ('id="%s"' % i) not in html]
    if miss_ids:
        fails.append('id 缺失 ' + ','.join(miss_ids))

    print('\n产物 %d 字节 / %d 行' % (len(html.encode()), html.count('\n') + 1))
    print('函数 %d / 接口 %d / id %d' % (len(ofns), len(oapis), len(ids) - len(miss_ids)))
    print('终检:', 'PASS' if not fails else 'FAIL -> ' + '; '.join(fails))
    if apply and not fails:
        os.makedirs(os.path.dirname(OUT), exist_ok=True)
        open(OUT, 'w', encoding='utf-8').write(html)
        print('已写入', OUT)


if __name__ == '__main__':
    main()

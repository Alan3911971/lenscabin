# -*- coding: utf-8 -*-
import re, itertools

F = './_miniapp_assets'
HTML = '_miniapp_redesign_preview.html'
s = open(HTML, encoding='utf-8').read()
orig = s

# 1) hero banner：线上 URL -> 本地真实图（确保离线也能渲染）
s = s.replace('https://lenscabin.com/uploads/banners/banner1.jpg',
              F + '/banner1.jpg')

# 2) 分类区：标题改成真实品类，4 个 cat 卡片换成小程序真实 cat 图 + 真实品类名
s = s.replace('<div class="sec-title">按风格选购</div>',
              '<div class="sec-title">选购分类</div>')
s = s.replace('<div class="sec-sub">从经典到前卫，找到你的风格</div>',
              '<div class="sec-sub">光学镜架 · 太阳镜 · 蓝光防护 · 儿童眼镜</div>')

cats = [
    ('cat_optical.jpg', 'OPTICAL', '光学镜架'),
    ('cat_sunglass.jpg', 'SUN', '太阳镜'),
    ('cat_blue.jpg', 'BLUE', '蓝光防护'),
    ('cat_kids.jpg', 'KIDS', '儿童眼镜'),
]
def repl_cat(m):
    img, c, n = cats.pop(0)
    return ('<div class="cat"><img src="%s/%s" alt=""><div class="m"></div>'
            '<div class="c">%s</div><div class="n">%s</div></div>' % (F, img, c, n))
s = re.sub(r'<div class="cat"><img src="data:image/svg\+xml[^"]*"[^>]*></img>|<div class="cat"><img src="data:image/svg\+xml[^"]*"[^>]*>',
           repl_cat, s, count=4)

# 3) 其余所有商品卡/推荐卡占位 SVG 图 -> 真实镜架产品图（按出现顺序循环）
frames = ['frame_223','frame_225','frame_226','frame_227','square_225',
          'pilot_rayban','titan_biz','half_mykita','round_229','cat_226']
cyc = itertools.cycle(frames)
def repl_img(m):
    name = next(cyc)
    return '<img src="%s/%s.jpg" alt="">' % (F, name)
s = re.sub(r'<img src="data:image/svg\+xml[^"]*"[^>]*>', repl_img, s)

# 4) tabBar：5 个 SVG 图标换成小程序真实 png（normal + active 双层），跟随 .on 切换
tabs = [
    ('index', 'home', '首页'),
    ('products', 'grid', '商品'),
    ('tryon', 'tryon', 'AI试戴'),
    ('cart', 'cart', '购物车'),
    ('user', 'user', '我的'),
]
for pg, icon, label in tabs:
    # 匹配：<div class="t [on] " data-pg="pg"><svg ...>文字</div>
    pat = re.compile(
        r'<div class="t(?: on)?" data-pg="%s"><svg[^>]*>.*?</svg>%s</div>' % (pg, re.escape(label)),
        re.S)
    new = ('<div class="t%s" data-pg="%s"><img class="ic" src="%s/%s.png" alt="">'
           '<img class="ica" src="%s/%s-active.png" alt="">%s</div>'
           % (' on' if pg == 'index' else '', pg, F, icon, F, icon, label))
    s, n = pat.subn(new, s)
    print('tab', pg, 'replaced', n)

# 5) tabBar CSS：svg 规则换成 img 双层显示规则
s = s.replace(
    '.tabbar svg{width:22px;height:22px}',
    '.tabbar .t img{width:24px;height:24px;display:block;object-fit:contain}\n'
    '.tabbar .t .ica{display:none}\n'
    '.tabbar .t.on .ic{display:none}\n'
    '.tabbar .t.on .ica{display:block}')

open(HTML, 'w', encoding='utf-8').write(s)

# 校验
left = s.count('data:image/svg+xml')
print('剩余占位 SVG img:', left)
print('分类 cat 真实图:', s.count('cat_optical') + s.count('cat_sunglass') + s.count('cat_blue') + s.count('cat_kids'))
print('frame 引用:', len(re.findall(r'_miniapp_assets/(frame|square|pilot|titan|half|round|cat_226)\.jpg', s)))
print('tabbar png 引用:', s.count('_miniapp_assets/home.png') + s.count('_miniapp_assets/grid.png') + s.count('_miniapp_assets/tryon.png') + s.count('_miniapp_assets/cart.png') + s.count('_miniapp_assets/user.png'))
print('changed bytes:', len(s) - len(orig))

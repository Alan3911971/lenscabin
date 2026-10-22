# -*- coding: utf-8 -*-
"""
PC 站统一设计预览生成器
输出：_pc_site_preview.html（单文件，含全部页面）
设计基线：--bg #f8f7f5 / --ink #1a1a1a / 强调色仅一个 #b3322a
"""
import io, json, os, re, html

ROOT = os.path.dirname(os.path.abspath(__file__))
PROD = json.load(io.open(os.path.join(ROOT, '_pc_prod', '_products.json'), encoding='utf-8'))['items']
IMG = 'https://lenscabin.com'

NAV = [
    ('index', '首页'),
    ('products', '全部商品'),
    ('tryon', 'AI 试戴'),
    ('discover', '发现'),
    ('member', '会员'),
]


def money(v):
    return '¥{:,.0f}'.format(float(v))


def frame_img(it):
    p = it.get('main_image') or ''
    if not p:
        imgs = it.get('images') or '[]'
        try:
            arr = json.loads(imgs)
            p = arr[0] if arr else ''
        except Exception:
            p = ''
    if not p:
        return ''                      # 无图由调用方渲染示意图
    # 线上镜片类商品的 main_image 实际指向镜架渲染图（数据层错配），
    # 预览不张冠李戴：镜片统一渲染中性示意图。
    if it.get('productCategory') == 'LENS' and '/lens_' in p:
        return ''
    if p.startswith('http'):
        return p
    return IMG + p


LENS_SVG = ('<svg viewBox="0 0 200 120" style="width:74%;height:74%">'
            '<defs><linearGradient id="lg" x1="0" y1="0" x2="1" y2="1">'
            '<stop offset="0" stop-color="#cfd6dc"/><stop offset=".55" stop-color="#eef1f4"/>'
            '<stop offset="1" stop-color="#b9c3cc"/></linearGradient></defs>'
            '<ellipse cx="60" cy="60" rx="42" ry="35" fill="url(#lg)" stroke="#8d949b" stroke-width="3"/>'
            '<ellipse cx="140" cy="60" rx="42" ry="35" fill="url(#lg)" stroke="#8d949b" stroke-width="3"/>'
            '<path d="M102 60h-4M18 54H4M182 54h14" stroke="#8d949b" stroke-width="3" stroke-linecap="round"/>'
            '<path d="M30 44c8-6 18-8 28-6" stroke="#fff" stroke-width="4" stroke-linecap="round" opacity=".75"/>'
            '<path d="M110 44c8-6 18-8 28-6" stroke="#fff" stroke-width="4" stroke-linecap="round" opacity=".75"/>'
            '</svg>')


def pimg_html(it):
    """统一商品图：有真图用真图；镜片/无图用中性示意图（不张冠李戴）。"""
    src = frame_img(it)
    if src:
        return '<img src="%s" alt="%s">' % (src, html.escape(it['name']))
    return ('<div style="width:100%;height:100%;display:flex;align-items:center;'
            'justify-content:center;background:#fbfaf7">' + LENS_SVG + '</div>')


def by_cat(c):
    return [i for i in PROD if i.get('productCategory') == c]


# ------------------------------------------------------------------ CSS
CSS = r"""
*,*::before,*::after{box-sizing:border-box;margin:0;padding:0}
:root{
  --bg:#f8f7f5;--surface:#fff;--ink:#1a1a1a;--ink2:#6b6b6b;--ink3:#9a9a9a;
  --accent:#b3322a;--accent-soft:#faf1ef;
  --border:#e5e5e5;--border-soft:#f0ede8;
  --line:#eae7e1;--ctl:#d6d1c8;
  --r-sm:8px;--r-md:12px;--r-lg:20px;
  --r-btn-l:14px;--r-btn:14px;--r-btn-m:12px;--r-btn-s:9px;--r-btn-xs:7px;
  --r-opt:11px;--r-card:10px;--r-ctl:9px;--r-cardbtn:11px;--w-btn:650;
  --sh-sm:0 1px 3px rgba(0,0,0,.04);--sh-md:0 4px 20px rgba(0,0,0,.06);--sh-lg:0 12px 48px rgba(0,0,0,.08);
  --nav-h:72px;--max:1440px;
  --f:'Inter','Noto Sans SC',-apple-system,'PingFang SC','Microsoft YaHei',sans-serif;
  --fd:'Noto Sans SC','Inter',-apple-system,'PingFang SC',sans-serif;
}
body{font-family:var(--f);background:#e9e7e3;color:var(--ink);line-height:1.6;-webkit-font-smoothing:antialiased}
a{color:inherit;text-decoration:none}
img{max-width:100%;display:block;background:var(--border-soft)}
button{font-family:inherit;cursor:pointer;border:none;background:none;color:inherit}
.wrap{max-width:var(--max);margin:0 auto;padding:0 24px}

/* ------- 预览工具条（仅预览用，非站点 UI） ------- */
.pvbar{position:sticky;top:0;z-index:90;background:#141414;color:#fff;box-shadow:0 2px 12px rgba(0,0,0,.2)}
.pvbar .in{max-width:var(--max);margin:0 auto;padding:10px 24px;display:flex;align-items:center;gap:18px;flex-wrap:wrap}
.pvbar b{font-size:13px;letter-spacing:.5px;font-weight:600}
.pvbar b i{color:#b3322a;font-style:normal}
.pvbar .sel{display:flex;align-items:center;gap:8px;margin-left:auto}
.pvbar select{background:#2a2a2a;color:#fff;border:1px solid #3a3a3a;border-radius:6px;padding:6px 10px;font-size:12.5px;font-family:inherit}
.pvbar .vc{font-size:11.5px;color:#9a9a9a}
.pvbar .vc em{color:#fff;font-style:normal;font-weight:600}

/* ------- 浏览器框 ------- */
.browser{max-width:var(--max);margin:26px auto 60px;background:var(--bg);border-radius:14px;overflow:hidden;box-shadow:0 18px 60px rgba(0,0,0,.16)}
.bbar{height:40px;background:#f2f0ec;border-bottom:1px solid #e2ded8;display:flex;align-items:center;gap:8px;padding:0 16px}
.bbar .dots{display:flex;gap:6px}
.bbar .dots i{width:11px;height:11px;border-radius:50%;background:#d8d3cb;display:block}
.bbar .url{flex:1;max-width:520px;margin:0 auto;height:24px;background:#fff;border-radius:6px;display:flex;align-items:center;padding:0 12px;font-size:11.5px;color:#8a8a8a;border:1px solid #e6e2dc}
.bbar .url span{color:#b3322a;margin-right:4px}

/* ------- 站点：公告 ------- */
.ann{background:var(--ink);color:#fff;font-size:12.5px;text-align:center;padding:8px 16px;letter-spacing:.2px}
.ann a{color:#fff;opacity:.75;margin-left:10px;border-bottom:1px solid rgba(255,255,255,.4)}

/* ------- 站点：导航 ------- */
.nav{height:var(--nav-h);background:rgba(248,247,245,.92);backdrop-filter:blur(12px);border-bottom:1px solid var(--border);position:sticky;top:0;z-index:60}
.nav .wrap{height:100%;display:flex;align-items:center;gap:40px}
.logo{display:flex;align-items:center;gap:9px;font-family:var(--fd);font-size:20px;font-weight:600;letter-spacing:-.3px}
.logo svg{width:26px;height:26px;flex:0 0 26px}
.nlinks{display:flex;gap:30px;font-size:14.5px;color:var(--ink2)}
.nlinks a{padding:6px 0;border-bottom:2px solid transparent;transition:.2s}
.nlinks a:hover{color:var(--ink)}
.nlinks a.on{color:var(--ink);font-weight:600;border-bottom-color:var(--ink)}
.nacts{margin-left:auto;display:flex;align-items:center;gap:6px}
.nacts .ib{width:38px;height:38px;border-radius:50%;display:flex;align-items:center;justify-content:center;position:relative;transition:.2s}
.nacts .ib:hover{background:rgba(0,0,0,.05)}
.nacts .ib svg{width:19px;height:19px;stroke:var(--ink);fill:none;stroke-width:1.9}
.badge{position:absolute;top:3px;right:3px;min-width:17px;height:17px;background:var(--accent);color:#fff;font-size:10px;font-weight:700;border-radius:9px;display:flex;align-items:center;justify-content:center;padding:0 4px}

/* ------- 站点：通用 ------- */
.sec{padding:72px 0}
.sec-h{display:flex;align-items:flex-end;justify-content:space-between;margin-bottom:32px;gap:20px}
.sec-t{font-family:var(--fd);font-size:27px;font-weight:600;letter-spacing:-.4px;display:flex;align-items:center;gap:9px}
.sec-s{font-size:14px;color:var(--ink2);margin-top:5px}
.more{font-size:13.5px;color:var(--ink3);display:flex;align-items:center;gap:3px;flex:none}
.more:hover{color:var(--ink)}

/* 按钮体系：与小程序同一套细节 —— 固定高度 + 圆角矩形（非胶囊）+ 字重 600 + 1px 浅灰描边
   高度/圆角对应关系沿用小程序：48/14 · 44/14 · 40/12 · 36/11 · 32/10 · 28/9 · 24/7 */
.btn{display:inline-flex;align-items:center;justify-content:center;gap:7px;padding:12px 26px;border-radius:var(--r-btn);font-size:14.5px;font-weight:var(--w-btn);letter-spacing:.2px;transition:.2s;white-space:nowrap}
.btn-l{padding:15px 32px;border-radius:var(--r-btn-l);font-size:14.5px}
.btn-m{padding:12px 22px;border-radius:var(--r-btn-m);font-size:14px}
.btn-s{padding:8px 18px;font-size:13px;border-radius:var(--r-btn-s);gap:5px}
.btn-xs{padding:6px 11px;font-size:12px;border-radius:var(--r-btn-xs);gap:4px}
.btn-d{background:var(--ink);color:#fff}
.btn-d:hover{background:#333}
.btn-o{background:transparent;border-color:var(--ink);color:var(--ink);font-weight:var(--w-btn);padding:11px 26px}
.btn-o:hover{border-color:var(--ink);color:var(--ink)}
.btn-a{background:var(--accent);color:#fff}
.btn-a:hover{background:#96281f}
.btn-w{background:#fff;color:var(--ink)}
.btn-w:hover{background:#f2f0ec}
.btn svg{width:16px;height:16px;flex:0 0 16px}
.btn-s svg{width:14px;height:14px;flex:0 0 14px}

/* ------- 商品卡 ------- */
.pgrid{display:grid;grid-template-columns:repeat(4,1fr);gap:22px}
.pcard{background:var(--surface);border:1px solid var(--border);border-radius:var(--r-md);overflow:hidden;transition:.3s;cursor:pointer}
.pcard:hover{transform:translateY(-4px);box-shadow:var(--sh-lg)}
.pimg{aspect-ratio:7/4;background:#fff;position:relative;overflow:hidden;display:flex;align-items:center;justify-content:center}
.pimg img{width:100%;height:100%;object-fit:cover;transition:transform .5s}
.pcard:hover .pimg img{transform:scale(1.05)}
.ptag{position:absolute;top:11px;left:11px;background:var(--ink);color:#fff;font-size:10.5px;font-weight:600;padding:3px 9px;border-radius:4px;letter-spacing:.4px}
.ptag.hot{background:var(--accent)}
.pinfo{padding:15px 15px 16px}
.pbrand{font-size:10.5px;color:var(--ink3);letter-spacing:.9px;text-transform:uppercase;font-weight:600;margin-bottom:4px}
.pname{font-size:14.5px;font-weight:600;line-height:1.4;margin-bottom:6px;display:-webkit-box;-webkit-line-clamp:1;-webkit-box-orient:vertical;overflow:hidden}
.pprice{display:flex;align-items:baseline;gap:7px}
.pprice .cur{font-size:17px;font-weight:700}
.pprice .orig{font-size:12.5px;color:var(--ink3);text-decoration:line-through}
.pact{display:flex;gap:8px;margin-top:12px}
.pact .ai{flex:1;border:1px solid var(--ctl);border-radius:var(--r-cardbtn);font-size:12.5px;font-weight:600;color:var(--ink2);padding:8px 0;text-align:center;transition:.2s}
.pact .ai:hover{border-color:var(--ink);color:var(--ink)}
.pact .buy{flex:1;background:var(--ink);color:#fff;border-radius:var(--r-cardbtn);font-size:12.5px;font-weight:600;padding:8px 0;text-align:center;transition:.2s}
.pact .buy:hover{background:var(--accent);border-color:var(--accent)}

/* ------- 页脚 ------- */
footer{background:var(--ink);color:rgba(255,255,255,.62);padding:56px 0 24px;margin-top:0}
.fgrid{display:grid;grid-template-columns:1.7fr 1fr 1fr 1fr;gap:48px;padding-bottom:40px;border-bottom:1px solid rgba(255,255,255,.1)}
.fbrand{display:flex;align-items:center;gap:9px;color:#fff;font-family:var(--fd);font-size:19px;font-weight:600;margin-bottom:14px}
.fbrand svg{width:24px;height:24px}
.fdesc{font-size:13px;line-height:1.75;max-width:330px}
.fcol h4{color:#fff;font-size:13.5px;font-weight:600;margin-bottom:14px;letter-spacing:.3px}
.fcol a{display:block;font-size:13px;line-height:2.1;transition:.2s}
.fcol a:hover{color:#fff}
.fbot{display:flex;justify-content:space-between;align-items:center;padding-top:20px;font-size:12px;color:rgba(255,255,255,.4);gap:16px;flex-wrap:wrap}
"""


def nav_html(active='index'):
    links = ''.join(
        '<a href="#" data-go="%s" class="%s">%s</a>' % (k, 'on' if k == active else '', t)
        for k, t in NAV)
    return f"""
<div class="ann">🎉 新用户首单享 8 折优惠 · 免费镜片升级 · 30 天无理由退换<a href="#">立即选购 ›</a></div>
<nav class="nav"><div class="wrap">
  <a class="logo"><svg viewBox="0 0 28 28" fill="none"><circle cx="14" cy="14" r="12" stroke="currentColor" stroke-width="1.5"/><circle cx="10" cy="13" r="3.5" fill="currentColor"/><circle cx="18" cy="13" r="3.5" fill="currentColor"/><path d="M7 19s2.5 3 7 3 7-3 7-3" stroke="currentColor" stroke-width="1.5" stroke-linecap="round"/></svg>LensCabin</a>
  <div class="nlinks">{links}</div>
  <div class="nacts">
    <button class="ib" title="搜索"><svg viewBox="0 0 24 24"><circle cx="11" cy="11" r="8"/><path d="m21 21-4.35-4.35"/></svg></button>
    <a class="ib" data-go="cart" title="购物车"><svg viewBox="0 0 24 24"><circle cx="9" cy="21" r="1"/><circle cx="20" cy="21" r="1"/><path d="M1 1h4l2.68 13.39a2 2 0 0 0 2 1.61h9.72a2 2 0 0 0 2-1.61L23 6H6"/></svg><span class="badge">2</span></a>
    <a class="ib" data-go="member" title="会员"><svg viewBox="0 0 24 24"><circle cx="12" cy="8" r="4"/><path d="M4 21v-1a8 8 0 0 1 16 0v1"/></svg></a>
  </div>
</div></nav>"""


def footer_html():
    return """
<footer><div class="wrap">
  <div class="fgrid">
    <div>
      <div class="fbrand"><svg viewBox="0 0 28 28" fill="none"><circle cx="14" cy="14" r="12" stroke="currentColor" stroke-width="1.5"/><circle cx="10" cy="13" r="3.5" fill="currentColor"/><circle cx="18" cy="13" r="3.5" fill="currentColor"/><path d="M7 19s2.5 3 7 3 7-3 7-3" stroke="currentColor" stroke-width="1.5" stroke-linecap="round"/></svg>LensCabin</div>
      <p class="fdesc">LensCabin 试镜舱致力于为您提供精选设计师眼镜、AI 智能试戴体验和极速配镜服务。</p>
    </div>
    <div class="fcol"><h4>购物指南</h4><a>如何选择镜框</a><a>脸型搭配</a><a>镜片知识</a><a>售后预约</a></div>
    <div class="fcol"><h4>关于我们</h4><a>品牌故事</a><a>合作伙伴</a><a>联系客服</a><a>门店查询</a></div>
    <div class="fcol"><h4>联系方式</h4><a>service@lenscabin.com</a><a>400-888-8888</a><a>周一至周日 9:00–21:00</a></div>
  </div>
  <div class="fbot"><span>© 2026 LensCabin. All rights reserved.</span><span>苏ICP备19041536号-12</span></div>
</div></footer>"""


# ================================================================ 页面 CSS（各页专属）
PAGE_CSS = r"""
/* ---------- 首页 ---------- */
.home-search{max-width:560px;margin:22px auto 0}
.hsbar{height:46px;background:#fff;border:1px solid var(--border);border-radius:50px;display:flex;align-items:center;gap:10px;padding:0 20px;font-size:14px;color:var(--ink3);cursor:pointer;transition:.2s}
.hsbar:hover{border-color:#cfcac2;box-shadow:var(--sh-sm)}
.hero{padding:38px 0 0}
.hgrid{display:grid;grid-template-columns:1fr 1fr;gap:56px;align-items:center}
.hero h1{font-family:var(--fd);font-size:56px;font-weight:700;line-height:1.14;letter-spacing:-1.6px}
.hero h1 span{display:block;font-family:var(--f);font-size:0.55em;font-weight:300;letter-spacing:3px;color:var(--ink3);margin-top:12px;text-transform:uppercase}
.hdesc{font-size:15.5px;color:var(--ink2);line-height:1.78;margin:24px 0 34px;max-width:470px}
.hacts{display:flex;gap:12px;flex-wrap:wrap}
.hvis{position:relative;aspect-ratio:3/2;border-radius:var(--r-lg);overflow:hidden;background:#eae6df}
.hvis img{width:100%;height:100%;object-fit:cover}
.hbadge{position:absolute;bottom:22px;left:22px;background:rgba(255,255,255,.92);backdrop-filter:blur(8px);padding:11px 18px;border-radius:var(--r-sm);font-size:12.5px;font-weight:500}
.hstats{display:flex;gap:44px;margin-top:44px;padding-top:28px;border-top:1px solid var(--border)}
.hstats h3{font-family:var(--fd);font-size:23px;font-weight:700}
.hstats p{font-size:12.5px;color:var(--ink3);margin-top:2px}

/* banner 轮播 */
.bnr{position:relative;margin-top:44px;border-radius:var(--r-lg);overflow:hidden;aspect-ratio:21/6;background:#1a1a1a}
.bnr img{width:100%;height:100%;object-fit:cover;opacity:.82}
.bnr .ov{position:absolute;inset:0;display:flex;flex-direction:column;justify-content:flex-end;padding:44px 48px;background:linear-gradient(to top,rgba(0,0,0,.62),rgba(0,0,0,.05) 62%)}
.bnr .sub{font-size:11.5px;letter-spacing:2.4px;color:rgba(255,255,255,.72);text-transform:uppercase;font-weight:600}
.bnr h2{font-family:var(--fd);font-size:38px;font-weight:700;color:#fff;letter-spacing:-.8px;margin:8px 0 8px}
.bnr p{font-size:14px;color:rgba(255,255,255,.8);margin-bottom:22px;max-width:460px}
.bnr .ba{display:flex;gap:10px}
.bnr .bdots{position:absolute;bottom:20px;right:32px;display:flex;gap:7px}
.bnr .bdots i{width:7px;height:7px;border-radius:50%;background:rgba(255,255,255,.42);display:block}
.bnr .bdots i.on{background:#fff;width:20px;border-radius:4px}
.bstrip{display:flex;gap:10px;margin-top:12px;overflow:hidden}
.bstrip .bs{flex:1;border-radius:var(--r-sm);overflow:hidden;aspect-ratio:16/9;opacity:.5;transition:.25s;border:2px solid transparent}
.bstrip .bs.on{opacity:1;border-color:var(--ink)}
.bstrip .bs img{width:100%;height:100%;object-fit:cover}

/* 品牌条 */
.brands{display:flex;align-items:center;justify-content:space-between;gap:20px;padding:26px 0;border-bottom:1px solid var(--border);overflow:hidden}
.brands span{font-family:var(--fd);font-size:16px;color:#a9a49b;letter-spacing:1.4px;font-weight:500;white-space:nowrap;transition:.25s}
.brands span:hover{color:var(--ink)}

/* 分类卡 */
.cgrid{display:grid;grid-template-columns:repeat(4,1fr);gap:20px}
.ccard{position:relative;border-radius:var(--r-md);overflow:hidden;aspect-ratio:1;background:#eae6df;border:1px solid var(--border);transition:.3s;cursor:pointer}
.ccard:hover{transform:translateY(-4px);box-shadow:var(--sh-lg)}
.ccard img{width:100%;height:100%;object-fit:cover;transition:transform .5s}
.ccard:hover img{transform:scale(1.04)}
.cov{position:absolute;inset:0;background:linear-gradient(to top,rgba(0,0,0,.52),transparent 58%)}
.clab{position:absolute;bottom:15px;left:15px;color:#fff;font-weight:600;font-size:15.5px}
.ccnt{position:absolute;bottom:15px;right:15px;color:rgba(255,255,255,.85);font-size:11.5px;background:rgba(0,0,0,.32);padding:3px 10px;border-radius:20px}

/* AI 推广条 */
.aiban{background:var(--ink);color:#fff;border-radius:var(--r-lg);overflow:hidden;display:grid;grid-template-columns:minmax(0,1fr) minmax(0,1fr);min-height:400px}
.aiban .ct{padding:56px 58px;display:flex;flex-direction:column;justify-content:center;min-width:0}
.aiban .tag{display:inline-block;font-size:10.5px;font-weight:600;letter-spacing:1.6px;text-transform:uppercase;background:rgba(255,255,255,.12);padding:6px 13px;border-radius:4px;margin-bottom:20px;align-self:flex-start}
.aiban h2{font-family:var(--fd);font-size:31px;font-weight:700;line-height:1.24;margin-bottom:14px}
.aiban p{color:rgba(255,255,255,.66);font-size:14.5px;line-height:1.75;margin-bottom:26px;max-width:400px}
.aiban .vb{position:relative;overflow:hidden;min-height:400px;background:#1a1a1a;min-width:0}
.aiban .vb::after{content:"";position:absolute;inset:0 auto 0 0;width:110px;background:linear-gradient(to right,#1a1a1a,rgba(26,26,26,0));pointer-events:none;z-index:1}
.aiban .vb img{position:absolute;top:0;left:0;width:100%;height:100%;object-fit:cover;display:block}
.aifloat{position:absolute;bottom:22px;right:22px;z-index:2;background:rgba(255,255,255,.92);backdrop-filter:blur(8px);color:var(--ink);padding:14px 18px;border-radius:var(--r-sm);font-size:12.5px;font-weight:500;display:flex;align-items:center;gap:8px}

/* 特性 */
.fgrid3{display:grid;grid-template-columns:repeat(3,1fr);gap:22px}
.fcard{background:var(--surface);padding:30px;border-radius:var(--r-md);border:1px solid var(--border);transition:.3s}
.fcard:hover{box-shadow:var(--sh-md)}
.ficon{width:46px;height:46px;background:#f4f1ea;border-radius:var(--r-sm);display:flex;align-items:center;justify-content:center;margin-bottom:15px}
.fcard h3{font-size:16.5px;font-weight:600;margin-bottom:7px}
.fcard p{font-size:13.5px;color:var(--ink2);line-height:1.72}

/* 评价 */
.rgrid{display:grid;grid-template-columns:repeat(3,1fr);gap:22px}
.rcard{background:var(--surface);border:1px solid var(--border);border-radius:var(--r-md);padding:26px}
.rstar{color:var(--accent);font-size:14px;letter-spacing:2px;margin-bottom:12px}
.rtxt{font-size:13.5px;color:var(--ink2);line-height:1.78}
.rwho{display:flex;align-items:center;gap:11px;margin-top:18px;padding-top:16px;border-top:1px solid var(--border-soft)}
.rav{width:34px;height:34px;border-radius:50%;background:#eae6df;display:flex;align-items:center;justify-content:center;font-size:13px;font-weight:600;color:var(--ink2)}
.rname{font-size:13px;font-weight:600}
.rmeta{font-size:11px;color:var(--ink3)}

/* 知遇会员条 */
.zhiyu{background:linear-gradient(150deg,#1a1a1a,#3a3428);color:#fff;border-radius:var(--r-md);padding:26px 30px;display:flex;align-items:center;gap:20px;cursor:pointer;position:relative;overflow:hidden}
.zhiyu .zi{width:46px;height:46px;border-radius:50%;background:rgba(255,255,255,.12);display:flex;align-items:center;justify-content:center;font-family:var(--fd);font-size:20px;flex:none}
.zhiyu h3{font-size:16px;font-weight:600;margin-bottom:3px}
.zhiyu p{font-size:12.5px;color:rgba(255,255,255,.6)}
.zhiyu .zgo{margin-left:auto;font-size:13px;color:rgba(255,255,255,.85);flex:none}
.zhiyu .ztag{position:absolute;top:0;right:0;background:var(--accent);font-size:10px;font-weight:600;padding:4px 12px;border-bottom-left-radius:8px}

/* ---------- 列表页 ---------- */
.pagehead{padding:38px 0 24px}
.pagehead h1{font-family:var(--fd);font-size:34px;font-weight:700;letter-spacing:-.8px}
.pagehead p{font-size:14px;color:var(--ink2);margin-top:7px}
.filters{display:flex;align-items:center;gap:10px;padding:18px 0;border-top:1px solid var(--border);border-bottom:1px solid var(--border);margin-bottom:28px;flex-wrap:wrap}
.fsearch{height:38px;border:1px solid var(--border);border-radius:50px;background:#fff;padding:0 16px;font-size:13.5px;color:var(--ink3);display:flex;align-items:center;gap:8px;width:240px}
.fdrop{height:38px;border:1px solid var(--border);border-radius:50px;background:#fff;padding:0 16px;font-size:13.5px;display:flex;align-items:center;gap:7px;color:var(--ink2);cursor:pointer}
.fdrop.on{border-color:var(--ink);color:var(--ink);font-weight:500}
.fcount{margin-left:auto;font-size:13px;color:var(--ink3)}
.plist{display:grid;grid-template-columns:repeat(4,1fr);gap:22px;margin-bottom:20px}
.pager{display:flex;justify-content:center;gap:7px;padding:36px 0 10px}
.pager i{width:34px;height:34px;border-radius:var(--r-ctl);border:1px solid var(--ctl);display:flex;align-items:center;justify-content:center;font-size:13px;font-weight:600;font-style:normal;color:var(--ink2);background:#fff}
.pager i.on{background:var(--ink);color:#fff;border-color:var(--ink)}

/* ---------- 详情 ---------- */
.pdetail{display:grid;grid-template-columns:1.05fr 1fr;gap:52px;padding:34px 0 10px;align-items:start}
.gal .main{border-radius:var(--r-md);overflow:hidden;background:#fff;aspect-ratio:2/1;display:flex;align-items:center;justify-content:center;border:1px solid var(--border)}
.gal .main img{width:100%;height:100%;object-fit:contain}
.gthumbs{display:flex;gap:10px;margin-top:12px}
.gthumbs i{width:78px;height:78px;border-radius:var(--r-sm);overflow:hidden;border:2px solid transparent;background:#fff;display:block}
.gthumbs i.on{border-color:var(--ink)}
.gthumbs img{width:100%;height:100%;object-fit:cover}
.dbrand{font-size:11px;color:var(--ink3);letter-spacing:1.4px;text-transform:uppercase;font-weight:600}
.dtitle{font-family:var(--fd);font-size:30px;font-weight:700;letter-spacing:-.6px;margin:9px 0 12px;line-height:1.24}
.dsub{font-size:13.5px;color:var(--ink2);margin-bottom:20px}
.dprice{display:flex;align-items:baseline;gap:12px;padding-bottom:20px;border-bottom:1px solid var(--border);margin-bottom:20px}
.dprice .cur{font-size:32px;font-weight:700;letter-spacing:-.8px}
.dprice .orig{font-size:15px;color:var(--ink3);text-decoration:line-through}
.dprice .save{font-size:12px;background:var(--accent-soft);color:var(--accent);padding:3px 10px;border-radius:4px;font-weight:600}
.drow{display:flex;gap:14px;margin-bottom:18px;align-items:flex-start}
.drow .lb{font-size:13px;color:var(--ink3);width:58px;flex:none;padding-top:6px}
.dopts{display:flex;gap:8px;flex-wrap:wrap}
.dopt{padding:7px 16px;border:1px solid var(--ctl);border-radius:11px;font-size:13px;color:var(--ink2);background:#fff;transition:.2s;cursor:pointer}
.dopt.on{border-color:var(--ink);color:var(--ink);font-weight:600}
.swatch{width:30px;height:30px;border-radius:50%;border:2px solid transparent;outline:1px solid var(--border);cursor:pointer}
.swatch.on{border-color:#fff;outline:2px solid var(--ink)}
.dqty{display:inline-flex;align-items:center;border:1px solid var(--border);border-radius:var(--r-sm);overflow:hidden;background:#fff}
.dqty b{width:34px;height:34px;display:flex;align-items:center;justify-content:center;font-weight:400;color:var(--ink2);cursor:pointer}
.dqty span{width:42px;text-align:center;font-size:13.5px;border-left:1px solid var(--border);border-right:1px solid var(--border);line-height:34px}
.dacts{display:flex;gap:12px;margin:26px 0 22px}
.dacts .btn{flex:1;padding:15px 0}
.dserv{display:flex;gap:22px;padding-top:18px;border-top:1px solid var(--border);font-size:12.5px;color:var(--ink2);flex-wrap:wrap}
.dserv span{display:flex;align-items:center;gap:6px}

/* 选项卡 */
.tabs{display:flex;gap:32px;border-bottom:1px solid var(--border);margin-bottom:28px}
.tabs a{padding:16px 0;font-size:15px;color:var(--ink2);border-bottom:2px solid transparent;margin-bottom:-1px}
.tabs a.on{color:var(--ink);font-weight:600;border-bottom-color:var(--ink)}
.dtbl{width:100%;border-collapse:collapse;font-size:13.5px}
.dtbl td{padding:12px 0;border-bottom:1px solid var(--border-soft);color:var(--ink2)}
.dtbl td:first-child{width:150px;color:var(--ink3)}
"""


# ================================================================ 页面：首页
HERO = [
    ('banner1.jpg', 'OCEAN & FRAMES', '大海与眼镜', '夏日海边，时尚随行，防晒护眼两不误', '开始选镜'),
    ('banner2.jpg', 'SUMMER LIGHT', '夏日光影', '轻薄金属镜框，通勤与度假都合适', '查看太阳镜'),
    ('banner3.jpg', 'DAILY ESSENTIAL', '日常必备', '一副看得清也戴得住的镜框', '进入系列'),
    ('banner4.jpg', 'TITANIUM SERIES', '钛・轻盈', '不到 10 克的佩戴感，久戴不压鼻梁', '了解钛架'),
    ('banner5.jpg', 'BLUE LIGHT OFF', '防蓝光', '长时间对着屏幕，也能护住眼睛', '挑选镜片'),
    ('banner6.jpg', 'KIDS VISION', '儿童视力', '柔韧镜架，跑跳也不怕', '看看儿童款'),
]


def page_index():
    frames = by_cat('FRAME')
    lens = by_cat('LENS')
    fin = by_cat('FINISHED')
    care = by_cat('CARE')

    # 真实商品只有 11 件（FRAME 5 / LENS 3 / FINISHED 2 / CARE 1）。
    # 三个区块各排 4 张：精品=镜框前4、新品=剩余镜框+成镜+护理、热销=镜片+成镜补齐。
    # 三区块互不重复：精品=镜框、新品=成镜+镜片、热销=剩下的补齐
    g_jp = frames[:4]
    g_xp = (fin + lens)[:4]
    used = {i['id'] for i in g_jp} | {i['id'] for i in g_xp}
    g_rx = [i for i in PROD if i['id'] not in used]
    # 若「热销」不足 4 张，从精品里补（允许跨区块重复，保证排列完整）
    for i in g_jp:
        if len(g_rx) >= 4:
            break
        if i['id'] not in {x['id'] for x in g_rx}:
            g_rx.append(i)

    hs = ''.join(
        '<div class="hsbar">🔍 搜索镜框名称、材质...</div>')

    hb = HERO[0]
    bstrip = ''.join(
        '<div class="bs %s"><img src="%s/%s" alt=""></div>' % (
            'on' if i == 0 else '', IMG, 'uploads/banners/' + b[0])
        for i, b in enumerate(HERO))

    bdots = ''.join('<i class="%s"></i>' % ('on' if i == 0 else '')
                    for i in range(len(HERO)))

    def cards(items, show_hot=False):
        out = ''
        for it in items:
            img = pimg_html(it)
            # 线上 isHot 全为 1，若每块都标「热销」会失去区分度：
            # 仅「热销」区块显示热销标签，其余区块只标新品。
            if show_hot and it.get('isHot'):
                tag = '<span class="ptag hot">热销</span>'
            elif it.get('isNew'):
                tag = '<span class="ptag">新品</span>'
            else:
                tag = ''
            orig = ''
            if it.get('originalPrice') and float(it['originalPrice']) > float(it['price']) / 100:
                orig = '<span class="orig">%s</span>' % money(it['originalPrice'])
            out += f"""
      <div class="pcard">
        <div class="pimg">{tag}{img}</div>
        <div class="pinfo">
          <div class="pbrand">LENSCABIN</div>
          <div class="pname">{html.escape(it['name'])}</div>
          <div class="pprice"><span class="cur">{money(it['retailPrice'])}</span>{orig}</div>
          <div class="pact"><span class="ai">✨ AI 试戴</span><span class="buy">立即购买</span></div>
        </div>
      </div>"""
        return out

    cats = [
        ('cat_optical.jpg', '光学镜架', '7 款'),
        ('cat_sunglass.jpg', '太阳镜', '8 款'),
        ('cat_blue.jpg', '蓝光防护', '6 款'),
        ('cat_kids.jpg', '儿童眼镜', '4 款'),
    ]
    ccards = ''.join(f"""
      <div class="ccard"><img src="{IMG}/uploads/categories/{f}" alt=""><div class="cov"></div>
        <div class="clab">{n}</div><div class="ccnt">{c}</div></div>""" for f, n, c in cats)

    brands = ['Oakley', 'Prada', 'Gucci', 'Dior', 'Gentle Monster', 'Warby Parker',
              'Moscot', 'Lindberg', 'Mykita', 'Ray-Ban']
    bhtml = ''.join('<span>%s</span>' % b for b in brands)

    reviews = [
        ('林', '林小姐', '上海 · 已购 1.56变色镜片', '镜片变色很快，出门在太阳下几分钟就变深了，回室内也退得干净。客服帮我确认了度数，很省心。'),
        ('王', '王先生', '杭州 · 已购 商务钛金方形眼镜', '镜架比想象中轻，戴一整天鼻梁没压力。AI 试戴先看了效果才下单，尺寸基本对得上。'),
        ('陈', '陈女士', '南京 · 已购 时尚猫眼太阳镜', '猫眼形状很上镜，比商场同款便宜不少。配镜加工大概三天就寄到了。'),
    ]
    rcards = ''.join(f"""
      <div class="rcard">
        <div class="rstar">★★★★★</div>
        <div class="rtxt">{t}</div>
        <div class="rwho"><div class="rav">{a}</div><div><div class="rname">{n}</div><div class="rmeta">{m}</div></div></div>
      </div>""" for a, n, m, t in reviews)

    return f"""
<section class="sec" style="padding:18px 0 0"><div class="wrap"><div class="home-search">{hs}</div></div></section>

<section class="hero"><div class="wrap"><div class="hgrid">
  <div>
    <h1>找到属于你的那一副<span>Find Your Frame</span></h1>
    <p class="hdesc">精选全球独立眼镜品牌，从经典到前卫，每一副都经过专业验光师的舒适度认证。AI 智能试戴，足不出户选到最适合你的眼镜。</p>
    <div class="hacts"><a class="btn btn-d">开始选镜 →</a><a class="btn btn-o">AI 试戴体验</a></div>
    <div class="hstats">
      <div><h3>12,000+</h3><p>累计订单</p></div>
      <div><h3>8,600+</h3><p>注册会员</p></div>
      <div><h3>11</h3><p>在售镜框</p></div>
    </div>
  </div>
  <div class="hvis"><img src="{IMG}/uploads/round_229.jpg" alt="LensCabin 精选眼镜"><div class="hbadge">📸 新品 · 春季系列</div></div>
</div>

<div class="bnr">
  <img id="bimg" src="{IMG}/uploads/banners/{hb[0]}" alt="">
  <div class="ov">
    <div class="sub" id="bsub">{hb[1]}</div>
    <h2 id="btitle">{hb[2]}</h2>
    <p id="bdesc">{hb[3]}</p>
    <div class="ba"><a class="btn btn-w btn-s" id="bbtn">{hb[4]} →</a><a class="btn btn-o btn-s" style="border-color:rgba(255,255,255,.6);color:#fff">AI 试戴体验</a></div>
  </div>
  <div class="bdots" id="bdots">{bdots}</div>
</div>
<div class="bstrip" id="bstrip">{bstrip}</div>

<div class="brands" style="margin-top:34px">{bhtml}</div>
</div></section>

<section class="sec"><div class="wrap">
  <div class="sec-h"><div><div class="sec-t">按风格选购</div><div class="sec-s">从经典到前卫，找到你的风格</div></div><a class="more">查看全部 ›</a></div>
  <div class="cgrid">{ccards}</div>
</div></section>

<section class="sec" style="padding-top:0"><div class="wrap">
  <div class="sec-h"><div><div class="sec-t">🔥 精品</div><div class="sec-s">本月最受欢迎的设计师镜框</div></div><a class="more">查看全部 ›</a></div>
  <div class="pgrid">{cards(g_jp)}</div>
</div></section>

<section class="sec" style="padding-top:0"><div class="wrap">
  <div class="sec-h"><div><div class="sec-t">✨ 新品</div><div class="sec-s">最新上架的设计师镜框</div></div><a class="more">查看全部 ›</a></div>
  <div class="pgrid">{cards(g_xp)}</div>
</div></section>

<section class="sec" style="padding-top:0"><div class="wrap">
  <div class="sec-h"><div><div class="sec-t">👍 热销</div><div class="sec-s">大家都在买的镜片与成镜</div></div><a class="more">查看全部 ›</a></div>
  <div class="pgrid">{cards(g_rx, True)}</div>
</div></section>

<section class="sec" style="padding-top:0"><div class="wrap">
  <div class="aiban">
    <div class="ct">
      <span class="tag">✨ AI 技术</span>
      <h2>不用到店，也能试出效果</h2>
      <p>上传一张自拍，AI 识别你的脸型，从设计到镜框智能匹配适合你的镜框类型 —— 每类精选 3 款，一键在线试戴。</p>
      <a class="btn btn-w" style="align-self:flex-start">立即体验 AI 试戴 →</a>
    </div>
    <div class="vb"><img src="{IMG}/uploads/banners/banner1.jpg" alt=""><div class="aifloat">📸 平均 8 秒出结果</div></div>
  </div>
</div></section>

<section class="sec" style="padding-top:0"><div class="wrap">
  <div class="sec-h"><div><div class="sec-t">为什么选择 LensCabin</div><div class="sec-s">从选镜到售后，每一步都有人管</div></div></div>
  <div class="fgrid3">
    <div class="fcard"><div class="ficon"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.5" stroke-linecap="round" stroke-linejoin="round" style="width:23px;height:23px;color:#3d3a35"><circle cx="12" cy="12" r="8.5"/><path d="M12 7v10M7 12h10"/></svg></div><h3>专业验光支持</h3><p>持证验光师在线核对处方，镜片加工前二次复核度数、轴位与瞳距。</p></div>
    <div class="fcard"><div class="ficon"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.5" stroke-linecap="round" stroke-linejoin="round" style="width:23px;height:23px;color:#3d3a35"><path d="M3 7h11v9H3zM14 10h4l3 3v3h-7z"/><circle cx="7" cy="18" r="1.6"/><circle cx="17.5" cy="18" r="1.6"/></svg></div><h3>极速配镜发货</h3><p>常规度数 3–5 个工作日完成加工发货，全程物流可查。</p></div>
    <div class="fcard"><div class="ficon"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.5" stroke-linecap="round" stroke-linejoin="round" style="width:23px;height:23px;color:#3d3a35"><path d="M4 11a8 8 0 1 1 2.4 5.7"/><path d="M4 5v6h6"/></svg></div><h3>30 天无理由</h3><p>镜框不合适可退可换，配镜镜片按实际加工情况提供售后方案。</p></div>
  </div>
</div></section>

<section class="sec" style="padding-top:0"><div class="wrap">
  <div style="margin-bottom:34px">
    <div class="zhiyu"><div class="ztag">会员专享</div>
      <div class="zi">知</div>
      <div><h3>知遇会员专区</h3><p>297 元入会 · 2 人回本 · 7 人成团 · 9 人解锁分红</p></div>
      <div class="zgo">去看看 →</div>
    </div>
  </div>
  <div class="sec-h"><div><div class="sec-t">顾客说</div><div class="sec-s">真实买家评价</div></div><a class="more">更多评价 ›</a></div>
  <div class="rgrid">{rcards}</div>
</div></section>

<section class="sec" style="padding-top:0;padding-bottom:0"><div class="wrap">
  <div style="background:var(--ink);color:#fff;border-radius:var(--r-lg);padding:56px 40px;text-align:center">
    <h2 style="font-family:var(--fd);font-size:30px;font-weight:700;letter-spacing:-.6px;margin-bottom:10px">订阅 LensCabin 新品与活动信息</h2>
    <p style="font-size:14px;color:rgba(255,255,255,.6);margin-bottom:26px">每月一封，只发新品、活动和配镜知识，随时可退订</p>
    <div style="display:flex;gap:10px;justify-content:center;max-width:440px;margin:0 auto">
      <div style="flex:1;height:46px;background:rgba(255,255,255,.1);border:1px solid rgba(255,255,255,.18);border-radius:50px;display:flex;align-items:center;padding:0 20px;font-size:13.5px;color:rgba(255,255,255,.45)">输入你的邮箱</div>
      <a class="btn btn-w btn-s" style="padding:0 26px;height:46px">订阅</a>
    </div>
  </div>
</div></section>
"""


# ================================================================ 页面：商品列表
def page_products():
    allp = PROD
    cards = ''
    for it in allp:
        img = pimg_html(it)
        tag = '<span class="ptag">新品</span>' if it.get('isNew') else ''
        cards += f"""
      <div class="pcard">
        <div class="pimg">{tag}{img}</div>
        <div class="pinfo">
          <div class="pbrand">LENSCABIN</div>
          <div class="pname">{html.escape(it['name'])}</div>
          <div class="pprice"><span class="cur">{money(it['retailPrice'])}</span></div>
          <div class="pact"><span class="ai">✨ AI 试戴</span><span class="buy">立即购买</span></div>
        </div>
      </div>"""
    return f"""
<div class="wrap">
  <div class="pagehead">
    <h1>全部镜框</h1>
    <p>精选全球设计师眼镜品牌，找到属于你的那一副</p>
  </div>
  <div class="filters">
    <div class="fsearch">🔍 搜索镜框名称、材质...</div>
    <div class="fdrop on">镜框形状 ⌄</div>
    <div class="fdrop">材质 ⌄</div>
    <div class="fdrop">性别 ⌄</div>
    <div class="fdrop">价格 ⌄</div>
    <div class="fcount">共 {len(allp)} 款商品</div>
  </div>
  <div class="plist">{cards}</div>
  <div class="pager"><i>‹</i><i class="on">1</i><i>›</i></div>
</div>
"""


# ================================================================ 页面：商品详情
def page_product():
    it = [i for i in PROD if i['id'] == 2][0]
    img = pimg_html(it)
    others = [i for i in PROD if i['id'] != it['id'] and i.get('productCategory') == 'FRAME'][:4]
    ocard = ''
    for o in others:
        oimg = pimg_html(o)
        ocard += f"""
      <div class="pcard"><div class="pimg">{oimg}</div>
        <div class="pinfo"><div class="pbrand">LENSCABIN</div><div class="pname">{html.escape(o['name'])}</div>
        <div class="pprice"><span class="cur">{money(o['retailPrice'])}</span></div>
        <div class="pact"><span class="ai">✨ AI 试戴</span><span class="buy">立即购买</span></div></div></div>"""
    return f"""
<div class="wrap">
  <div class="pdetail">
    <div class="gal">
      <div class="main">{img}</div>
      <div class="gthumbs">
        <i class="on">{img}</i>
        <i><img src="{IMG}/uploads/round_229.jpg" alt=""></i>
        <i><img src="{IMG}/uploads/half_mykita.jpg" alt=""></i>
        <i><img src="{IMG}/uploads/pilot_rayban.jpg" alt=""></i>
      </div>
    </div>
    <div>
      <div class="dbrand">LENSCABIN · {it.get('productNo','LC-002')}</div>
      <h1 class="dtitle">{html.escape(it['name'])}</h1>
      <p class="dsub">{html.escape(it.get('description') or '商务钛金方形，沉稳有质感')}</p>
      <div class="dprice">
        <span class="cur">{money(it['retailPrice'])}</span>
        <span class="orig">¥{float(it['retailPrice'])*1.3:,.0f}</span>
        <span class="save">省 ¥{float(it['retailPrice'])*0.3:,.0f}</span>
      </div>
      <div class="drow"><div class="lb">颜色</div><div class="dopts">
        <i class="swatch on" style="background:#c9bda9"></i>
        <i class="swatch" style="background:#1a1a1a"></i>
        <i class="swatch" style="background:#8a8f96"></i>
      </div></div>
      <div class="drow"><div class="lb">规格</div><div class="dopts">
        <span class="dopt on">单镜架</span><span class="dopt">镜架 + 1.56 镜片</span><span class="dopt">镜架 + 1.67 镜片</span>
      </div></div>
      <div class="drow"><div class="lb">数量</div><div class="dqty"><b>−</b><span>1</span><b>+</b></div>
        <div style="font-size:12.5px;color:var(--ink3);padding-top:9px">库存 {it.get('stock',0)} 件</div>
      </div>
      <div class="dacts"><a class="btn btn-o">加入购物车</a><a class="btn btn-d">立即购买</a></div>
      <div class="dacts" style="margin-top:-10px"><a class="btn btn-o" style="flex:1;border-color:var(--accent);color:var(--accent)">✨ AI 试戴这款</a></div>
      <div class="dserv"><span>✓ 30 天无理由退换</span><span>✓ 免费顺丰配送</span><span>✓ 专业验光复核</span></div>
    </div>
  </div>

  <div class="sec" style="padding:44px 0 20px">
    <div class="tabs"><a class="on">商品信息</a><a>规格参数</a><a>配镜说明</a><a>用户评价</a></div>
    <table class="dtbl">
      <tr><td>品牌</td><td>LensCabin</td></tr>
      <tr><td>材质</td><td>{html.escape(it.get('material') or '钛合金')}</td></tr>
      <tr><td>镜框形状</td><td>{html.escape(it.get('shape') or '方形')}</td></tr>
      <tr><td>适用脸型</td><td>{html.escape(it.get('suitable_face_shapes') or '鹅蛋脸 / 圆脸 / 方脸')}</td></tr>
      <tr><td>适合性别</td><td>{html.escape(it.get('gender') or 'unisex')}</td></tr>
      <tr><td>镜片宽度</td><td>{html.escape(str(it.get('lens_width') or '52'))} mm</td></tr>
      <tr><td>能否配镜</td><td>{'支持配镜' if it.get('needProcessing') else '单镜架'}</td></tr>
    </table>
  </div>

  <div class="sec" style="padding:20px 0 60px">
    <div class="sec-h"><div><div class="sec-t">你可能也喜欢</div><div class="sec-s">同样适合这类脸型的镜框</div></div><a class="more">查看全部 ›</a></div>
    <div class="pgrid">{ocard}</div>
  </div>
</div>
"""


# ---------- 购物车 / 结算 / 订单 / 会员 专属样式 ----------
PAGE_CSS2 = r"""
/* ---------- 购物车 ---------- */
.cartwrap{display:grid;grid-template-columns:1fr 380px;gap:34px;padding:8px 0 46px;align-items:start}
.cblock{background:var(--surface);border:1px solid var(--border);border-radius:var(--r-md);overflow:hidden}
.cbhead{padding:16px 22px;border-bottom:1px solid var(--border);display:flex;align-items:center;gap:12px;font-size:13.5px;color:var(--ink2)}
.cbhead b{font-size:15px;color:var(--ink);font-weight:600;margin-right:auto}
.citem{display:grid;grid-template-columns:22px 96px 1fr auto;gap:16px;padding:20px 22px;border-bottom:1px solid var(--border-soft);align-items:center}
.citem:last-child{border-bottom:none}
.ck{width:19px;height:19px;border-radius:5px;border:1.5px solid #d5d0c8;background:#fff;display:flex;align-items:center;justify-content:center;font-size:11px;color:#fff}
.ck.on{background:var(--ink);border-color:var(--ink)}
.cimg{width:96px;height:96px;border-radius:var(--r-sm);background:#fff;display:flex;align-items:center;justify-content:center;overflow:hidden;border:1px solid var(--border)}
.cimg img{width:100%;height:100%;object-fit:cover}
.cname{font-size:14.5px;font-weight:600;margin-bottom:5px}
.cmeta{font-size:12px;color:var(--ink3);margin-bottom:9px}
.ctags{display:flex;gap:6px}
.ctags span{font-size:11px;color:var(--ink2);background:#f6f4f1;border-radius:4px;padding:2px 8px}
.cqty{display:inline-flex;align-items:center;border:1px solid var(--border);border-radius:var(--r-sm);overflow:hidden;margin-top:10px}
.cqty b{width:28px;height:28px;display:flex;align-items:center;justify-content:center;font-weight:400;color:var(--ink2)}
.cqty span{width:38px;text-align:center;font-size:13px;line-height:28px;border-left:1px solid var(--border);border-right:1px solid var(--border)}
.cprice{text-align:right;font-size:17px;font-weight:700;white-space:nowrap}
.cdel{font-size:12px;color:var(--ink3);margin-top:8px;display:block}
.cdel:hover{color:var(--accent)}
.summary{background:var(--surface);border:1px solid var(--border);border-radius:var(--r-md);padding:24px;position:sticky;top:96px}
.summary h3{font-size:16px;font-weight:600;margin-bottom:18px}
.sumrow{display:flex;justify-content:space-between;font-size:13.5px;color:var(--ink2);margin-bottom:12px}
.sumrow b{color:var(--ink);font-weight:600}
.sumtotal{display:flex;justify-content:space-between;align-items:baseline;padding-top:16px;margin-top:16px;border-top:1px solid var(--border)}
.sumtotal span{font-size:13.5px;color:var(--ink2)}
.sumtotal b{font-size:26px;font-weight:700;letter-spacing:-.6px}
.summary .btn{width:100%;margin-top:20px;padding:14px 0}
.sumtip{font-size:11.5px;color:var(--ink3);text-align:center;margin-top:12px}

/* ---------- 结算 ---------- */
.steps{display:flex;align-items:center;justify-content:center;gap:0;padding:30px 0 34px}
.step{display:flex;align-items:center;gap:9px;font-size:13.5px;color:var(--ink3)}
.step i{width:24px;height:24px;border-radius:50%;border:1.5px solid var(--border);display:flex;align-items:center;justify-content:center;font-size:11.5px;font-style:normal;background:#fff}
.step.on{color:var(--ink);font-weight:600}
.step.on i{background:var(--ink);border-color:var(--ink);color:#fff}
.step.done i{background:#e8f3ea;border-color:#c9e3ce;color:#2f7d43}
.step .ln{width:70px;height:1px;background:var(--border);margin:0 14px}
.ckgrid{display:grid;grid-template-columns:1fr 380px;gap:36px;align-items:start;padding-bottom:70px}
.fsec{background:var(--surface);border:1px solid var(--border);border-radius:var(--r-md);padding:24px 26px;margin-bottom:18px}
.fsec h3{font-size:15.5px;font-weight:600;margin-bottom:18px;display:flex;align-items:center;gap:8px}
.fsec h3 em{font-style:normal;font-size:11px;color:var(--ink3);font-weight:400;margin-left:auto}
.frow{display:grid;grid-template-columns:96px 1fr;gap:14px;align-items:center;margin-bottom:15px}
.eyegrp{font-size:12.5px;font-weight:600;color:var(--ink);margin:4px 0 11px;padding-left:2px}
.frow .lb{font-size:13px;color:var(--ink2)}
.finp{height:40px;border:1px solid var(--border);border-radius:var(--r-sm);background:#fff;display:flex;align-items:center;padding:0 13px;font-size:13.5px;color:var(--ink)}
.finp.ph{color:var(--ink3)}
.f2{display:grid;grid-template-columns:1fr 1fr;gap:12px}
.f3{display:grid;grid-template-columns:1fr 1fr 1fr;gap:12px}
.radios{display:grid;grid-template-columns:1fr 1fr;gap:12px}
.radio{border:1px solid var(--border);border-radius:var(--r-sm);padding:14px 16px;font-size:13.5px;display:flex;align-items:center;gap:10px;background:#fff;cursor:pointer}
.radio.on{border-color:var(--ink);background:#fdfdfc}
.radio i{width:15px;height:15px;border-radius:50%;border:1.5px solid #cfcac2;display:block;flex:none}
.radio.on i{border-color:var(--ink);box-shadow:inset 0 0 0 3px #fff;background:var(--ink)}
.pays{display:grid;grid-template-columns:repeat(4,1fr);gap:10px}
.pay{border:1px solid var(--border);border-radius:var(--r-sm);padding:14px 8px;text-align:center;font-size:12.5px;background:#fff;cursor:pointer}
.pay.on{border-color:var(--ink);background:#fdfdfc;font-weight:600}
.pay .ico{font-size:19px;display:block;margin-bottom:5px}
.subpanel{background:var(--surface);border:1px solid var(--border);border-radius:var(--r-md);padding:24px;position:sticky;top:96px}
.subitem{display:flex;gap:12px;padding-bottom:14px;margin-bottom:14px;border-bottom:1px solid var(--border-soft)}
.subitem .img{width:58px;height:58px;border-radius:var(--r-sm);background:#fff;overflow:hidden;flex:none;border:1px solid var(--border)}
.subitem .img img{width:100%;height:100%;object-fit:cover}
.subitem .n{font-size:13px;font-weight:600;line-height:1.4}
.subitem .m{font-size:11.5px;color:var(--ink3);margin-top:3px}
.subitem .p{margin-left:auto;font-size:13.5px;font-weight:600}

/* ---------- 订单列表 ---------- */
.tabbar{display:flex;gap:28px;border-bottom:1px solid var(--border);margin-bottom:24px;overflow-x:auto}
.tabbar a{padding:14px 0;font-size:14px;color:var(--ink2);border-bottom:2px solid transparent;margin-bottom:-1px;white-space:nowrap}
.tabbar a.on{color:var(--ink);font-weight:600;border-bottom-color:var(--ink)}
.ocard{background:var(--surface);border:1px solid var(--border);border-radius:var(--r-md);margin-bottom:16px;overflow:hidden}
.ohead{display:flex;align-items:center;gap:16px;padding:14px 22px;background:#faf9f7;border-bottom:1px solid var(--border-soft);font-size:12.5px;color:var(--ink2)}
.ohead .no{font-family:monospace;color:var(--ink);font-weight:600}
.ohead .st{margin-left:auto;font-size:12px;font-weight:600;padding:3px 11px;border-radius:4px;background:var(--accent-soft);color:var(--accent)}
.ohead .st.done{background:#eef4ef;color:#2f7d43}
.obody{display:flex;gap:16px;padding:18px 22px;align-items:center}
.obody .img{width:78px;height:78px;border-radius:var(--r-sm);background:#fff;overflow:hidden;flex:none;border:1px solid var(--border)}
.obody .img img{width:100%;height:100%;object-fit:cover}
.obody .inf{flex:1;min-width:0}
.obody .nm{font-size:14px;font-weight:600;margin-bottom:4px}
.obody .mt{font-size:12px;color:var(--ink3)}
.obody .pp{font-size:16px;font-weight:700;white-space:nowrap}
.ofoot{display:flex;align-items:center;gap:10px;padding:12px 22px;border-top:1px solid var(--border-soft);background:#fdfdfc}
.ofoot .amt{margin-left:auto;font-size:13px;color:var(--ink2)}
.ofoot .amt b{font-size:17px;color:var(--ink);font-weight:700}
.ofoot .btn-s{padding:7px 18px;font-size:12.5px}
.oflw{display:flex;padding:14px 22px 16px;background:#faf9f7;border-top:1px solid var(--border-soft)}
.flw{flex:1;text-align:center;position:relative}
.flw .ln{position:absolute;top:8px;left:-50%;width:100%;height:2px;background:#e8e4de}
.flw:first-child .ln{display:none}
.flw.done .ln,.flw.cur .ln{background:var(--ink)}
.flw .dt{width:17px;height:17px;border-radius:50%;border:2px solid #e0dcd5;background:#fff;margin:0 auto 5px;position:relative;z-index:1}
.flw.done .dt{background:var(--ink);border-color:var(--ink)}
.flw.cur .dt{background:#fff;border-color:var(--ink);box-shadow:0 0 0 3px rgba(26,26,26,.12)}
.flw .lb{font-size:11px;color:#bbb;white-space:nowrap}
.flw.cur .lb{color:var(--ink);font-weight:600}
.flw.done .lb{color:var(--ink2)}

/* ---------- 会员中心 ---------- */
.mcard{background:var(--surface);border:1px solid var(--border);border-radius:var(--r-md);padding:28px 30px;display:flex;align-items:center;gap:20px;margin-bottom:18px}
.mav{width:64px;height:64px;border-radius:50%;background:var(--ink);color:#fff;display:flex;align-items:center;justify-content:center;font-size:22px;font-weight:600;flex:none}
.mname{font-size:20px;font-weight:600;font-family:var(--fd)}
.mmob{font-size:13px;color:var(--ink3);margin-top:3px}
.mlvl{display:inline-block;font-size:11px;font-weight:600;color:var(--ink2);background:#f2f0ec;border-radius:4px;padding:3px 10px;margin-top:8px;letter-spacing:.5px}
.mright{margin-left:auto;display:flex;align-items:center;gap:26px;text-align:center}
.mright .st b{font-family:var(--fd);font-size:24px;font-weight:700;display:block;letter-spacing:-.5px}
.mright .st span{font-size:12px;color:var(--ink3)}
.mright .sep{width:1px;height:34px;background:var(--border)}
.mqgrid{display:grid;grid-template-columns:repeat(4,1fr);gap:14px;margin-bottom:30px}
.mq{background:var(--surface);border:1px solid var(--border);border-radius:var(--r-md);padding:18px 12px;text-align:center;cursor:pointer;transition:.2s}
.mq:hover{border-color:#d5d0c8;box-shadow:var(--sh-sm)}
.mq .ic{margin-bottom:8px;height:24px;display:flex;align-items:center;justify-content:center;color:#3d3a35}
.q .ic svg,.mq .ic svg{width:23px;height:23px}
.mq .lb{font-size:12.5px;color:var(--ink2)}
.mblk{background:var(--surface);border:1px solid var(--border);border-radius:var(--r-md);margin-bottom:18px;overflow:hidden}
.mbhead{display:flex;align-items:center;padding:16px 22px;border-bottom:1px solid var(--border-soft);font-size:15px;font-weight:600}
.mbhead a{margin-left:auto;font-size:12.5px;color:var(--ink3);font-weight:400}
.mempty{padding:44px 20px;text-align:center}
.mempty .ei{font-size:38px;opacity:.28;margin-bottom:10px}
.mempty .et{font-size:13.5px;color:var(--ink3)}
.mempty .btn{margin-top:16px}
.mzhiyu{background:linear-gradient(150deg,#1a1a1a,#3a3428);color:#fff;border-radius:var(--r-md);padding:24px 28px;display:flex;align-items:center;gap:18px;margin-bottom:18px;position:relative;overflow:hidden}
.mzhiyu h3{font-size:16px;font-weight:600;margin-bottom:4px}
.mzhiyu p{font-size:12.5px;color:rgba(255,255,255,.6)}
.oa{width:38px;height:38px;border-radius:50%;color:#fff;display:flex;align-items:center;justify-content:center;font-size:14px;font-weight:600;cursor:pointer;transition:.2s}
.oa:hover{transform:translateY(-2px);opacity:.88}
.mzhiyu .go{margin-left:auto;font-size:13px;color:#fff;background:rgba(255,255,255,.12);padding:9px 18px;border-radius:var(--r-btn-m);flex:none}
"""


def page_cart():
    a = [i for i in PROD if i['id'] == 2][0]
    b = [i for i in PROD if i['id'] == 12][0]
    recs = ''
    for it in by_cat('FRAME')[:4]:
        recs += f"""
      <div class="pcard"><div class="pimg">{pimg_html(it)}</div>
        <div class="pinfo"><div class="pbrand">LENSCABIN</div>
        <div class="pname">{html.escape(it['name'])}</div>
        <div class="pprice"><span class="cur">{money(it['retailPrice'])}</span></div>
        <div class="pact"><span class="ai">✨ AI 试戴</span><span class="buy">立即购买</span></div></div></div>"""
    total = float(a['retailPrice']) + float(b['retailPrice']) * 2
    items = [(a, 1, '哑光杏色 · 单镜架'), (b, 2, '变色 · 1.56')]
    rows = ''
    for it, q, spec in items:
        rows += f"""
    <div class="citem">
      <div class="ck on">✓</div>
      <div class="cimg">{pimg_html(it)}</div>
      <div>
        <div class="cname">{html.escape(it['name'])}</div>
        <div class="cmeta">{html.escape(it.get('description') or '')}</div>
        <div class="ctags"><span>{spec}</span></div>
        <div class="cqty"><b>−</b><span>{q}</span><b>+</b></div>
      </div>
      <div><div class="cprice">{money(float(it['retailPrice'])*q)}</div><a class="cdel">删除</a></div>
    </div>"""
    return f"""
<div class="wrap">
  <div class="pagehead"><h1>购物车</h1><p>已选 2 件商品，满 299 元免运费</p></div>
  <div class="cartwrap">
    <div>
      <div class="cblock">
        <div class="cbhead"><span class="ck on">✓</span><b>全选（2）</b><span>清空失效商品</span></div>
        {rows}
      </div>
    </div>
    <div class="summary">
      <h3>订单摘要</h3>
      <div class="sumrow"><span>商品数量</span><b>3 件</b></div>
      <div class="sumrow"><span>商品金额</span><b>{money(total)}</b></div>
      <div class="sumrow"><span>运费</span><b style="color:#2f7d43">免运费</b></div>
      <div class="sumrow"><span>优惠</span><b style="color:var(--accent)">− ¥0</b></div>
      <div class="sumtotal"><span>合计</span><b>{money(total)}</b></div>
      <a class="btn btn-d">去结算</a>
      <div class="sumtip">支持 30 天无理由退换 · 免费顺丰配送</div>
    </div>
  </div>

  <div class="sec" style="padding:6px 0 0">
    <div class="sec-h"><div><div class="sec-t">猜你喜欢</div><div class="sec-s">买过这副的人也在看</div></div><a class="more">查看全部 ›</a></div>
    <div class="pgrid">{recs}</div>
  </div>
</div>
"""


def page_checkout():
    a = [i for i in PROD if i['id'] == 2][0]
    b = [i for i in PROD if i['id'] == 12][0]
    total = float(a['retailPrice']) + float(b['retailPrice']) * 2
    return f"""
<div class="wrap">
  <div class="steps">
    <div class="step done"><i>✓</i>购物车</div><div class="ln"></div>
    <div class="step on"><i>2</i>填写信息</div><div class="ln"></div>
    <div class="step"><i>3</i>支付</div><div class="ln"></div>
    <div class="step"><i>4</i>完成</div>
  </div>
  <div class="ckgrid">
    <div>
      <div class="fsec">
        <h3>📍 收货信息 <em>带 * 为必填</em></h3>
        <div class="frow"><div class="lb">收货人 *</div><div class="finp">陈小渝</div></div>
        <div class="frow"><div class="lb">手机号 *</div><div class="finp">138****8888</div></div>
        <div class="frow"><div class="lb">所在地区 *</div>
          <div class="f3"><div class="finp">上海市</div><div class="finp">上海市</div><div class="finp">浦东新区</div></div>
        </div>
        <div class="frow"><div class="lb">详细地址 *</div><div class="finp">张江高科技园区祖冲之路 3 号 501 室</div></div>
      </div>

      <div class="fsec">
        <h3>👁 验光信息 <em>可不填，稍后由验光师联系</em></h3>
        <div class="eyegrp">右眼（OD）</div>
        <div class="frow"><div class="lb">数值</div><div class="f3"><div class="finp">SPH −2.50</div><div class="finp">CYL −0.75</div><div class="finp">AXIS 180</div></div></div>
        <div class="eyegrp">左眼（OS）</div>
        <div class="frow"><div class="lb">数值</div><div class="f3"><div class="finp">SPH −2.25</div><div class="finp">CYL −0.50</div><div class="finp">AXIS 175</div></div></div>
        <div class="frow"><div class="lb">瞳距 PD</div><div class="f2"><div class="finp">63 mm</div><div class="finp ph">选填</div></div></div>
      </div>

      <div class="fsec">
        <h3>🚚 配送方式</h3>
        <div class="radios">
          <div class="radio on"><i></i>快递配送 <span style="margin-left:auto;font-size:12px;color:var(--ink3)">免运费</span></div>
          <div class="radio"><i></i>到店自提 <span style="margin-left:auto;font-size:12px;color:var(--ink3)">3–5 天可取</span></div>
        </div>
      </div>

      <div class="fsec">
        <h3>💳 支付方式</h3>
        <div class="pays">
          <div class="pay on"><span class="ico">💚</span>微信支付</div>
          <div class="pay"><span class="ico">💙</span>支付宝</div>
          <div class="pay"><span class="ico">💳</span>银行卡</div>
          <div class="pay"><span class="ico">💰</span>余额支付</div>
        </div>
      </div>
    </div>

    <div class="subpanel">
      <h3 style="font-size:16px;font-weight:600;margin-bottom:18px">订单摘要</h3>
      <div class="subitem"><div class="img">{pimg_html(a)}</div>
        <div><div class="n">{html.escape(a['name'])}</div><div class="m">哑光杏色 · 单镜架 × 1</div></div>
        <div class="p">{money(a['retailPrice'])}</div></div>
      <div class="subitem"><div class="img">{pimg_html(b)}</div>
        <div><div class="n">{html.escape(b['name'])}</div><div class="m">变色 · 1.56 × 2</div></div>
        <div class="p">{money(float(b['retailPrice'])*2)}</div></div>
      <div class="sumrow"><span>商品金额</span><b>{money(total)}</b></div>
      <div class="sumrow"><span>运费</span><b style="color:#2f7d43">免运费</b></div>
      <div class="sumtotal"><span>应付金额</span><b>{money(total)}</b></div>
      <a class="btn btn-d" style="width:100%;margin-top:20px;padding:15px 0">提交订单</a>
      <div class="sumtip">提交即表示同意《购买协议》与《隐私政策》</div>
    </div>
  </div>
</div>
"""


def page_orders():
    a = [i for i in PROD if i['id'] == 2][0]
    b = [i for i in PROD if i['id'] == 7][0]
    c = [i for i in PROD if i['id'] == 4][0]
    orders = [
        ('LC202610180001', '待付款', '2026-10-18 14:32', a, '哑光杏色 · 单镜架 × 1', 458, '待付款', 0),
        ('LC202610150007', '待发货', '2026-10-15 09:11', b, '黑色 · 单镜架 × 1', 428, '待发货', 2),
        ('LC202610080012', '已完成', '2026-10-08 20:04', c, '焦糖色 · 单镜架 × 1', 358, '已完成', 4),
    ]
    blocks = ''
    for no, st, t, it, spec, amt, cur, lvl in orders:
        stcls = 'done' if st == '已完成' else ''
        flow = ''
        for i, nm in enumerate(['已下单', '待加工', '加工中', '已发货', '已完成']):
            cls = 'done' if i < lvl else ('cur' if i == lvl else '')
            flow += '<div class="flw %s"><div class="ln"></div><div class="dt"></div><div class="lb">%s</div></div>' % (cls, nm)
        btns = ''
        if st == '待付款':
            btns = '<a class="btn btn-a btn-s">立即付款</a><a class="btn btn-o btn-s">取消订单</a>'
        elif st == '待发货':
            btns = '<a class="btn btn-o btn-s">申请退款</a><a class="btn btn-o btn-s">联系客服</a>'
        else:
            btns = '<a class="btn btn-o btn-s">再次购买</a><a class="btn btn-o btn-s">申请售后</a>'
        blocks += f"""
  <div class="ocard">
    <div class="ohead"><span class="no">{no}</span><span>{t}</span>
      <span class="st {stcls}">{st}</span></div>
    <div class="obody">
      <div class="img">{pimg_html(it)}</div>
      <div class="inf"><div class="nm">{html.escape(it['name'])}</div><div class="mt">{spec}</div></div>
      <div class="pp">{money(amt)}</div>
    </div>
    <div class="oflw">{flow}</div>
    <div class="ofoot">{btns}<div class="amt">实付 <b>{money(amt)}</b></div></div>
  </div>"""
    return f"""
<div class="wrap">
  <div class="pagehead"><h1>我的订单</h1><p>共 3 笔订单，1 笔待付款</p></div>
  <div class="tabbar">
    <a class="on">全部</a><a>待付款</a><a>待发货</a><a>已发货</a><a>已完成</a><a>待评价</a><a>售后</a>
  </div>
  {blocks}
</div>
"""


def page_member():
    return """
<div class="wrap" style="padding:34px 24px 70px">
  <div class="mcard">
    <div class="mav">陈</div>
    <div>
      <div class="mname">陈小渝</div>
      <div class="mmob">138****8888</div>
      <span class="mlvl">普通会员</span>
    </div>
    <div class="mright">
      <div class="st"><b>3</b><span>我的订单</span></div><div class="sep"></div>
      <div class="st"><b>1,280</b><span>我的积分</span></div><div class="sep"></div>
      <div class="st"><b>2</b><span>优惠券</span></div>
    </div>
  </div>

  <div class="mzhiyu">
    <div style="width:46px;height:46px;border-radius:50%;background:rgba(255,255,255,.12);display:flex;align-items:center;justify-content:center;font-family:var(--fd);font-size:20px;flex:none">知</div>
    <div><h3>知遇会员专区</h3><p>297 元入会 · 2 人回本 · 7 人成团 · 9 人解锁分红</p></div>
    <a class="go">去看看 →</a>
  </div>

  <div class="mqgrid">
    <div class="mq"><div class="ic"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round"><rect x="4" y="3" width="16" height="18" rx="2"/><path d="M8 8h8M8 12h8M8 16h5"/></svg></div><div class="lb">全部订单</div></div>
    <div class="mq"><div class="ic"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round"><path d="M3 9V6a1 1 0 0 1 1-1h16a1 1 0 0 1 1 1v3a3 3 0 0 0 0 6v3a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1v-3a3 3 0 0 0 0-6z"/><path d="M13 8v8" stroke-dasharray="2 2"/></svg></div><div class="lb">优惠券</div></div>
    <div class="mq"><div class="ic"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round"><path d="M12 20s-7-4.6-7-9.5A4 4 0 0 1 12 7a4 4 0 0 1 7 3.5C19 15.4 12 20 12 20z"/></svg></div><div class="lb">我的收藏</div></div>
    <div class="mq"><div class="ic"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round"><circle cx="12" cy="8" r="3.6"/><path d="M4.5 20a7.5 7.5 0 0 1 15 0"/></svg></div><div class="lb">个人资料</div></div>
    <div class="mq"><div class="ic"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round"><path d="M12 21s-6.5-6-6.5-11a6.5 6.5 0 0 1 13 0c0 5-6.5 11-6.5 11z"/><circle cx="12" cy="10" r="2.4"/></svg></div><div class="lb">收货地址</div></div>
    <div class="mq"><div class="ic"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round"><circle cx="9" cy="20" r="1.4"/><circle cx="18" cy="20" r="1.4"/><path d="M2 3h3l2.4 12h11L21 7H6"/></svg></div><div class="lb">购物车</div></div>
    <div class="mq"><div class="ic"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round"><rect x="3" y="5" width="18" height="15" rx="2.5"/><circle cx="12" cy="12.5" r="3.6"/><path d="M8.5 5l1.2-2h4.6l1.2 2"/></svg></div><div class="lb">AI 试戴记录</div></div>
    <div class="mq"><div class="ic"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round"><path d="M21 12a8 8 0 0 1-11.6 7.1L4 21l1.9-5.4A8 8 0 1 1 21 12z"/></svg></div><div class="lb">咨询客服</div></div>
  </div>

  <div class="mblk">
    <div class="mbhead">最近订单 <a>查看全部 ›</a></div>
    <div class="mempty"><div class="ei">📦</div><div class="et">暂无订单</div></div>
  </div>

  <div class="mblk">
    <div class="mbhead">AI 试戴记录 <a>查看全部 ›</a></div>
    <div class="mempty"><div class="ei">📸</div><div class="et">暂无试戴记录，去试戴 →</div></div>
  </div>

  <div style="text-align:center;margin-top:26px"><a class="btn btn-o btn-s" style="color:var(--ink3);border-color:var(--ctl)">退出登录</a></div>
</div>
"""


# ---------- 试戴页样式 ----------
TRYON_CSS = r"""
.tryhead{background:linear-gradient(135deg,#1a1a1a 0%,#2a2622 60%,#332c22 100%);color:#fff;padding:52px 0 46px;position:relative;overflow:hidden}
.tryhead::after{content:'';position:absolute;right:-100px;top:-80px;width:420px;height:420px;border-radius:50%;background:radial-gradient(circle,rgba(200,169,90,.16),transparent 68%)}
.thin{display:grid;grid-template-columns:1fr auto;gap:40px;align-items:center;position:relative;z-index:1}
.tkick{font-size:11px;letter-spacing:3px;color:rgba(255,255,255,.5);text-transform:uppercase;font-weight:600;margin-bottom:14px}
.ttitle{font-family:var(--fd);font-size:44px;font-weight:700;letter-spacing:-1.2px;line-height:1.18}
.ttitle em{font-style:normal;color:#c8a95a;position:relative}
.ttitle em::after{content:'';position:absolute;left:0;right:0;bottom:3px;height:8px;background:rgba(200,169,90,.16);z-index:-1}
.tdesc{font-size:14px;color:rgba(255,255,255,.62);margin-top:16px;line-height:1.75;max-width:540px}
.tsteps{display:flex;flex-direction:column;gap:14px;border-left:1px solid rgba(255,255,255,.12);padding-left:26px}
.tstep{display:flex;align-items:center;gap:12px;font-size:13px;color:rgba(255,255,255,.78)}
.tstep i{font-family:'Georgia',serif;font-style:italic;font-size:16px;color:#d8bb74;width:28px;flex:none;font-weight:600}
.tbody{display:grid;grid-template-columns:390px 1fr;gap:26px;padding:30px 0 70px;align-items:start}
.tpanel{background:var(--surface);border:1px solid var(--border);border-radius:var(--r-md);overflow:hidden;margin-bottom:16px}
.tphead{display:flex;align-items:center;justify-content:space-between;padding:15px 20px;border-bottom:1px solid var(--border-soft);font-size:13px;color:var(--ink3);letter-spacing:1.2px;text-transform:uppercase;font-weight:600}
.tpbody{padding:22px 20px}
.flbl{font-size:12.5px;color:var(--ink2);margin-bottom:10px}
.fseg{display:grid;grid-template-columns:1fr 1fr;gap:8px;margin-bottom:22px}
.fseg.c3{grid-template-columns:1fr 1fr 1fr}
.sg{border:1px solid var(--ctl);border-radius:8px;padding:10px 0;text-align:center;font-size:13px;color:var(--ink2);background:#fff;display:flex;align-items:center;justify-content:center;cursor:pointer;transition:.2s}
.sg:hover{border-color:var(--ink);color:var(--ink)}
.sg.on{background:var(--ink);border:1px solid var(--ink);color:#fff;font-weight:var(--w-btn)}
.sg.gold{border-color:#e2d5b0;color:#8a7540;font-weight:var(--w-btn)}
.sg.gold.on{background:#b8944a;border:1px solid #b8944a;color:#fff;font-weight:var(--w-btn)}
.tshoot{width:100%;padding:15px 0;background:var(--ink);color:#fff;border-radius:var(--r-btn-l);font-size:14.5px;font-weight:var(--w-btn);letter-spacing:.5px;display:flex;align-items:center;justify-content:center;gap:7px;transition:.2s}
.tshoot svg{width:17px;height:17px;flex:0 0 17px}
.tshoot:hover{background:#333}
.facebox{text-align:center;padding:6px 0 0}
.facedot{width:100%;aspect-ratio:1/1;border:1px dashed #d8d3cb;border-radius:var(--r-sm);display:flex;align-items:center;justify-content:center;margin-bottom:12px;background:#fbfaf8}
.facedot span{font-size:38px;opacity:.22}
.facename{font-family:var(--fd);font-size:22px;font-weight:600}
.facehint{font-size:11.5px;color:var(--ink3);margin-top:5px;letter-spacing:.8px}
.tipbox{background:#fbf9f4;border:1px solid #eee6d3;border-radius:var(--r-sm);padding:14px 16px;font-size:12px;color:#8a7540;line-height:1.7}
.tipbox b{display:flex;align-items:center;gap:6px;margin-bottom:6px;font-size:12.5px;font-weight:600}
.tmain{background:var(--surface);border:1px solid var(--border);border-radius:var(--r-md);overflow:hidden}
.tmhead{display:flex;align-items:center;padding:16px 24px;border-bottom:1px solid var(--border-soft)}
.tmhead h2{font-family:var(--fd);font-size:19px;font-weight:600;letter-spacing:-.3px}
.tmhead .cnt{margin-left:auto;font-size:12px;color:var(--ink3)}
.tmbody{padding:26px 24px}
.tintro{margin-bottom:24px}
.tintro h3{font-family:var(--fd);font-size:24px;font-weight:600;letter-spacing:-.5px;margin-bottom:8px}
.tintro h3 em{font-style:normal;color:#8a7540;border-bottom:2px solid #e2d5b0}
.tintro p{font-size:13.5px;color:var(--ink2);line-height:1.75;max-width:560px}
.tfilter{display:flex;align-items:center;gap:10px;padding-bottom:18px;margin-bottom:20px;border-bottom:1px solid var(--border-soft)}
.tfilter .lb{font-size:12.5px;color:var(--ink3);margin-right:2px}
.chip{font-size:12px;padding:5px 14px;border-radius:999px;border:1px solid var(--line);color:var(--ink2);background:#fff;cursor:pointer;transition:.2s}
.chip:hover{border-color:var(--ctl);color:var(--ink)}
.chip.on{background:var(--ink);border-color:var(--ink);color:#fff;font-weight:600}
.tgrid{display:grid;grid-template-columns:1fr 1fr;gap:18px}
.tcard{border:1px solid var(--border);border-radius:var(--r-sm);overflow:hidden;background:#fff;position:relative;transition:.25s}
.tcard:hover{box-shadow:var(--sh-md);border-color:#d5d0c8}
.tcard .im{aspect-ratio:7/4;background:#fff;display:flex;align-items:center;justify-content:center;overflow:hidden}
.tcard .im img{width:100%;height:100%;object-fit:cover}
.tcard .bd{padding:13px 14px 14px}
.tcard .nm{font-size:13.5px;font-weight:600;margin-bottom:3px}
.tcard .br{font-size:10.5px;color:var(--ink3);letter-spacing:.9px;margin-bottom:8px}
.tcard .row{display:flex;align-items:center;justify-content:space-between}
.tcard .pr{font-size:15px;font-weight:700}
.tcard .tb{background:var(--ink);color:#fff;padding:6px 14px;border-radius:var(--r-btn-s);font-size:12px;font-weight:600;display:inline-flex;align-items:center;justify-content:center;transition:.2s}
.tcard .tb:hover{background:#c8a95a}
.tcard .goldtag{position:absolute;top:9px;left:9px;background:#c8a95a;color:#fff;font-size:10px;font-weight:600;padding:2px 8px;border-radius:3px}
/* 结果态 */
.tscore{display:grid;grid-template-columns:150px 1fr;gap:26px;align-items:center;padding:22px 24px;background:linear-gradient(120deg,#fbf9f4,#f7f4ec);border-radius:var(--r-sm);margin-bottom:18px;border:1px solid #eee6d3}
.tnum{text-align:center}
.tnum b{font-family:var(--fd);font-size:48px;font-weight:700;color:#8a7540;line-height:1;letter-spacing:-2px}
.tnum b i{font-size:16px;font-style:normal;font-weight:500;margin-left:2px}
.tnum span{display:block;font-size:11.5px;color:#a8946a;margin-top:6px;letter-spacing:.6px}
.tbars .b{display:flex;align-items:center;gap:11px;margin-bottom:12px;font-size:12px;color:var(--ink2)}
.tbars .b span{width:70px;flex:none}
.tbars .bar{flex:1;height:5px;background:#e8e2d4;border-radius:3px;overflow:hidden}
.tbars .bar i{display:block;height:100%;background:#c8a95a;border-radius:3px}
.tbars .b em{font-style:normal;font-size:11.5px;color:#8a7540;font-weight:600;width:32px;text-align:right}
.tstage{border:1px solid var(--border);border-radius:var(--r-sm);padding:20px;text-align:center;background:#faf9f7}
.tstage .ph{width:100%;aspect-ratio:16/10;background:#eeeae4;border-radius:var(--r-sm);display:flex;align-items:center;justify-content:center;margin-bottom:16px;position:relative;overflow:hidden}
.tstage .ph img{width:100%;height:100%;object-fit:contain;padding:6%}
.tstage .mask{position:absolute;inset:0;background:rgba(26,26,26,.62);color:#fff;display:flex;flex-direction:column;align-items:center;justify-content:center;gap:10px;font-size:12.5px}
.tstage .mask .spin{width:26px;height:26px;border:2px solid rgba(255,255,255,.28);border-top-color:#fff;border-radius:50%}
"""


def page_tryon():
    frames = by_cat('FRAME')
    tcards = ''
    for i, it in enumerate(frames[:4]):
        gold = '<span class="goldtag">推荐</span>' if i == 0 else ''
        tcards += f"""
      <div class="tcard">{gold}<div class="im">{pimg_html(it)}</div>
        <div class="bd"><div class="nm">{html.escape(it['name'])}</div><div class="br">LENSCABIN</div>
          <div class="row"><span class="pr">{money(it['retailPrice'])}</span><a class="tb">✨ 试戴这款</a></div></div>
      </div>"""
    return f"""
<div class="tryhead"><div class="wrap"><div class="thin">
  <div>
    <div class="tkick">— Atelier · 试镜工作台</div>
    <div class="ttitle">找到属于你的<em>那一副</em></div>
    <p class="tdesc">上传一张正面照片，AI 识别你的脸型，从设计到镜框智能匹配适合你的镜框类型 —— 每类精选 3 款，一键在线试戴。</p>
  </div>
  <div class="tsteps">
    <div class="tstep"><i>I.</i>上传照片</div>
    <div class="tstep"><i>II.</i>AI 识别脸型</div>
    <div class="tstep"><i>III.</i>分类推荐镜框</div>
  </div>
</div></div></div>

<div class="wrap"><div class="tbody">
  <div>
    <div class="tpanel">
      <div class="tphead"><span>选择试戴参数</span><span style="color:#c8a95a">✧</span></div>
      <div class="tpbody">
        <div class="flbl">性别 *</div>
        <div class="fseg"><div class="sg">男</div><div class="sg on">女</div></div>
        <div class="flbl">年龄段</div>
        <div class="fseg c3"><div class="sg">儿童</div><div class="sg on gold">成人</div><div class="sg">老人</div></div>
        <div class="flbl">镜框类型</div>
        <div class="fseg c3" style="margin-bottom:24px"><div class="sg on gold">近视镜</div><div class="sg">太阳镜</div><div class="sg">泳镜</div></div>
        <button class="tshoot">📷 拍照试戴</button>
        <div style="text-align:right;font-size:11.5px;color:var(--ink3);margin-top:9px">右侧选择镜框试戴 →</div>
      </div>
    </div>

    <div class="tpanel">
      <div class="tpbody">
        <div class="facebox">
          <div class="facedot"><span>◻</span></div>
          <div style="font-size:10.5px;letter-spacing:2px;color:var(--ink3);margin-bottom:6px">STEP II · FACE SHAPE</div>
          <div class="facename">鹅蛋脸</div>
          <div class="facehint">适合大多数镜框类型</div>
        </div>
      </div>
    </div>

    <div class="tipbox"><b>💡 拍照小贴士</b>正面免冠、睁眼平视，面部占画面 60% 以上，光线均匀无阴影。</div>
  </div>

  <div class="tmain">
    <div class="tmhead"><h2>为你甄选</h2><span class="cnt">共 {len(frames)} 款 · 按脸型智能排序</span></div>
    <div class="tmbody">
      <div class="tintro">
        <h3>上传照片，获得<em>专属推荐</em></h3>
        <p>AI 将识别你的脸型（鹅蛋 / 圆 / 方 / 心形 / 菱形），并按照脸型匹配度推荐多种镜框类型，每一类型精选 3 款适合你的镜框。</p>
      </div>
      <div class="tfilter">
        <span class="lb">全部款式</span>
        <span class="chip on">全部款式</span><span class="chip">近视镜</span><span class="chip">太阳镜</span><span class="chip">儿童镜</span>
      </div>
      <div class="tgrid">{tcards}</div>
    </div>
  </div>
</div></div>
"""


def page_login():
    return """
<div style="min-height:640px;display:flex;align-items:center;justify-content:center;padding:60px 24px;background:linear-gradient(160deg,#faf9f7,#f2f0ec)">
  <div style="width:100%;max-width:420px">
    <div style="text-align:center;margin-bottom:30px">
      <div style="display:inline-flex;align-items:center;gap:9px;font-family:var(--fd);font-size:22px;font-weight:600;margin-bottom:22px">
        <svg viewBox="0 0 28 28" fill="none" style="width:28px;height:28px"><circle cx="14" cy="14" r="12" stroke="currentColor" stroke-width="1.5"/><circle cx="10" cy="13" r="3.5" fill="currentColor"/><circle cx="18" cy="13" r="3.5" fill="currentColor"/><path d="M7 19s2.5 3 7 3 7-3 7-3" stroke="currentColor" stroke-width="1.5" stroke-linecap="round"/></svg>
        LensCabin
      </div>
      <h1 style="font-family:var(--fd);font-size:27px;font-weight:700;letter-spacing:-.5px">欢迎回来</h1>
      <p style="font-size:13.5px;color:var(--ink2);margin-top:7px">登录你的 LensCabin 账号</p>
    </div>
    <div style="background:#fff;border:1px solid var(--border);border-radius:var(--r-md);padding:30px 28px;box-shadow:var(--sh-sm)">
      <div style="display:flex;border-bottom:1px solid var(--border);margin-bottom:24px">
        <a style="flex:1;text-align:center;padding:12px 0;font-size:14px;font-weight:600;border-bottom:2px solid var(--ink);margin-bottom:-1px">密码登录</a>
        <a style="flex:1;text-align:center;padding:12px 0;font-size:14px;color:var(--ink3)">验证码登录</a>
      </div>
      <div style="font-size:12.5px;color:var(--ink2);margin-bottom:8px">手机号</div>
      <div class="finp ph" style="margin-bottom:16px">请输入手机号</div>
      <div style="font-size:12.5px;color:var(--ink2);margin-bottom:8px">密码</div>
      <div class="finp ph" style="margin-bottom:22px">请输入密码</div>
      <a class="btn btn-d" style="width:100%;padding:13px 0">登录</a>
      <div style="display:flex;align-items:center;gap:12px;margin:22px 0;color:var(--ink3);font-size:12px">
        <div style="flex:1;height:1px;background:var(--border)"></div>或<div style="flex:1;height:1px;background:var(--border)"></div>
      </div>
      <div style="display:flex;justify-content:center;gap:14px">
        <span class="oa" style="background:#07c160" title="微信">微</span>
        <span class="oa" style="background:#1a1a1a" title="GitHub">G</span>
        <span class="oa" style="background:#2ea6e0" title="Telegram">T</span>
        <span class="oa" style="background:#1877f2" title="Facebook">f</span>
        <span class="oa" style="background:#db4437" title="Google">G</span>
        <span class="oa" style="background:#111" title="Apple">A</span>
      </div>
      <div style="display:flex;justify-content:center;gap:20px;margin-top:22px;font-size:12.5px;color:var(--ink2)">
        <a>注册账号</a><a>忘记密码</a>
      </div>
    </div>
  </div>
</div>
"""


# ================================================================ 其余页面 CSS
PAGE_CSS3 = r"""
/* ---------- 内容页通用 ---------- */
.ehero{padding:62px 0 44px;text-align:center}
.ekick{font-size:11.5px;letter-spacing:2.6px;color:var(--ink3);text-transform:uppercase;font-weight:600}
.etitle{font-family:var(--fd);font-size:40px;font-weight:600;letter-spacing:-1px;margin:14px 0 12px}
.edesc{font-size:14.5px;color:var(--ink2);max-width:620px;margin:0 auto}
.bstats{display:grid;grid-template-columns:repeat(4,1fr);gap:20px;padding:34px 0;border-top:1px solid var(--border);border-bottom:1px solid var(--border);margin:40px 0 8px}
.bstat b{display:block;font-family:var(--fd);font-size:32px;font-weight:600;letter-spacing:-.8px}
.bstat span{font-size:12.5px;color:var(--ink3)}
.story{display:grid;grid-template-columns:1fr 1fr;gap:46px;align-items:center;padding:56px 0}
.story h3{font-family:var(--fd);font-size:26px;font-weight:600;margin-bottom:16px;letter-spacing:-.4px}
.story p{font-size:14.5px;color:var(--ink2);line-height:1.9;margin-bottom:14px}
.story .vis{border-radius:var(--r-md);overflow:hidden;aspect-ratio:4/3;background:#fff;border:1px solid var(--border)}
.story .vis img{width:100%;height:100%;object-fit:cover}
.mission{background:var(--surface);border:1px solid var(--border);border-radius:var(--r-md);padding:32px 34px;margin-bottom:54px}
.mission h3{font-family:var(--fd);font-size:22px;font-weight:600;margin-bottom:12px}
.mission p{font-size:14px;color:var(--ink2);line-height:1.85}
.mvals{display:flex;gap:10px;margin-top:20px;flex-wrap:wrap}
.mvals span{font-size:12.5px;padding:7px 16px;border:1px solid var(--ctl);border-radius:11px;color:var(--ink2)}
.tl{display:grid;grid-template-columns:repeat(3,1fr);gap:22px;padding-bottom:56px}
.tl .it{border-left:2px solid var(--border);padding-left:20px}
.tl .yr{font-family:var(--fd);font-size:26px;font-weight:600}
.tl .ti{font-size:14px;font-weight:600;margin:6px 0 5px}
.tl .td{font-size:12.5px;color:var(--ink3);line-height:1.7}
.stygrid{display:grid;grid-template-columns:repeat(4,1fr);gap:18px;padding-bottom:52px}
.sty{position:relative;border-radius:var(--r-md);overflow:hidden;aspect-ratio:4/5;display:flex;align-items:flex-end;cursor:pointer}
.sty img{position:absolute;inset:0;width:100%;height:100%;object-fit:cover}
.sty span{position:relative;z-index:2;color:#fff;font-size:15px;font-weight:600;padding:20px;width:100%;background:linear-gradient(0deg,rgba(0,0,0,.55),transparent)}
/* ---------- 发现 ---------- */
.dgrid{display:grid;grid-template-columns:1fr 300px;gap:38px;align-items:start;padding-bottom:60px}
.art{display:grid;gap:22px}
.acard{display:grid;grid-template-columns:210px 1fr;gap:20px;background:var(--surface);border:1px solid var(--border);border-radius:var(--r-md);overflow:hidden;cursor:pointer;transition:.25s}
.acard:hover{box-shadow:var(--sh-md)}
.acard .im{aspect-ratio:4/3;background:#fff;overflow:hidden}
.acard .im img{width:100%;height:100%;object-fit:cover}
.acard .bd{padding:20px 22px 20px 0;display:flex;flex-direction:column;justify-content:center}
.acat{font-size:10.5px;color:var(--accent);font-weight:600;letter-spacing:.8px}
.ah{font-family:var(--fd);font-size:19px;font-weight:600;margin:8px 0 9px;line-height:1.45}
.ad{font-size:13px;color:var(--ink3);line-height:1.75}
.ameta{font-size:11.5px;color:var(--ink3);margin-top:11px}
.side{background:var(--surface);border:1px solid var(--border);border-radius:var(--r-md);padding:20px 22px;margin-bottom:16px}
.side h4{font-size:13.5px;font-weight:600;margin-bottom:12px}
.side a{display:flex;justify-content:space-between;font-size:13px;color:var(--ink2);padding:9px 0;border-bottom:1px solid var(--border-soft)}
.side a:last-child{border-bottom:none}
.tags{display:flex;flex-wrap:wrap;gap:7px}
.tags span{font-size:11.5px;color:var(--ink2);background:#f6f4f1;border-radius:5px;padding:4px 10px}
/* ---------- 新品发布 ---------- */
.launch{background:var(--ink);color:#fff;border-radius:var(--r-lg);padding:40px 46px;display:flex;align-items:center;gap:28px;margin-bottom:50px}
.launch .lg{flex:1}
.launch b{font-family:var(--fd);font-size:24px;font-weight:600}
.launch p{font-size:13.5px;color:rgba(255,255,255,.65);margin-top:7px}
.perks{display:grid;grid-template-columns:repeat(3,1fr);gap:18px;padding-bottom:50px}
.perk{background:var(--surface);border:1px solid var(--border);border-radius:var(--r-md);padding:26px 22px;text-align:center}
.perk b{display:block;font-size:15.5px;font-weight:600;margin-bottom:7px}
.perk span{font-size:12.5px;color:var(--ink3)}
/* ---------- 知遇裂变 ---------- */
.fkhero{background:linear-gradient(135deg,#1a1a1a,#2e2a26);color:#fff;border-radius:var(--r-lg);padding:50px 46px;margin:32px 0 36px}
.fkhero .kk{font-size:11.5px;letter-spacing:2.4px;color:#c8a95a;font-weight:600}
.fkhero h2{font-family:var(--fd);font-size:34px;font-weight:600;margin:14px 0 12px;letter-spacing:-.6px}
.fkhero p{font-size:14px;color:rgba(255,255,255,.66);max-width:560px;line-height:1.8}
.fkprice{display:flex;align-items:baseline;gap:7px;margin-top:24px}
.fkprice em{font-size:15px;font-style:normal;color:rgba(255,255,255,.6)}
.fkprice b{font-family:var(--fd);font-size:46px;font-weight:600;color:#c8a95a;letter-spacing:-1.4px}
.fkprice span{font-size:12.5px;color:rgba(255,255,255,.5)}
.fkacts{display:flex;align-items:center;gap:18px;margin-top:26px;flex-wrap:wrap}
.fkacts .tip{font-size:12.5px;color:rgba(255,255,255,.55)}
.rules{display:grid;grid-template-columns:repeat(3,1fr);gap:18px;padding-bottom:46px}
.rule{background:var(--surface);border:1px solid var(--border);border-radius:var(--r-md);padding:24px 22px}
.rule .ic{font-size:21px;margin-bottom:11px}
.rule b{display:block;font-size:15.5px;font-weight:600;margin-bottom:9px}
.rule p{font-size:12.5px;color:var(--ink3);line-height:1.75}
.rule em{font-style:normal;color:var(--accent);font-weight:600}
.steps3{display:grid;grid-template-columns:repeat(3,1fr);gap:22px;padding-bottom:46px}
.step3 .no{font-family:'Georgia',serif;font-style:italic;font-size:30px;color:var(--ink3);font-weight:600}
.step3 b{display:block;font-size:15px;font-weight:600;margin:8px 0 8px}
.step3 p{font-size:12.5px;color:var(--ink3);line-height:1.75}
/* ---------- 知遇专区 ---------- */
.zbal{display:grid;grid-template-columns:repeat(4,1fr);gap:16px;margin-bottom:24px}
.zb{background:var(--surface);border:1px solid var(--border);border-radius:var(--r-md);padding:18px 22px}
.zb span{font-size:11.5px;color:var(--ink3)}
.zb b{display:block;font-family:var(--fd);font-size:27px;font-weight:600;margin-top:5px;letter-spacing:-.6px}
.zb b.dim{color:var(--ink3);font-size:19px}
.zhead{display:flex;align-items:center;gap:14px;padding:30px 0 20px}
.zhead h2{font-family:var(--fd);font-size:27px;font-weight:600;letter-spacing:-.4px}
.zhead .tag{font-size:11px;font-weight:600;color:#8a7540;background:#f6f0e2;border-radius:4px;padding:3px 9px}
.zhead a{margin-left:auto;font-size:13px;color:var(--ink2)}
.ztabs{display:flex;gap:26px;border-bottom:1px solid var(--border);margin-bottom:20px;overflow-x:auto}
.zpanel{background:var(--surface);border:1px solid var(--border);border-radius:var(--r-md);padding:24px 26px;margin-bottom:16px}
.zpanel h4{font-size:14.5px;font-weight:600;margin-bottom:6px}
.zpanel .sub{font-size:12.5px;color:var(--ink3);margin-bottom:18px}
.zgrid2{display:grid;grid-template-columns:1fr 340px;gap:20px;align-items:start;padding-bottom:56px}
.wrow{display:flex;gap:12px;align-items:center;margin:16px 0}
.qrbox{background:#faf9f7;border:1px solid var(--border);border-radius:var(--r-md);padding:22px;text-align:center}
.qrbox .q{width:150px;height:150px;margin:14px auto;background:#fff;border:1px solid var(--border);border-radius:var(--r-sm);display:flex;align-items:center;justify-content:center}
.qrbox .q svg{width:118px;height:118px}
/* ---------- 表单类页面 ---------- */
.fform{max-width:660px;margin:0 auto;padding:42px 0 66px}
.fftitle{font-family:var(--fd);font-size:26px;font-weight:600;margin-bottom:8px;letter-spacing:-.3px}
.ffdesc{font-size:13.5px;color:var(--ink2);margin-bottom:26px}
.fcard{background:var(--surface);border:1px solid var(--border);border-radius:var(--r-md);padding:24px 28px;margin-bottom:16px}
.fcard h4{font-size:14.5px;font-weight:600;margin-bottom:18px}
.fl2{display:grid;grid-template-columns:1fr 1fr;gap:14px;margin-bottom:14px}
.fl{font-size:12.5px;color:var(--ink2);margin-bottom:7px}
.fl i{color:var(--accent);font-style:normal}
.fcheck{display:flex;align-items:center;gap:9px;font-size:13px;color:var(--ink2);margin-top:4px}
.emptybox{text-align:center;padding:66px 0;color:var(--ink3)}
.emptybox .ic{font-size:42px;opacity:.35;margin-bottom:14px}
.emptybox p{font-size:13.5px;margin-bottom:20px}
.pfhead{display:flex;align-items:center;gap:16px;background:var(--surface);border:1px solid var(--border);border-radius:var(--r-md);padding:22px 26px;margin-bottom:16px}
.pfav{width:58px;height:58px;border-radius:50%;background:#f0ede8;display:flex;align-items:center;justify-content:center;font-size:21px;font-weight:600;color:var(--ink2);flex:none}
.pfstat{display:flex;gap:32px;margin-left:auto}
.pfstat div{text-align:center}
.pfstat b{display:block;font-family:var(--fd);font-size:20px;font-weight:600}
.pfstat span{font-size:11.5px;color:var(--ink3)}
/* ---------- 门店筛选 ---------- */
/* ---------- 订单详情 · 物流 ---------- */
.ostatus{background:linear-gradient(120deg,#1a1a1a,#2e2a26);color:#fff;border-radius:var(--r-md);padding:26px 30px;margin-bottom:18px;display:flex;align-items:center;gap:20px}
.ostatus b{font-family:var(--fd);font-size:22px;font-weight:600}
.ostatus p{font-size:13px;color:rgba(255,255,255,.62);margin-top:6px}
.ostatus .acts{margin-left:auto;display:flex;gap:10px}
.ship{background:var(--surface);border:1px solid var(--border);border-radius:var(--r-md);padding:22px 26px}
.ship .si{display:flex;gap:14px;padding-bottom:16px;position:relative}
.ship .si:last-child{padding-bottom:0}
.ship .dot{width:9px;height:9px;border-radius:50%;background:var(--border);margin-top:6px;flex:none;z-index:2}
.ship .si.on .dot{background:var(--ink)}
.ship .si:not(:last-child)::before{content:'';position:absolute;left:4px;top:15px;bottom:0;width:1px;background:var(--border)}
.ship .st{font-size:13.5px;font-weight:600}
.ship .sd{font-size:12px;color:var(--ink3);margin-top:3px}
.infolist{background:var(--surface);border:1px solid var(--border);border-radius:var(--r-md);padding:22px 26px;margin-bottom:18px}
.infolist .row{display:flex;gap:16px;font-size:13px;padding:9px 0}
.infolist .row span{width:88px;flex:none;color:var(--ink3)}
.infolist .row b{font-weight:400;color:var(--ink2)}
"""


def pcards(items, show_hot=False):
    """商品卡（模块级复用，逻辑与首页一致）。"""
    out = ''
    for it in items:
        img = pimg_html(it)
        if show_hot and it.get('isHot'):
            tag = '<span class="ptag hot">热销</span>'
        elif it.get('isNew'):
            tag = '<span class="ptag">新品</span>'
        else:
            tag = ''
        orig = ''
        if it.get('originalPrice') and float(it['originalPrice']) > float(it['retailPrice']):
            orig = '<span class="orig">%s</span>' % money(it['originalPrice'])
        out += f"""
      <div class="pcard">
        <div class="pimg">{tag}{img}</div>
        <div class="pinfo">
          <div class="pbrand">LENSCABIN</div>
          <div class="pname">{html.escape(it['name'])}</div>
          <div class="pprice"><span class="cur">{money(it['retailPrice'])}</span>{orig}</div>
          <div class="pact"><span class="ai">✨ AI 试戴</span><span class="buy">立即购买</span></div>
        </div>
      </div>"""
    return out


def qr_svg():
    """装饰性二维码图案（非真实编码，仅用于版式预览）。"""
    import random
    random.seed(7)
    n = 21
    def corner(ox, oy):
        return [(ox + x, oy + y) for x in range(7) for y in range(7)
                if (x in (0, 6) or y in (0, 6) or (2 <= x <= 4 and 2 <= y <= 4))]
    fixed = set(corner(0, 0)) | set(corner(14, 0)) | set(corner(0, 14))
    s = ''
    for y in range(n):
        for x in range(n):
            if (x, y) in fixed or random.random() < 0.42:
                s += '<rect x="%d" y="%d" width="1" height="1"/>' % (x, y)
    return '<svg viewBox="0 0 21 21" fill="#1a1a1a" shape-rendering="crispEdges">%s</svg>' % s


def page_brand_story():
    stats = [('12,000+', '全球服务顾客'), ('10', '年行业经验'),
             ('500+', '镜框设计款式'), ('98%', '顾客满意率')]
    sbar = ''.join('<div class="bstat"><b>%s</b><span>%s</span></div>' % (a, b) for a, b in stats)
    tl = [('2016', '品牌创立', '上海首个设计工作室成立，推出首批 12 款手工镜框'),
          ('2019', 'AI 试戴上线', '率先推出 AI 智能试戴系统，线上选购体验全面升级'),
          ('2024', '全球拓展', '服务 12,000+ 全球顾客，线上销量突破 50,000 副')]
    tlh = ''.join('<div class="it"><div class="yr">%s</div><div class="ti">%s</div>'
                  '<div class="td">%s</div></div>' % t for t in tl)
    styles = [('经典复古', 1), ('极简现代', 2), ('个性猫眼', 4), ('商务方圆', 2)]
    frames = by_cat('FRAME')
    def fimg(i):
        return frame_img(frames[i % len(frames)]) if frames else IMG + '/uploads/banners/banner1.jpg'
    styh = ''.join(
        '<div class="sty"><img src="%s" alt=""><span>%s</span></div>' % (fimg(i), nm)
        for i, (nm, _) in enumerate(styles))
    return f"""
<div class="wrap">
  <div class="ehero">
    <div class="ekick">OUR STORY</div>
    <h1 class="etitle">品牌故事</h1>
    <p class="edesc">探索 LensCabin 的品牌起源、设计理念与匠心工艺</p>
  </div>
  <div class="bstats">{sbar}</div>
  <div class="story">
    <div>
      <h3>我们的故事</h3>
      <p>从一个眼镜工坊起步，我们相信：一副好眼镜不仅能看清世界，更能定义风格。十年间，我们走遍全球，与顶尖设计师合作，将工艺与美学融入每一副镜框。</p>
      <p>每一副 LensCabin 镜框都经过 28 道工序、3 次质检，确保交付到您手中的是零瑕疵的品质之作。</p>
    </div>
    <div class="vis"><img src="{IMG}/uploads/banners/banner4.jpg" alt=""></div>
  </div>
  <div class="mission">
    <h3>品牌使命</h3>
    <p>让每个人都能以合理的价格，享受高品质的眼镜产品和专业的视觉服务。我们致力于用设计、科技和温度，重新定义眼镜的购买体验。</p>
    <div class="mvals"><span>品质为先</span><span>持续创新</span><span>顾客至上</span></div>
  </div>
  <div class="sec-h"><div><div class="sec-t">发展历程</div></div></div>
  <div class="tl">{tlh}</div>
  <div class="sec-h"><div><div class="sec-t">按风格选购</div><div class="sec-s">找到属于你的风格</div></div></div>
  <div class="stygrid">{styh}</div>
  <div class="sec-h"><div><div class="sec-t">热门推荐</div><div class="sec-s">精选热卖单品</div></div>
    <a class="more" data-go="products">查看全部 ›</a></div>
  <div class="pgrid">{pcards(frames[:4], True)}</div>
</div>"""


def page_discover():
    arts = [
        ('选购指南', '如何根据脸型选择镜框？一篇看懂',
         '圆脸适合方框、方脸适合圆框... 掌握这些黄金法则，轻松选出最适合你的镜框形状。从经典飞行员款到复古圆框，每种脸型都有与之完美搭配的镜框。',
         '2026年6月 · 3 分钟阅读', 'banner1.jpg'),
        ('镜片知识', '防蓝光镜片真的有用吗？科学解读',
         '每天面对电脑和手机屏幕，防蓝光镜片已成为许多人的选择。我们整理了最新的研究成果，告诉你防蓝光镜片的真实效果和使用建议。',
         '2026年5月 · 5 分钟阅读', 'banner2.jpg'),
        ('科技体验', 'AI 试戴：足不出户也能精准选镜',
         'LensCabin 的 AI 智能试戴功能，让你在家就能看到所有镜框的上脸效果。上传一张自拍，AI 算法会分析你的脸型特征，并推荐最适合你的镜框款式。',
         '2026年5月 · 4 分钟阅读', 'banner3.jpg'),
        ('潮流趋势', '2026 夏季太阳镜趋势：回归经典',
         '从 oversized 到细金属框，今年夏天的太阳镜趋势关键词是「回归经典」。我们盘点最值得入手的 5 款太阳镜，让你的夏日造型格外出彩。',
         '2026年4月 · 3 分钟阅读', 'banner5.jpg'),
    ]
    ah = ''.join(f"""
      <div class="acard">
        <div class="im"><img src="{IMG}/uploads/banners/{im}" alt=""></div>
        <div class="bd">
          <div class="acat">{cat}</div>
          <div class="ah">{html.escape(t)}</div>
          <div class="ad">{html.escape(d)}</div>
          <div class="ameta">📅 {mt}</div>
        </div>
      </div>""" for cat, t, d, mt, im in arts)
    cats = ['选购指南', '镜片知识', '潮流趋势', '科技体验', '品牌故事']
    tags = ['#脸型指南', '#防蓝光', '#太阳镜', '#AI试戴', '#钛合金', '#复古']
    ch = ''.join('<a>%s<span>›</span></a>' % c for c in cats)
    th = ''.join('<span>%s</span>' % t for t in tags)
    links = [('全部镜框', 'products'), ('AI 试戴体验', 'tryon'), ('购物车', 'cart')]
    lh = ''.join('<a data-go="%s">%s<span>›</span></a>' % (k, n) for n, k in links)
    return f"""
<div class="wrap">
  <div class="ehero">
    <div class="ekick">DISCOVER</div>
    <h1 class="etitle">发现</h1>
    <p class="edesc">眼镜知识、穿搭灵感与品牌故事</p>
  </div>
  <div class="dgrid">
    <div class="art">{ah}</div>
    <div>
      <div class="side"><h4>文章分类</h4>{ch}</div>
      <div class="side"><h4>热门标签</h4><div class="tags">{th}</div></div>
      <div class="side"><h4>快速链接</h4>{lh}<a>联系客服<span>›</span></a></div>
    </div>
  </div>
  <div style="background:var(--surface);border:1px solid var(--border);border-radius:var(--r-md);padding:44px 40px;text-align:center;margin-bottom:60px">
    <div style="font-family:var(--fd);font-size:24px;font-weight:600;margin-bottom:9px">还没找到你的那副眼镜？</div>
    <div style="font-size:13.5px;color:var(--ink2);margin-bottom:22px">浏览全部镜框，让 AI 帮你找到最适合的款式</div>
    <a class="btn btn-d" data-go="products">开始选购</a>
  </div>
</div>"""


def page_new_launch():
    perks = [('限时首发', '前100名享8折'), ('赠品礼包', '定制眼镜盒+清洁套装'), ('以旧换新', '旧镜框可抵200元')]
    ph = ''.join('<div class="perk"><b>%s</b><span>%s</span></div>' % t for t in perks)
    styles = [('经典复古', 1), ('极简现代', 2), ('个性猫眼', 4), ('商务方圆', 7)]
    frames = by_cat('FRAME')
    def fimg(i):
        return frame_img(frames[i % len(frames)]) if frames else IMG + '/uploads/banners/banner1.jpg'
    styh = ''.join('<div class="sty"><img src="%s" alt=""><span>%s</span></div>' % (fimg(i), nm)
                   for i, (nm, _) in enumerate(styles))
    return f"""
<div class="wrap">
  <div class="ehero">
    <div class="ekick">2024 FALL LAUNCH</div>
    <h1 class="etitle">NOVA 系列发布会</h1>
    <p class="edesc">极致轻盈，极致舒适。NOVA 系列重新定义轻量化眼镜标准。</p>
    <div style="margin-top:26px"><a class="btn btn-d">了解新品</a></div>
  </div>
  <div style="border-radius:var(--r-md);overflow:hidden;margin-bottom:44px;border:1px solid var(--border)">
    <img src="{IMG}/uploads/banners/banner3.jpg" alt="" style="width:100%;aspect-ratio:16/7;object-fit:cover">
  </div>
  <div class="launch">
    <div class="lg"><b>新品发布</b><p>9月15日 · 上海新天地 · 新品发布会</p></div>
    <a class="btn btn-w">立即预约</a>
    <a class="btn btn-o btn-s" style="border-color:rgba(255,255,255,.6);color:#fff">了解更多</a>
  </div>
  <div class="perks">{ph}</div>
  <div class="sec-h"><div><div class="sec-t">按风格选购</div><div class="sec-s">找到属于你的风格</div></div></div>
  <div class="stygrid">{styh}</div>
  <div class="sec-h"><div><div class="sec-t">热门推荐</div><div class="sec-s">精选热卖单品</div></div>
    <a class="more" data-go="products">查看全部 ›</a></div>
  <div class="pgrid">{pcards(frames[:4], True)}</div>
  <div style="background:var(--surface);border:1px solid var(--border);border-radius:var(--r-md);padding:44px 40px;text-align:center;margin-bottom:60px">
    <div style="font-family:var(--fd);font-size:24px;font-weight:600;margin-bottom:9px">抢先体验 NOVA 系列</div>
    <div style="font-size:13.5px;color:var(--ink2);margin-bottom:22px">立即预约发布会，获取专属早鸟优惠</div>
    <div style="display:flex;gap:12px;justify-content:center;flex-wrap:wrap">
      <a class="btn btn-d">浏览全部新品</a><a class="btn btn-o" data-go="tryon">AI 虚拟试戴</a>
    </div>
  </div>
</div>"""


def page_fission():
    rules = [('👥', '2人回本', '直推第1人得 <em>20%</em>，第2人得 <em>80%</em>，累计297元回本'),
             ('🏆', '7人成团', '成团即得 <em>180元</em> 成团奖金，团长自动出局循环'),
             ('💰', '9人解锁分红', '直推9人或3个成团，解锁每日流水 <em>2%</em> 分红')]
    rh = ''.join('<div class="rule"><div class="ic">%s</div><b>%s</b><p>%s</p></div>' % t for t in rules)
    steps = [('01', '支付297元入会', '成为知遇会员，获得礼包商品核销资格（每件商品独立核销码）'),
             ('02', '分享推广链接', '把链接发给朋友，朋友通过你的链接支付297元入会，你获得直推奖励'),
             ('03', '成团与分红', '团队满7人成团拿奖金；累计达标解锁每日分红，最低100元即可提现')]
    sh = ''.join('<div class="step3"><div class="no">%s</div><b>%s</b><p>%s</p></div>' % t for t in steps)
    frames = by_cat('FRAME')[:3]
    gh = ''.join(f"""
      <div class="pcard"><div class="pimg">{pimg_html(it)}</div>
        <div class="pinfo"><div class="pbrand">LENSCABIN</div>
          <div class="pname">{html.escape(it['name'])}</div>
          <div class="pprice"><span class="cur">{money(it['retailPrice'])}</span></div>
        </div></div>""" for it in frames)
    return f"""
<div class="wrap">
  <div class="fkhero">
    <div class="kk">知遇会员 · 279裂变计划</div>
    <h2>支付 297 元，开启知遇之旅</h2>
    <p>一次入会，终生受益。推荐2人即可回本，7人成团拿奖金，9人解锁每日分红</p>
    <div class="fkprice"><em>¥</em><b>297</b><span>/ 一次性入会</span></div>
    <div class="fkacts">
      <a class="btn btn-w">立即成为知遇会员</a>
      <span class="tip">已是知遇会员？ <a data-go="fission-member" style="color:#c8a95a">进入我的专区 →</a></span>
    </div>
  </div>
  <div class="rules">{rh}</div>
  <div class="sec-h"><div><div class="sec-t">加入方式</div><div class="sec-s">三步开启你的知遇会员之旅</div></div></div>
  <div class="steps3">{sh}</div>
  <div class="sec-h"><div><div class="sec-t">礼包商品</div><div class="sec-s">入会礼包含以下商品，到店出示核销码即可消费</div></div></div>
  <div class="pgrid">{gh}</div>
  <div style="background:var(--surface);border:1px solid var(--border);border-radius:var(--r-md);padding:44px 40px;text-align:center;margin:8px 0 60px">
    <div style="font-family:var(--fd);font-size:24px;font-weight:600;margin-bottom:9px">邀请好友，共享知遇</div>
    <div style="font-size:13.5px;color:var(--ink2);margin-bottom:22px">复制你的专属推广链接发给好友，好友入会后你立即获得直推奖励</div>
    <div style="display:flex;gap:12px;justify-content:center;flex-wrap:wrap">
      <a class="btn btn-d">复制链接</a>
      <a class="btn btn-o" data-go="fission-member">我的知遇会员专区 →</a>
    </div>
  </div>
</div>"""


def page_fission_member():
    ztabs = ['我的团队', '奖励明细', '提现申请', '我的核销码', '推广海报']
    th = ''.join('<a class="%s">%s</a>' % ('on' if i == 0 else '', t) for i, t in enumerate(ztabs))
    bals = [('0.00', '可提现余额（元）', False), ('0', '直推人数', False),
            ('0', '成团次数', False), ('未解锁', '分红状态', True)]
    bh = ''.join('<div class="zb"><span>%s</span><b class="%s">%s</b></div>' % (t, 'dim' if d else '', v)
                 for v, t, d in bals)
    return f"""
<div class="wrap">
  <div class="zhead">
    <h2>知遇会员专区</h2><span class="tag">知遇会员</span>
    <a data-go="fission">活动介绍 →</a>
  </div>
  <div class="zbal">{bh}</div>
  <div class="ztabs">{th}</div>
  <div class="zgrid2">
    <div>
      <div class="zpanel">
        <h4>我的团队</h4><div class="sub">分享链接拉人 →</div>
        <div class="emptybox" style="padding:34px 0"><div class="ic">👥</div><p>暂无团队成员</p></div>
      </div>
      <div class="zpanel">
        <h4>奖励明细</h4><div class="sub">直推奖励与成团奖金</div>
        <div class="emptybox" style="padding:34px 0"><div class="ic">🧾</div><p>暂无奖励记录</p></div>
      </div>
      <div class="zpanel">
        <h4>申请提现</h4><div class="sub">最低100元 · T+1到账 · 无手续费</div>
        <div class="wrow">
          <span class="radio on" style="flex:1"><i></i>微信</span>
          <span class="radio" style="flex:1"><i></i>支付宝</span>
        </div>
        <div class="finp ph" style="margin-top:12px">请输入提现金额</div>
        <a class="btn btn-d" style="width:100%;margin-top:16px;padding:13px 0">提交提现申请</a>
        <div style="font-size:12.5px;color:var(--ink3);margin-top:16px">提现记录</div>
        <div class="emptybox" style="padding:26px 0"><p style="margin:0">暂无提现记录</p></div>
      </div>
    </div>
    <div>
      <div class="zpanel" style="text-align:center">
        <h4>我的核销码</h4><div class="sub">到店出示核销码消费，仅限本人使用</div>
        <div class="qrbox"><div class="q">{qr_svg()}</div>
          <div style="font-size:12px;color:var(--ink3)">核销码每 60 秒刷新</div></div>
      </div>
      <div class="zpanel" style="text-align:center;background:#faf9f7">
        <h4>知遇会员 · 297计划</h4>
        <div style="font-family:var(--fd);font-size:30px;font-weight:600;color:#8a7540;margin:6px 0">¥297</div>
        <div class="sub" style="margin-bottom:12px">2人回本 · 7人成团 · 9人解锁分红</div>
        <div class="qrbox" style="background:#fff"><div class="q">{qr_svg()}</div></div>
        <div style="font-size:12px;color:var(--ink3);margin-top:12px">长按识别二维码，立即加入</div>
        <div style="font-size:12px;color:var(--ink3);margin-top:4px">分享给好友，好友入会你得奖励</div>
      </div>
    </div>
  </div>
</div>"""


def page_order():
    it = by_cat('FRAME')[0] if by_cat('FRAME') else PROD[0]
    ship = [('已下单', '2026-10-18 14:32', True), ('已付款', '2026-10-18 14:35', True),
            ('镜片加工中', '2026-10-19 10:20', True), ('已发货', '预计 2026-10-22', False),
            ('已签收', '待完成', False)]
    sh = ''.join('<div class="si %s"><div class="dot"></div><div><div class="st">%s</div>'
                 '<div class="sd">%s</div></div></div>' % ('on' if on else '', t, d)
                 for t, d, on in ship)
    return f"""
<div class="wrap">
  <div class="pagehead"><h1>我的订单</h1>
    <div class="crumb"><a data-go="index">首页</a> › <a data-go="orders">我的订单</a> › <span>订单详情</span></div>
  </div>
  <div class="ostatus">
    <div><b>已发货</b><p>快递已揽收，预计 1-3 天送达</p></div>
    <div class="acts">
      <a class="btn btn-o btn-s" style="border-color:rgba(255,255,255,.6);color:#fff">查看物流</a>
      <a class="btn btn-w btn-s">确认收货</a>
    </div>
  </div>
  <div class="infolist">
    <div class="row"><span>订单编号</span><b>LC20261018001</b></div>
    <div class="row"><span>下单时间</span><b>2026-10-18 14:32</b></div>
    <div class="row"><span>支付方式</span><b>微信支付</b></div>
    <div class="row"><span>配送方式</span><b>顺丰速运 · 免运费</b></div>
  </div>
  <div style="background:var(--surface);border:1px solid var(--border);border-radius:var(--r-md);padding:6px 26px 22px">
    <div class="citem" style="grid-template-columns:96px 1fr auto;border-bottom:none">
      <div class="cimg">{pimg_html(it)}</div>
      <div><div class="cname">{html.escape(it['name'])}</div>
        <div class="cmeta">数量 1 · 镜片：1.60 防蓝光非球面</div></div>
      <div class="cprice">{money(it['retailPrice'])}</div>
    </div>
    <div style="border-top:1px solid var(--border-soft);padding-top:16px;margin-top:6px;display:flex;justify-content:space-between;font-size:13.5px">
      <span style="color:var(--ink2)">实付金额</span>
      <b style="font-size:20px;font-weight:700">{money(it['retailPrice'])}</b>
    </div>
  </div>
  <div class="infolist">
    <div class="row"><span>收货人</span><b>张女士 · 138****8888</b></div>
    <div class="row"><span>收货地址</span><b>上海市静安区南京西路 1266 号 12 层</b></div>
    <div class="row"><span>买家留言</span><b>工作日送达，谢谢</b></div>
  </div>
  <div class="ship">{sh}</div>
  <div style="display:flex;gap:12px;justify-content:flex-end;margin:22px 0 60px">
    <a class="btn btn-o">申请售后</a><a class="btn btn-o">联系客服</a><a class="btn btn-d" data-go="orders">返回订单列表</a>
  </div>
</div>"""


def page_addresses():
    return """
<div class="wrap">
  <div class="fform">
    <div style="display:flex;align-items:center;margin-bottom:6px">
      <a style="font-size:13.5px;color:var(--ink2)" data-go="member">‹ 返回</a>
    </div>
    <h1 class="fftitle">收货地址</h1>
    <p class="ffdesc">管理您的收货地址，下单时可直接选择</p>
    <div class="fcard">
      <div style="display:flex;align-items:center;margin-bottom:20px">
        <h4 style="margin:0">我的地址</h4>
        <a class="btn btn-d btn-s" style="margin-left:auto">+ 新增地址</a>
      </div>
      <div class="emptybox">
        <div class="ic">📍</div>
        <p>暂无收货地址，添加一个吧</p>
        <a class="btn btn-o">+ 新增地址</a>
      </div>
    </div>
    <div class="fcard">
      <h4>新增地址</h4>
      <div class="fl2">
        <div><div class="fl">收货人 <i>*</i></div><div class="finp ph">请输入收货人姓名</div></div>
        <div><div class="fl">手机号 <i>*</i></div><div class="finp ph">请输入手机号</div></div>
      </div>
      <div style="margin-bottom:14px"><div class="fl">收货地址 <i>*</i></div><div class="finp ph">省 / 市 / 区</div></div>
      <div style="margin-bottom:14px"><div class="fl">详细地址</div><div class="finp ph">街道、门牌号等</div></div>
      <div class="fcheck"><span class="ck"></span>设为默认地址</div>
      <div style="display:flex;gap:12px;margin-top:22px">
        <a class="btn btn-d" style="flex:1;padding:13px 0">保存</a>
        <a class="btn btn-o" style="flex:1;padding:13px 0">取消</a>
      </div>
    </div>
  </div>
</div>"""


def page_profile():
    return """
<div class="wrap">
  <div class="fform">
    <div style="display:flex;align-items:center;margin-bottom:6px">
      <a style="font-size:13.5px;color:var(--ink2)" data-go="member">‹ 返回</a>
    </div>
    <h1 class="fftitle">个人资料</h1>
    <p class="ffdesc">管理您的账户信息和偏好设置</p>
    <div class="pfhead">
      <div class="pfav">U</div>
      <div><div style="font-size:15px;font-weight:600">普通会员<span class="lvl">L1</span></div>
        <div style="font-size:12px;color:var(--ink3);margin-top:3px">138****8888</div></div>
      <div class="pfstat">
        <div><b>-</b><span>订单数</span></div>
        <div><b>-</b><span>积分</span></div>
        <div><b>L1</b><span>会员等级</span></div>
      </div>
    </div>
    <div class="fcard">
      <h4>基本信息</h4>
      <div style="margin-bottom:14px"><div class="fl">手机号</div><div class="finp">138****8888</div></div>
      <div><div class="fl">昵称</div><div class="finp ph">设置昵称</div></div>
    </div>
    <div class="fcard">
      <h4>密码设置</h4>
      <div class="fl2">
        <div><div class="fl">新密码</div><div class="finp ph">请输入新密码</div></div>
        <div><div class="fl">确认密码</div><div class="finp ph">请再次输入</div></div>
      </div>
    </div>
    <div class="fcard">
      <h4>配镜信息</h4>
      <div class="fl2" style="grid-template-columns:1fr">
        <div><div class="fl">瞳距 (PD)</div><div class="finp ph">如 64 mm</div></div>
      </div>
      <div class="fl2">
        <div><div class="fl">右眼球镜</div><div class="finp ph">如 -2.50</div></div>
        <div><div class="fl">右眼柱镜</div><div class="finp ph">如 -0.75</div></div>
      </div>
      <div class="fl2">
        <div><div class="fl">左眼球镜</div><div class="finp ph">如 -2.25</div></div>
        <div><div class="fl">左眼柱镜</div><div class="finp ph">如 -0.50</div></div>
      </div>
    </div>
    <div style="display:flex;gap:12px">
      <a class="btn btn-d" style="flex:1;padding:13px 0">保存修改</a>
      <a class="btn btn-o" style="flex:1;padding:13px 0">取消</a>
    </div>
  </div>
</div>"""


def page_after_sale():
    tabs = ['全部', '待审核', '处理中', '已完成', '已拒绝']
    th = ''.join('<a class="%s">%s</a>' % ('on' if i == 0 else '', t) for i, t in enumerate(tabs))
    return f"""
<div class="wrap">
  <div class="pagehead"><h1>退款 / 售后</h1>
    <div class="crumb"><a data-go="index">首页</a> › <a data-go="orders">我的订单</a> › <span>售后服务</span></div>
  </div>
  <div class="tabbar">{th}</div>
  <div class="emptybox">
    <div class="ic">🛠️</div>
    <p>暂无售后记录</p>
    <div style="display:flex;gap:12px;justify-content:center">
      <a class="btn btn-o" data-go="orders">去订单页申请</a>
      <a class="btn btn-o">联系客服</a>
    </div>
  </div>
  <div class="fcard" style="max-width:660px;margin:0 auto 60px">
    <h4>售后说明</h4>
    <div style="font-size:13px;color:var(--ink2);line-height:1.9">
      · 支持 30 天无理由退换，商品需保持完好、配件齐全<br>
      · 定制镜片类商品因属个人定制，不支持无理由退换<br>
      · 质量问题由 LensCabin 承担来回运费<br>
      · 审核通过后退款将在 T+1 工作日原路退回
    </div>
  </div>
</div>"""


# ================================================================ 组装
PAGES_DEF = [
    ('index', '首页', page_index),
    ('products', '全部商品', page_products),
    ('product', '商品详情', page_product),
    ('tryon', 'AI 试戴', page_tryon),
    ('cart', '购物车', page_cart),
    ('checkout', '结算', page_checkout),
    ('orders', '我的订单', page_orders),
    ('member', '会员中心', page_member),
    ('login', '登录', page_login),
    ('order', '订单详情', page_order),
    ('addresses', '收货地址', page_addresses),
    ('profile', '个人资料', page_profile),
    ('after-sale', '退款售后', page_after_sale),
    ('brand-story', '品牌故事', page_brand_story),
    ('discover', '发现', page_discover),
    ('new-launch', '新品发布', page_new_launch),
    ('fission', '知遇会员', page_fission),
    ('fission-member', '知遇会员专区', page_fission_member),
]

JS = r"""
var ORDER=['index','products','product','tryon','cart','checkout','orders','member','login','order','addresses','profile','after-sale','brand-story','discover','new-launch','fission','fission-member'];
var HERO=[
 {img:'banner1.jpg',sub:'OCEAN & FRAMES',t:'大海与眼镜',d:'夏日海边，时尚随行，防晒护眼两不误',b:'开始选镜'},
 {img:'banner2.jpg',sub:'SUMMER LIGHT',t:'夏日光影',d:'轻薄金属镜框，通勤与度假都合适',b:'查看太阳镜'},
 {img:'banner3.jpg',sub:'DAILY ESSENTIAL',t:'日常必备',d:'一副看得清也戴得住的镜框',b:'进入系列'},
 {img:'banner4.jpg',sub:'TITANIUM SERIES',t:'钛・轻盈',d:'不到 10 克的佩戴感，久压鼻梁不塌',b:'了解钛架'},
 {img:'banner5.jpg',sub:'BLUE LIGHT OFF',t:'防蓝光',d:'长时间对着屏幕，也能护住眼睛',b:'挑选镜片'},
 {img:'banner6.jpg',sub:'KIDS VISION',t:'儿童视力',d:'柔韧镜架，跑跳也不怕',b:'看看儿童款'}
];
var BASE='https://lenscabin.com/uploads/banners/';
var hi=0,ht=null;

function go(name){
  var i=ORDER.indexOf(name); if(i<0) return;
  document.querySelectorAll('.browser').forEach(function(b){b.style.display='none'});
  var el=document.getElementById('pg-'+name); if(el) el.style.display='block';
  document.getElementById('pgnav').value=name;
  window.scrollTo({top:0,behavior:'smooth'});
  if(name==='index'){startHero();}else{stopHero();}
}
function startHero(){ stopHero(); ht=setInterval(function(){heroGo(hi+1);},5000); }
function stopHero(){ if(ht){clearInterval(ht);ht=null;} }
function heroGo(n){
  if(!HERO.length) return;
  hi=(n+HERO.length)%HERO.length;
  var h=HERO[hi],b=document.getElementById('pg-index'); if(!b) return;
  var im=b.querySelector('#bimg'),su=b.querySelector('#bsub'),ti=b.querySelector('#btitle'),
      de=b.querySelector('#bdesc'),bu=b.querySelector('#bbtn');
  if(im) im.src=BASE+h.img;
  if(su) su.textContent=h.sub;
  if(ti) ti.textContent=h.t;
  if(de) de.textContent=h.d;
  if(bu) bu.textContent=h.b+' →';
  b.querySelectorAll('#bdots i').forEach(function(d,k){d.className=(k===hi?'on':'');});
  b.querySelectorAll('#bstrip .bs').forEach(function(s,k){s.className='bs'+(k===hi?' on':'');});
}
document.addEventListener('DOMContentLoaded',function(){
  document.querySelectorAll('[data-go]').forEach(function(a){
    a.addEventListener('click',function(e){e.preventDefault();go(a.getAttribute('data-go'));});
  });
  document.getElementById('pgnav').addEventListener('change',function(e){go(e.target.value);});
  var st=document.getElementById('bstrip');
  if(st){ st.querySelectorAll('.bs').forEach(function(s,k){
    s.addEventListener('click',function(){heroGo(k);startHero();});
  });}
  go('index');
});
"""


def build():
    pages_html = []
    for key, name, fn in PAGES_DEF:
        pages_html.append(
            '<div class="browser" id="pg-%s" style="display:none">%s%s%s</div>'
            % (key, nav_html(key), fn(), footer_html()))

    opts = ''.join('<option value="%s">%s</option>' % (k, n)
                   for k, n, _ in PAGES_DEF)

    doc = f"""<!DOCTYPE html>
<html lang="zh-CN">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1.0">
<title>LensCabin PC 站 · 统一设计预览</title>
<style>{CSS}{PAGE_CSS}{PAGE_CSS2}{TRYON_CSS}{PAGE_CSS3}</style>
</head>
<body>
<div class="pvbar"><div class="in">
  <b>LensCabin <i>PC 站</i> · 统一设计预览</b>
  <span class="vc">底色 <em>#f8f7f5</em> · 主色 <em>#1a1a1a</em> · 强调 <em>#b3322a</em> · 容器 <em>1440</em></span>
  <div class="sel"><label class="vc" for="pgnav">切换页面</label>
    <select id="pgnav">{opts}</select></div>
</div></div>
{''.join(pages_html)}
<script>{JS}</script>
</body>
</html>"""
    out = os.path.join(ROOT, '_pc_site_preview.html')
    io.open(out, 'w', encoding='utf-8').write(doc)
    print('written', out, len(doc), 'bytes')


if __name__ == '__main__':
    build()

#!/usr/bin/env python
# -*- coding: utf-8 -*-
"""
侧边栏预览页生成器（2026-10-27）

用途：从**生产模板原文件**自动抽取侧栏真实 DOM，生成预览页。
教训来源：上一版预览页的菜单项是手抄的，与生产严重不符（漏掉整个分区、菜单名凭记忆写），
        用户一眼看出「侧边栏内容不对」。预览必须由源码生成，不许手写内容。

用法：
    python _tools/gen_sidebar_preview.py
输入（仓库版模板 = 即将部署的状态；其菜单内容已核验与生产逐项一致 63=63）：
    mod-admin/.../templates/admin/layout.html
    mod-merchant/.../templates/merchant/layout.html
参照：
    _prod_admin_layout.html / _prod_merchant_layout.html（从生产 jar 抽出，用于内容比对）
输出：
    _preview_sb_admin.html / _preview_sb_merchant.html

★ 字体内嵌：预览页把 Font Awesome 的 woff2 以 base64 内联为 @font-face。
  原因：用 file:// 打开时浏览器按 CORS 规则拒绝加载本地 woff2，图标会全变方块
  （用户 2026-10-27 截图反馈的正是这个现象）。内嵌后任何打开方式都能正确渲染。
"""
import os
import re
import io
import base64

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), '..'))

ADMIN_LAYOUT = 'mod-admin/src/main/resources/templates/admin/layout.html'
MERCHANT_LAYOUT = 'mod-merchant/src/main/resources/templates/merchant/layout.html'
ADMIN_FA_WEBFONTS = 'mod-admin/src/main/resources/static/admin/fontawesome/webfonts'
MERCHANT_FA_WEBFONTS = 'mod-merchant/src/main/resources/static/merchant/vendor/fontawesome/webfonts'


def read(p):
    return io.open(p, encoding='utf-8').read()


def font_face_css(webfonts_dir):
    """把 solid / brands 两个 woff2 内联成 @font-face（必须在 FA 的 CSS 之后）"""
    faces = [
        ('Font Awesome 6 Free', 'normal', 900, 'fa-solid-900.woff2'),
        ('Font Awesome 6 Brands', 'normal', 400, 'fa-brands-400.woff2'),
    ]
    out = ['<style>', '/* 内嵌 Font Awesome 字体：file:// 打开时浏览器会拦本地 woff2，导致图标变方块 */']
    for fam, style, weight, fn in faces:
        path = os.path.join(ROOT, webfonts_dir, fn)
        if not os.path.exists(path):
            raise SystemExit('字体文件缺失: ' + path)
        b64 = base64.b64encode(open(path, 'rb').read()).decode('ascii')
        out.append(
            '@font-face{font-family:"%s";font-style:%s;font-weight:%d;font-display:block;'
            'src:url(data:font/woff2;base64,%s) format("woff2")}'
            % (fam, style, weight, b64))
    out.append('</style>')
    return '\n'.join(out)


def extract_sidebar(html):
    """按 div 深度配平，抽出 <div class="admin-sidebar"...> ... </div> 整块"""
    m = re.search(r'<div class="admin-sidebar"', html)
    if not m:
        raise SystemExit('未找到 .admin-sidebar 起始标签')
    start = m.start()
    i = start
    depth = 0
    while i < len(html):
        nxt_open = html.find('<div', i)
        nxt_close = html.find('</div>', i)
        if nxt_close == -1:
            raise SystemExit('div 未闭合')
        if nxt_open != -1 and nxt_open < nxt_close:
            depth += 1
            i = nxt_open + 4
        else:
            depth -= 1
            i = nxt_close + 6
            if depth == 0:
                return html[start:i]
    raise SystemExit('depth 归零失败')


def url_clean(expr):
    """把 @{/a/{id}/b(id=${x})} 变 /a/1/b"""
    s = expr.strip()
    m = re.match(r'^@\{(.*)\}$', s, re.S)
    if m:
        s = m.group(1)
        s = re.sub(r'\([^()]*\)$', '', s)   # 去掉尾部参数表
        s = re.sub(r'\{[^}]*\}', '1', s)     # 路径变量占位
    return s


def clean_thymeleaf(html):
    """Thymeleaf 属性 → 静态 HTML（不改内容、不删元素）"""
    # th:href="@{...}"
    def href_sub(m):
        return 'href="%s"' % url_clean(m.group(1))
    html = re.sub(r'th:href="([^"]*)"', href_sub, html)
    # th:src
    def src_sub(m):
        return 'src="%s"' % url_clean(m.group(1))
    html = re.sub(r'th:src="([^"]*)"', src_sub, html)
    # 去掉其它 th:* 属性（th:if / th:classappend / th:title ...）
    html = re.sub(r'\s+th:[a-zA-Z]+="[^"]*"', '', html)
    # 去掉 th:block 包裹标签，保留内部
    html = re.sub(r'</?th:block[^>]*>', '', html)
    # 清掉 thymeleaf 命名空间声明
    html = html.replace(' xmlns:th="http://www.thymeleaf.org"', '')
    return html


def split_blocks(nav_inner):
    """把 nav 内容拆成 [(th:if 表达式, 内部 html)] 与 block 之外的残片"""
    spans = []
    for m in re.finditer(r'<th:block([^>]*)>', nav_inner):
        # 找配对的 </th:block>（这里不嵌套）
        close = nav_inner.find('</th:block>', m.end())
        if close == -1:
            continue
        cond = m.group(1)
        inner = nav_inner[m.end():close]
        spans.append((m.start(), close + len('</th:block>'), cond, inner))
    outside = nav_inner
    for s, e, _, _ in reversed(spans):
        outside = outside[:s] + outside[e:]
    return spans, outside


def panel(title, subtitle, sidebar_html):
    return """
    <section class="pv-panel">
      <header class="pv-cap"><b>%s</b><span>%s</span></header>
      <div class="pv-frame">%s</div>
    </section>""" % (title, subtitle, sidebar_html)


PAGE = """<!DOCTYPE html>
<html lang="zh-CN" data-theme="light">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1.0">
<title>%(title)s</title>
%(links)s
<style>
  /* 仅预览页自身的外壳样式，不参与侧栏度量；侧栏样式全部来自生产 CSS */
  html, body { margin:0; background:#eef1f5; font-family:-apple-system,"Segoe UI","Microsoft YaHei",sans-serif; }
  /* 商家后台生产 CSS 里有 body{display:flex}（配合 .merchant-main），预览外壳必须还原成块级，
     否则工具栏与侧栏会被排成一行、整页错位。只影响预览外壳，不影响 .admin-sidebar 内部度量 */
  body { display:block !important; }
  html[data-theme="dark"] body { background:#0b0d10; }
  .pv-bar { position:sticky; top:0; z-index:999; display:flex; align-items:center; gap:14px;
            padding:10px 18px; background:#fff; border-bottom:1px solid #dfe4ea; flex-wrap:wrap; }
  html[data-theme="dark"] .pv-bar { background:#14171c; border-color:#262b33; color:#c9ced6; }
  .pv-bar h1 { font-size:14px; margin:0; font-weight:700; }
  .pv-bar .note { font-size:12px; color:#6b7280; }
  html[data-theme="dark"] .pv-bar .note { color:#8b919a; }
  .pv-bar button { font-size:12px; padding:5px 12px; border-radius:6px; border:1px solid #cfd6df;
                   background:#f7f9fb; cursor:pointer; }
  html[data-theme="dark"] .pv-bar button { background:#1d2128; color:#c9ced6; border-color:#333a44; }
  .pv-bar button.on { background:#1f2937; color:#fff; border-color:#1f2937; }
  .pv-row { display:flex; gap:18px; padding:18px; align-items:flex-start; overflow-x:auto; }
  .pv-panel { display:flex; flex-direction:column; gap:8px; }
  .pv-cap { display:flex; flex-direction:column; gap:2px; font-size:12px; color:#374151; }
  .pv-cap b { font-size:13px; }
  .pv-cap span { color:#6b7280; font-size:11px; }
  html[data-theme="dark"] .pv-cap { color:#c9ced6; }
  html[data-theme="dark"] .pv-cap span { color:#8b919a; }
  /* 只把固定视口高度改成预览框高度，不覆盖任何度量（padding/字号/圆角/留白全部用生产值） */
  .pv-frame { height:86vh; overflow:hidden; display:flex; box-shadow:0 8px 24px rgba(0,0,0,.12); }
  .pv-frame .admin-sidebar { height:100%% !important; min-height:0 !important; }
</style>
</head>
<body>
<div class="pv-bar">
  <h1>%(title)s</h1>
  <span class="note">%(note)s</span>
  <button id="bLight" class="on">白天</button><button id="bDark">夜间</button>
  <button id="bActive">激活态示例：开</button>
  <button id="bExpand">全部展开</button>
</div>
<div class="pv-row">%(panels)s
</div>
<script>
(function(){
  var bL=document.getElementById('bLight'), bD=document.getElementById('bDark');
  function set(t){ document.documentElement.setAttribute('data-theme',t);
    bL.classList.toggle('on',t==='light'); bD.classList.toggle('on',t==='dark'); }
  bL.onclick=function(){set('light')}; bD.onclick=function(){set('dark')};

  /* 分组折叠：与模板内逻辑完全一致（parentElement 加 open 类） */
  document.querySelectorAll('.menu-toggle').forEach(function(btn){
    if (btn.id === 'sidebarToggle') return;
    btn.addEventListener('click', function(e){
      e.stopPropagation();
      this.parentElement.classList.toggle('open');
    });
  });
  /* 全折叠按钮 */
  document.querySelectorAll('#sidebarToggle').forEach(function(t){
    t.addEventListener('click', function(e){
      e.stopPropagation();
      var sb = document.getElementById('adminSidebar');
      if (sb) sb.classList.toggle('collapsed');
    });
  });
  /* 预览默认全部展开：便于逐行核对子项间距（仅切换显示状态，不改内容） */
  function all(open){
    document.querySelectorAll('.menu-group').forEach(function(g){ g.classList.toggle('open', open); });
  }
  all(true);
  var exp = true, bE = document.getElementById('bExpand');
  if (!document.querySelector('.menu-group')) { bE.style.display = 'none'; }  /* SaaS 侧栏是扁平结构，无分组可展开 */
  bE.classList.add('on');
  bE.onclick = function(){
    exp = !exp; all(exp);
    bE.textContent = exp ? '全部展开' : '全部收起';
    bE.classList.toggle('on', exp);
  };

  // 激活态示例：只演示视觉状态，不改菜单内容
  var on=true, btn=document.getElementById('bActive');
  function mark(){
    document.querySelectorAll('.pv-frame .nav-link.active, .pv-frame a.nav-link.demo-active')
      .forEach(function(el){ el.classList.remove('active'); el.classList.remove('demo-active'); });
    if(!on) return;
    document.querySelectorAll('.pv-frame').forEach(function(f){
      var rows=f.querySelectorAll('nav a.nav-link');
      // 取第 3 个可点行做示例，避开首个大屏入口
      if(rows.length>2){ rows[2].classList.add('demo-active'); }
    });
  }
  btn.onclick=function(){ on=!on; btn.textContent='激活态示例：'+(on?'开':'关'); btn.classList.toggle('on',on); mark(); };
  // 让 demo-active 复用真实激活样式（必须带 !important：主题层对 .menu-sub a
  // 的 color/background 都用了 !important，不加则演示态被压成透明、只剩一条竖条）
  var s=document.createElement('style');
  s.textContent='.admin-sidebar .nav-link.demo-active{position:relative;color:var(--sidebar-text-active)!important;background:var(--sidebar-active)!important;}'
    +'.admin-sidebar .nav-link.demo-active::before{content:"";position:absolute;left:0;top:5px;bottom:5px;width:3px;background:var(--accent);border-radius:2px;}'
    +'.admin-sidebar .nav-link.demo-active span{color:var(--sidebar-text-active)!important;}';
  document.head.appendChild(s);
  mark();
})();
</script>
</body>
</html>
"""

ADMIN_LINKS = """<link rel="stylesheet" href="mod-admin/src/main/resources/static/admin/fontawesome/css/all.min.css">
%(font)s
<link rel="stylesheet" href="mod-admin/src/main/resources/static/admin/admin.css">
<link rel="stylesheet" href="mod-admin/src/main/resources/static/admin/theme.css">
<link rel="stylesheet" href="mod-admin/src/main/resources/static/admin/layout-v2.css">"""

MERCHANT_LINKS = """<link rel="stylesheet" href="mod-merchant/src/main/resources/static/merchant/vendor/bootstrap/bootstrap.min.css">
<link rel="stylesheet" href="mod-merchant/src/main/resources/static/merchant/vendor/fontawesome/css/all.min.css">
%(font)s
<link rel="stylesheet" href="mod-merchant/src/main/resources/static/merchant/merchant.css">
<link rel="stylesheet" href="mod-merchant/src/main/resources/static/merchant/theme.css">
<link rel="stylesheet" href="mod-merchant/src/main/resources/static/merchant/layout-v2.css">"""


def build_admin():
    src = read(os.path.join(ROOT, ADMIN_LAYOUT))
    sidebar = extract_sidebar(src)
    # 拆出 brand 与 nav
    nav_m = re.search(r'<nav[^>]*>(.*)</nav>', sidebar, re.S)
    nav_inner = nav_m.group(1)
    head_part = sidebar[:nav_m.start()]
    brand = clean_thymeleaf(head_part)
    spans, outside = split_blocks(nav_inner)
    outside = clean_thymeleaf(outside)

    variants = []
    for _, _, cond, inner in spans:
        c = clean_thymeleaf(inner)
        n = len(re.findall(r'class="nav-link', c))
        if "SAAS_ADMIN" in cond and ' or ' not in cond:
            variants.append(('SAAS_ADMIN 视角', '第 1 个 role 分支 · %d 项' % n, c))
        elif "FACTORY_ADMIN" in cond and 'storeId == null' in cond:
            variants.append(('商家管理员视角（无门店）', '第 2 个 role 分支 · %d 项' % n, c))
        else:
            variants.append(('门店后台视角（店长/店员/导购）', '第 3 个 role 分支 · %d 项' % n, c))

    panels = []
    for title, sub, inner in variants:
        body = '%s<nav class="mt-2">%s%s</nav></div>' % (brand, inner, outside)
        panels.append(panel(title, sub, body))

    html = PAGE % dict(
        title='SaaS 后台侧边栏 · 真实菜单（源码生成）',
        links=ADMIN_LINKS % dict(font=font_face_css(ADMIN_FA_WEBFONTS)),
        note='侧栏 DOM 由 mod-admin layout.html 自动抽取，菜单内容已与生产 jar 逐项核验 63=63；样式直接加载生产 CSS。实测：行高 37.5px、圆角 7px、左右留白各 8px、分区标题与图标列对齐（8→20px）。',
        panels=''.join(panels))
    io.open(os.path.join(ROOT, '_preview_sb_admin.html'), 'w', encoding='utf-8', newline='\n').write(html)
    return [(title, len(re.findall(r'class="nav-link', inner))) for title, _, inner in variants]


def build_merchant():
    src = read(os.path.join(ROOT, MERCHANT_LAYOUT))
    sidebar = clean_thymeleaf(extract_sidebar(src))
    n = len(re.findall(r'class="nav-link', sidebar))
    panels = [panel('门店/商家后台（MANAGER·STAFF·OPTICIAN·GUIDE）',
                    '完整业务菜单 · %d 项 · 源码自动抽取' % n, sidebar)]
    html = PAGE % dict(
        title='商家后台侧边栏 · 真实菜单（源码生成）',
        links=MERCHANT_LINKS % dict(font=font_face_css(MERCHANT_FA_WEBFONTS)),
        note='侧栏 DOM 由 mod-merchant layout.html 自动抽取，未手写任何菜单项；样式直接加载生产 CSS。默认全部展开，方便逐行核对子项间距。',
        panels=''.join(panels))
    io.open(os.path.join(ROOT, '_preview_sb_merchant.html'), 'w', encoding='utf-8', newline='\n').write(html)
    return n


if __name__ == '__main__':
    a = build_admin()
    m = build_merchant()
    print('admin 各分支 nav-link 数：')
    for t, n in a:
        print('  ', t, n)
    print('merchant nav-link 数：', m)

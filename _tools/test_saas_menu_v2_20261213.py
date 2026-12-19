#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""test_saas_menu_v2_20261213.py
用 layout.html 真实 sidebar 片段（含高亮脚本与折叠脚本）+ 生产 CSS 链，
在无头 Edge 里做真实点击验收：折叠开合、aria、localStorage 记忆、
当前页所在组强制展开、新皮肤是否压过 admin.css/theme.css、文字对比度。
"""
import io, os, re, json, subprocess, html, time

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
EDGE = r'C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe'
STATIC = os.path.join(ROOT, 'mod-admin', 'src', 'main', 'resources', 'static', 'admin')
LAYOUT = os.path.join(ROOT, 'mod-admin', 'src', 'main', 'resources', 'templates', 'admin', 'layout.html')
TMP = os.path.join(ROOT, '_preview', '_shots_saas_v2')
os.makedirs(TMP, exist_ok=True)


def win(p):
    return subprocess.check_output(['cygpath', '-w', p], text=True).strip()


def furl(p):
    return 'file:///' + win(p).replace('\\', '/')


lay = io.open(LAYOUT, encoding='utf-8').read()
frag = re.search(r'<div th:fragment="sidebar">(.*?)\n</div>\s*\n\s*<div th:fragment="header',
                 lay, re.S).group(1)
# 只取 SaaS 角色的菜单块（门店角色块是旧分区标题，与本用例无关）
saas_items = re.search(r"role == 'SAAS_ADMIN'\}\">(.*?)</th:block>", frag, re.S).group(1)
saas_items = re.sub(r'th:href="@\{([^}]+)\}"', r'href="\1"', saas_items)
# 真实的两段脚本（当前页高亮 + 分组折叠），逐字复用
scripts = '\n'.join(re.findall(r'<script[^>]*>.*?</script>', frag, re.S))
# 生产代码读 location.pathname；测试页里换成可注入变量，等价于「当前停在某个后台页」
scripts_for_test = scripts.replace('location.pathname', '(window.__PATH || location.pathname)')
print('抽取脚本段: %d 个, 共 %d 字符' % (len(re.findall(r'<script[^>]*>.*?</script>', frag, re.S)), len(scripts)))

TEST_JS = r"""
(function () {
 var __done = false;
 function run() {
 if (__done) { return; }
 __done = true;
 try {
  function lum(c){
    var m = c.match(/[\d.]+/g).slice(0,3).map(function(v){v=+v/255;return v<=0.03928?v/12.92:Math.pow((v+0.055)/1.055,2.4);});
    return 0.2126*m[0]+0.7152*m[1]+0.0722*m[2];
  }
  function ratio(a,b){var l1=lum(a),l2=lum(b),hi=Math.max(l1,l2),lo=Math.min(l1,l2);return +((hi+0.05)/(lo+0.05)).toFixed(2);}
  var o = {};
  o.menuScriptLoaded = !!window.__lcMenuV2;
  o.highlightLoaded = !!window.__lcSidebarHighlight;
  var groups = document.querySelectorAll('.menu-group');
  o.groupCount = groups.length;
  o.linkCount = document.querySelectorAll('.menu-group .nav-link').length;
  o.closedOnLoad = [].filter.call(groups, function(g){return g.classList.contains('closed');})
                    .map(function(g){return g.getAttribute('data-group');});
  var act = document.querySelector('.nav-link.active');
  o.__path = window.__PATH || location.pathname;
  o.activeHref = act ? act.getAttribute('href') : null;
  o.activeGroup = act ? act.closest('.menu-group').getAttribute('data-group') : null;
  o.activeGroupOpen = act ? !act.closest('.menu-group').classList.contains('closed') : null;

  var g = document.querySelector('[data-group="quota"]');
  var btn = g.querySelector('.menu-toggle');
  var body = g.querySelector('.menu-body');
  var startClosed = g.classList.contains('closed');
  btn.click();
  o.click1 = {closed: g.classList.contains('closed'), aria: btn.getAttribute('aria-expanded'),
              bodyDisplay: getComputedStyle(body).display,
              chev: getComputedStyle(btn.querySelector('.mt-chev')).transform};
  o.stored1 = (function(){try{return localStorage.getItem('lc.admin.menu.collapsed');}catch(e){return 'ERR:'+e.name;}})();
  btn.click();
  o.click2 = {closed: g.classList.contains('closed'), aria: btn.getAttribute('aria-expanded'),
              bodyDisplay: getComputedStyle(body).display};
  o.stored2 = (function(){try{return localStorage.getItem('lc.admin.menu.collapsed');}catch(e){return 'ERR';}})();
  o.toggled = (o.click1.closed !== startClosed) && (o.click2.closed === startClosed);

  var sb = getComputedStyle(document.querySelector('.admin-sidebar'));
  o.sidebarBg = sb.backgroundColor;
  var brand = document.querySelector('.admin-sidebar .brand');
  o.brand = {color: getComputedStyle(brand).color, border: getComputedStyle(brand).borderBottomColor};
  var link = document.querySelector('.menu-body .nav-link');
  var lc = getComputedStyle(link);
  o.link = {color: lc.color, font: lc.fontSize, pad: lc.paddingTop + '/' + lc.paddingLeft};
  o.active = {bg: getComputedStyle(act).backgroundColor, color: getComputedStyle(act).color};
  o.toggleColor = getComputedStyle(document.querySelector('.menu-toggle')).color;
  var bg = 'rgb(244,247,247)';
  o.contrast = {
    link_on_sidebar: ratio(lc.color, bg),
    toggle_on_sidebar: ratio(o.toggleColor, bg),
    brand_on_sidebar: ratio(getComputedStyle(brand).color, bg),
    active_on_soft: ratio(getComputedStyle(act).color, 'rgb(234,244,241)'),
    chev_on_sidebar: ratio('rgb(107,132,124)', bg)
  };
  var nav = document.querySelector('.admin-sidebar nav');
  o.navOverflow = nav.scrollWidth - nav.clientWidth;
  o.docOverflow = document.documentElement.scrollWidth - document.documentElement.clientWidth;

  o.readyState = document.readyState;
  o.errs = window.__err || [];
  var pre = document.createElement('pre');
  pre.id = 't-out'; pre.textContent = JSON.stringify(o);
  document.body.appendChild(pre);
 } catch (e) {
  var p = document.createElement('pre'); p.id = 't-out';
  p.textContent = JSON.stringify({error: String(e && e.message || e), stack: String(e && e.stack || '').slice(0, 240)});
  document.body.appendChild(p);
 }
 }
 document.addEventListener('DOMContentLoaded', run);
 setTimeout(run, 2500);
})();
"""

CSS = ['fontawesome/css/all.min.css', 'admin.css', 'theme.css', 'layout-v2.css',
       'store-spec.css', 'saas-menu-v2.css', 'saas-ops-v2.css']
# 内联而不是外链：无头 Edge 在 --virtual-time-budget 下遇到外部 CSS 会推迟
# DOMContentLoaded/load，导致页面脚本根本不跑（踩过一次）。内联保持原加载顺序，
# 级联与特异性结果与生产一致。
# 用外链还原生产的加载顺序与层叠关系（内联曾把级联搞坏，别再用）
links = '\n'.join('<link rel="stylesheet" href="%s">' % furl(os.path.join(STATIC, _c)) for _c in CSS)


def build(mode):
    preset = ''
    if mode == 'fresh':
        # 等价于登录后停在控制台：让高亮脚本自己点亮「控制台」
        preset = "<script>window.__PATH='/admin/dashboard';</script>"
    if mode == 'saved':
        # 上次把 quota 组收起；本次正好落在额度管理 → 必须被强制展开
        preset = "<script>try{localStorage.setItem('lc.admin.menu.collapsed','{\"quota\":true}');}catch(e){}</script>"
        preset += "<script>window.__PATH='/admin/quota/tryon';</script>"
    page = """<!DOCTYPE html><html lang="zh-CN" data-theme="light"><head><meta charset="UTF-8">
%s
<style>body{margin:0}</style>
%s
</head><body>
<script>
window.__err = [];
window.onerror = function (m, s, l, c) { window.__err.push(String(m) + ' @' + l + ':' + c); };
setTimeout(function () {
  if (!document.getElementById('t-out')) {
    var p = document.createElement('pre'); p.id = 't-out';
    p.textContent = JSON.stringify({error: 'NO_RUN', errs: window.__err, rs: document.readyState});
    document.body.appendChild(p);
  }
}, 60000);
</script>
<div class="admin-wrapper"><div class="admin-sidebar">
<div class="brand fw-bold p-3"><i class="fas fa-glasses me-2"></i>LensCabin</div>
<nav class="mt-2">
%s
</nav>
%s
</div></div>
<script>
%s
</script>
</body></html>""" % (links, preset, saas_items, scripts_for_test, TEST_JS)
    p = os.path.join(TMP, '_harness_%s.html' % mode)
    io.open(p, 'w', encoding='utf-8').write(page)
    return p


def run(mode):
    build(mode)  # 先按当前源码生成测试页，别跑到上一次的旧文件
    prof = os.path.join(TMP, '_prof_t_%s_%d' % (mode, int(time.time() * 1000)))
    cmd = [EDGE, '--headless', '--disable-gpu', '--no-sandbox', '--allow-file-access-from-files',
           '--no-first-run', '--user-data-dir=' + win(prof), '--virtual-time-budget=9000',
           '--window-size=1200,760', '--dump-dom', furl(os.path.join(TMP, '_harness_%s.html' % mode))]
    r = subprocess.run(cmd, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, timeout=120)
    dom = r.stdout.decode('utf-8', errors='replace')
    m2 = re.search(r'<pre[^>]*id="t-out"[^>]*>(.*?)</pre>', dom, re.S)
    if not m2:
        print('[%s] t-out 未找到 dom_len=%d' % (mode, len(dom)))
        return None
    return json.loads(html.unescape(m2.group(1)))


ok = True


def check(name, cond, detail=''):
    global ok
    if not cond:
        ok = False
    print('  %-42s %s %s' % (name, 'PASS' if cond else 'FAIL', detail))


print('\n=== 用例 A：首次访问（无记忆，当前页=控制台） ===')
a = run('fresh')
if not a:
    ok = False
elif 'error' in a:
    ok = False
    print('  JS 异常:', a.get('error'), '| errs=', a.get('errs'), '|', (a.get('stack') or '')[:140])
else:
    check('两段脚本都执行了', a['menuScriptLoaded'] and a['highlightLoaded'],
          'menu=%s highlight=%s' % (a['menuScriptLoaded'], a['highlightLoaded']))
    check('6 个分组 / 15 条链接', a['groupCount'] == 6 and a['linkCount'] == 15,
          '%d 组 / %d 条' % (a['groupCount'], a['linkCount']))
    check('默认全部展开', a['closedOnLoad'] == [], a['closedOnLoad'])
    check('高亮点在控制台', a['activeHref'] == '/admin/dashboard', a['activeHref'])
    check('当前页组=overview 且展开', a['activeGroup'] == 'overview' and a['activeGroupOpen'] is True,
          '%s open=%s' % (a['activeGroup'], a['activeGroupOpen']))
    check('点击可开合（两次回到原状）', a['toggled'] is True)
    check('收起后 display=none', a['click1']['bodyDisplay'] == 'none', a['click1']['bodyDisplay'])
    check('收起后 aria-expanded=false', a['click1']['aria'] == 'false', a['click1']['aria'])
    check('箭头旋转生效', 'matrix' in a['click1']['chev'], a['click1']['chev'][:26])
    check('localStorage 记下收起', '"quota":true' in (a['stored1'] or ''), a['stored1'])
    check('localStorage 记下展开', '"quota":false' in (a['stored2'] or ''), a['stored2'])
    print('  侧栏底色 %s / 品牌字 %s' % (a['sidebarBg'], a['brand']['color']))
    print('  菜单项 %s %s / 选中 %s on %s' % (a['link']['color'], a['link']['font'],
                                              a['active']['color'], a['active']['bg']))
    print('  对比度 %s' % a['contrast'])
    check('侧栏已换浅底 #F4F7F7', a['sidebarBg'] == 'rgb(244, 247, 247)', a['sidebarBg'])
    check('品牌字已转深色', a['brand']['color'] == 'rgb(15, 23, 40)', a['brand']['color'])
    check('菜单项对比度 >=4.5', a['contrast']['link_on_sidebar'] >= 4.5, a['contrast']['link_on_sidebar'])
    check('分组标题对比度 >=4.5', a['contrast']['toggle_on_sidebar'] >= 4.5, a['contrast']['toggle_on_sidebar'])
    check('选中项对比度 >=4.5', a['contrast']['active_on_soft'] >= 4.5, a['contrast']['active_on_soft'])
    check('侧栏无横向溢出', a['navOverflow'] <= 0, a['navOverflow'])
    check('页面无横向溢出', a['docOverflow'] <= 0, a['docOverflow'])

print('\n=== 用例 B：上次收起 quota 组，当前页恰好停在额度管理 ===')
b = run('saved')
if not b:
    ok = False
elif 'error' in b:
    ok = False
    print('  JS 异常:', b['error'])
else:
    check('高亮点在额度管理', b['activeHref'] == '/admin/quota/tryon', b['activeHref'])
    check('当前页组被强制展开', b['activeGroupOpen'] is True and b['activeGroup'] == 'quota',
          'activeGroup=%s open=%s' % (b['activeGroup'], b['activeGroupOpen']))

print('\nRESULT=%s' % ('PASS' if ok else 'FAIL'))
raise SystemExit(0 if ok else 1)

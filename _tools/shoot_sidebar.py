#!/usr/bin/env python
# -*- coding: utf-8 -*-
"""
侧边栏「前后对比」精确取景（2026-10-27）

为什么要有这个脚本：
    上一版对比图是用 PIL 硬编码裁剪坐标拼的 —— 结果右边一大片空白、
    右上格内容被裁、上下两格宽度不一致，用户一眼：「你看你图，啥样」。
    根因是**裁剪框靠猜**。这里改成：页面内用 JS 把要对比的区块隔离出来、
    固定成一个已知尺寸的画框（.pv-frame），截图后按 JS 报回来的真实 rect 裁。
    同一场景的「修复前 / 修复后」用**完全相同的画框尺寸**，所以能严格对齐。

用法：
    python _tools/shoot_sidebar.py <预览页 html> <场景> <输出 png>
场景：
    admin_stock         SaaS 后台「进销存管理」行（含徽章）
    admin_active        SaaS 后台二级菜单激活态
    merchant_collapsed  商家后台侧栏收起态
    merchant_top        商家后台侧栏顶部

要对比「别的版本」时，先用旧提交重建一份预览页，再拍 —— 不要翻旧截图（代码已改，旧图对不上）：
    FILES="mod-admin/.../templates/admin/layout.html mod-merchant/.../templates/merchant/layout.html
           mod-admin/.../static/admin/{admin,theme,layout-v2}.css
           mod-merchant/.../static/merchant/{merchant,theme,layout-v2}.css"
    for f in $FILES; do mkdir -p "_tmp_pre/$(dirname $f)"; git show <commit>:$f > "_tmp_pre/$f"; done
    cp -r <两处 fontawesome / bootstrap 静态资源> _tmp_pre/...   # 相对路径引 CSS，缺一个就全白
    cp _tools/gen_sidebar_preview.py _tmp_pre/_tools/
    python _tmp_pre/_tools/gen_sidebar_preview.py              # 产出 _tmp_pre/_preview_sb_*.html
    python _tools/shoot_sidebar.py _tmp_pre/_preview_sb_admin.html admin_stock _shot_old.png
"""
import io
import json
import os
import re
import subprocess
import sys

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), '..'))
EDGE = r'C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe'
DPR = 3
FRAME_H = 300          # 画框（侧栏可见区）逻辑高度
WIN = (900, 760)       # 浏览器视口：够容纳 230px 侧栏 + 留白

# 每个场景：怎么选面板 / 怎么定位到要看的行 / 是否需要先做某个状态切换
SCENES = {
    'admin_stock': {
        'pick': "(rows0[j].textContent||'').indexOf('进销存管理')>=0",
        'anchor': "text.indexOf('进销存管理')>=0",   # 锚点行滚到画框正中，两版同一位置
        'pre': "",
    },
    'admin_active': {
        'pick': "!!sb.querySelector('.menu-sub a.nav-link')",
        'anchor': "text.indexOf('原材料')>=0 || text.indexOf('采购')>=0",
        'pre': """
  var rows=frame.querySelectorAll('nav a.nav-link');
  var pick=null;
  for(var i=0;i<rows.length;i++){ if(rows[i].closest('.menu-sub')){pick=rows[i];break;} }
  if(pick){pick.classList.add('active2');}
""",
    },
    'merchant_collapsed': {
        'pick': "true",
        'anchor': "false",
        'crop_w': 230,      # 收起后侧栏只有 60px，但取景固定 230 让「溢出/被裁」可见
        'pre': """
  var sb=document.getElementById('adminSidebar'); if(sb) sb.classList.add('collapsed');
""",
    },
    'merchant_top': {
        'pick': "true",
        'anchor': "false",
        'crop_w': 230,
        'pre': "",
    },
    # 键盘焦点环：真实调 el.focus()（不是伪造类名），:focus-visible 会真实匹配
    'focus': {
        'pick': "true",
        'anchor': "false",
        'crop_w': 230,
        'pre': """
  var lk=frame.querySelectorAll('nav a.nav-link');
  var target=null;
  for(var i=0;i<lk.length;i++){ if(!lk[i].closest('.menu-sub') && !lk[i].classList.contains('active')){target=lk[i];break;} }
  if(target) target.focus();
""",
    },
    # 分组标题：验收「去掉 emoji 后每个标题只剩一个 FA 图标」（2026-10-27）
    # 锚点用第一个分组标题，画框加高到能同时看到 3 个分组，才看得出去重效果
    'admin_sections': {
        'pick': "(rows0[j].textContent||'').indexOf('进销存管理')>=0",
        'anchor': "text.indexOf('交易管理')>=0",
        'crop_w': 230,
        'frame_h': 520,
        'pre': "",
    },
    # 滚到底：看菜单末尾离侧栏底边还剩多少空白（两个后台应一致）
    'scroll_bottom': {
        'pick': "true",
        'anchor': "false",
        'crop_w': 230,
        'pre': """
  var sc=frame.querySelector('.admin-sidebar nav');
  if(sc) sc.scrollTop = sc.scrollHeight;
""",
    },
}

PROBE = r"""
<pre id="__M" style="display:none"></pre>
<script>
window.addEventListener('load', function(){
  setTimeout(function(){
    var out = {};
    try {
      // 1) 选出要观察的那一个面板
      var panels = [].slice.call(document.querySelectorAll('.pv-panel'));
      var chosen = null, frame = null;
      for (var i=0;i<panels.length;i++){
        var sb = panels[i].querySelector('.admin-sidebar');
        if(!sb) continue;
        var txt = sb.textContent || '';
        var rows0 = [].slice.call(sb.querySelectorAll('nav a.nav-link, nav button.menu-toggle'));
        var ok = false;
        for (var j=0;j<rows0.length;j++){ if (__PICK__) { ok = true; break; } }
        if (!ok) continue;
        chosen = panels[i]; frame = chosen.querySelector('.pv-frame'); break;
      }
      if (!chosen) { out.err = 'no panel matched'; }
      else {
        // 2) 隔离：只留这一个面板，去掉工具栏与外边距
        panels.forEach(function(p){ if(p!==chosen) p.style.display='none'; });
        var bar = document.querySelector('.pv-bar'); if(bar) bar.style.display='none';
        var row = document.querySelector('.pv-row');
        row.style.padding='0'; row.style.gap='0';
        chosen.style.gap='0';
        var cap = chosen.querySelector('.pv-cap'); if(cap) cap.style.display='none';
        document.body.style.margin='0';

        // 3) 固定画框尺寸（只改视口高度，不改任何侧栏度量）
        frame.style.height = __FRAME_H__ + 'px';
        frame.style.boxShadow = 'none';

        // 3b) 关掉 CSS 过渡：headless 的 virtual-time 下 transition 不会推进，
        //     读宽度会停在起始值（曾因此误判「收起无效」）。只禁动画，不改任何度量。
        var kill = document.createElement('style');
        kill.textContent = '*{transition:none !important; animation:none !important;}';
        document.head.appendChild(kill);

        // 4) 场景专属的状态准备
        __PRE__

        // 5) 滚动到锚点行居中（在 frame 内滚，不改行距）
        var sb2 = frame.querySelector('.admin-sidebar');
        var navs = [].slice.call(frame.querySelectorAll('*')).filter(function(el){
          var cs = getComputedStyle(el);
          return /auto|scroll/.test(cs.overflowY) && el.scrollHeight > el.clientHeight + 2;
        });
        var anchor = null;
        var rows = [].slice.call(frame.querySelectorAll('nav a.nav-link, nav button.menu-toggle, .sidebar-section-title'));
        for (var k=0;k<rows.length;k++){ var text = rows[k].textContent || ''; if (__ANCHOR__) { anchor = rows[k]; break; } }
        if (anchor && navs.length){
          var scroller = navs[0];
          var fr = frame.getBoundingClientRect();
          var ar = anchor.getBoundingClientRect();
          var delta = (ar.top + ar.height/2) - (fr.top + fr.height/2);
          scroller.scrollTop = scroller.scrollTop + delta;
        }

        // 6) 等一帧，量最终 rect
        setTimeout(function(){
          var f = frame.getBoundingClientRect();
          out.frame = {x:f.x, y:f.y, w:f.width, h:f.height};
          out.sidebarW = sb2 ? sb2.getBoundingClientRect().width : null;
          if (anchor){
            var a2 = anchor.getBoundingClientRect();
            out.anchor = {x:a2.x, y:a2.y, w:a2.width, h:a2.height,
                          relY:a2.y - f.top, relH:a2.height,
                          cls:anchor.className, text:(anchor.textContent||'').replace(/\s+/g,' ').trim().slice(0,40)};
          }
          var badge = frame.querySelector('.nav-link .badge');
          if (badge){ var b = badge.getBoundingClientRect(), bcs=getComputedStyle(badge);
            out.badge = {w:b.width, h:b.height, bg:bcs.backgroundColor, color:bcs.color}; }
          out.docH = document.documentElement.scrollHeight;
          document.getElementById('__M').textContent = '@@' + JSON.stringify(out) + '@@';
        }, 420);
      }
    } catch(e){
      out.err = String(e);
      document.getElementById('__M').textContent = '@@' + JSON.stringify(out) + '@@';
    }
  }, 350);
});
</script>
"""


def build_probe(src_html, scene):
    s = SCENES[scene]
    js = (PROBE
          .replace('__PICK__', s['pick'])
          .replace('__ANCHOR__', s['anchor'])
          .replace('__PRE__', s['pre'])
          .replace('__FRAME_H__', str(s.get('frame_h') or FRAME_H)))
    html = io.open(src_html, encoding='utf-8').read()
    return html.replace('</body>', js + '</body>')


def run_edge(url, extra):
    cmd = [EDGE, '--headless=new', '--disable-gpu', '--hide-scrollbars',
           '--force-device-scale-factor=%d' % DPR,
           '--window-size=%d,%d' % WIN,
           '--virtual-time-budget=5000'] + extra + [url]
    p = subprocess.run(cmd, capture_output=True)
    return p.stdout.decode('utf-8', 'replace')


def shoot(src_html, scene, out_png):
    # 探针页必须与被测页同目录：预览页用相对路径引生产 CSS，换目录会全部 404
    src_html = os.path.abspath(src_html)
    work = os.path.join(os.path.dirname(src_html), '_probe_%s.html' % scene)
    io.open(work, 'w', encoding='utf-8', newline='\n').write(build_probe(src_html, scene))
    url = 'file:///' + os.path.abspath(work).replace('\\', '/')

    dom = run_edge(url, ['--dump-dom'])
    m = re.search(r'@@(.*?)@@', dom, re.S)
    if not m:
        raise SystemExit('探针无输出（scene=%s）' % scene)
    info = json.loads(m.group(1))
    if 'err' in info:
        raise SystemExit('探针报错：' + info['err'])

    png = os.path.abspath(out_png)
    if os.path.exists(png):
        os.remove(png)
    run_edge(url, ['--screenshot=' + png])
    if not os.path.exists(png):
        raise SystemExit('截图未生成：' + png)

    from PIL import Image
    im = Image.open(png)
    f = info['frame']
    cw = SCENES[scene].get('crop_w') or f['w']
    box = (int(round(f['x'] * DPR)), int(round(f['y'] * DPR)),
           int(round((f['x'] + cw) * DPR)), int(round((f['y'] + f['h']) * DPR)))
    crop = im.crop(box)
    crop.save(out_png)
    info['crop'] = box
    info['cropSize'] = crop.size
    io.open(os.path.splitext(out_png)[0] + '.json', 'w', encoding='utf-8', newline='\n').write(
        json.dumps(info, ensure_ascii=False, indent=1))
    return info


if __name__ == '__main__':
    if len(sys.argv) < 4:
        print(__doc__)
        raise SystemExit(1)
    info = shoot(sys.argv[1], sys.argv[2], sys.argv[3])
    print(json.dumps(info, ensure_ascii=False, indent=1))

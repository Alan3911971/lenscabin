#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""probe_saas_v2_20261213.py —— 对设计稿做计算样式/溢出/IA 计数取证。"""
import os, subprocess, re, json, tempfile

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
EDGE = r'C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe'
SRC = os.path.join(ROOT, '_preview', '_design', 'saas-console-v2-preview.html')
OUT = os.path.join(ROOT, '_preview', '_shots_saas_v2')
os.makedirs(OUT, exist_ok=True)

DIAG = r"""
<script>
window.addEventListener('load', function () {
  function q(s){return document.querySelector(s);}
  var r = {};
  var svg = q('.it svg');
  if (svg) {
    var bb = svg.getBBox();
    var cs = getComputedStyle(svg);
    r.icon = {bbox:[+bb.width.toFixed(1), +bb.height.toFixed(1)],
              stroke: cs.stroke, fill: cs.fill,
              size: cs.width + ' x ' + cs.height};
  }
  var ch = q('.grp-h .chev');
  if (ch) {
    var rc = ch.getBoundingClientRect(), cc = getComputedStyle(ch);
    r.chev = {w:+rc.width.toFixed(1), h:+rc.height.toFixed(1), font:cc.fontSize, text:ch.textContent};
  }
  var on = q('.it.on');
  if (on) {
    var bc = getComputedStyle(on, '::before');
    r.activeBar = {width: bc.width, background: bc.backgroundColor, left: bc.left};
  }
  r.doc = {scrollW: document.documentElement.scrollWidth, clientW: document.documentElement.clientWidth};
  r.frames = [].map.call(document.querySelectorAll('.frame .app'), function (a, i) {
    var main = a.querySelector('.main'), p = a.querySelector('.panel');
    return {i:i, appW: Math.round(a.getBoundingClientRect().width),
            mainSW: main.scrollWidth, mainCW: main.clientWidth,
            panelSW: p ? p.scrollWidth : -1, panelCW: p ? p.clientWidth : -1};
  });
  var f0 = document.querySelector('.frame .side');
  r.ia = {groups: f0.querySelectorAll('.grp').length,
          items: f0.querySelectorAll('.it').length,
          labels: [].map.call(f0.querySelectorAll('.it'), function(n){
            return n.textContent.replace(/\s+/g,' ').replace(/ ?\d+$/,'').trim();})};
  r.sideW = Math.round(f0.getBoundingClientRect().width);
  // 对比度：正文/次要对白卡
  function lum(c){
    var m = c.match(/[\d.]+/g).slice(0,3).map(function(v){v=+v/255;return v<=0.03928?v/12.92:Math.pow((v+0.055)/1.055,2.4);});
    return 0.2126*m[0]+0.7152*m[1]+0.0722*m[2];
  }
  function ratio(a,b){var l1=lum(a),l2=lum(b);var hi=Math.max(l1,l2),lo=Math.min(l1,l2);return +((hi+0.05)/(lo+0.05)).toFixed(2);}
  var body = getComputedStyle(document.body);
  var kpiL = q('.kpi .k-l'), kpiV = q('.kpi .k-v'), th = q('.dt th'), pill = q('.pill.ok');
  r.contrast = {
    body_on_deck: ratio(body.color, 'rgb(231,238,235)'),
    kpiLabel_on_card: ratio(getComputedStyle(kpiL).color, 'rgb(255,255,255)'),
    kpiValue_on_card: ratio(getComputedStyle(kpiV).color, 'rgb(255,255,255)'),
    th_on_soft2: ratio(getComputedStyle(th).color, 'rgb(244,249,247)'),
    okPill: ratio(getComputedStyle(pill).color, 'rgb(234,244,241)')
  };
  var pre = document.createElement('pre');
  pre.id = 'diag-out'; pre.textContent = JSON.stringify(r, null, 1);
  document.body.appendChild(pre);
});
</script>
"""

src = open(SRC, encoding='utf-8').read()
tmp = os.path.join(OUT, '_probe_page.html')
open(tmp, 'w', encoding='utf-8').write(src.replace('</body>', DIAG + '\n</body>'))


def win(p):
    return subprocess.check_output(['cygpath', '-w', p], text=True).strip()


def url(p):
    return 'file:///' + win(p).replace('\\', '/')


prof = os.path.join(OUT, '_prof_p2')
cmd = [EDGE, '--headless', '--disable-gpu', '--no-sandbox', '--allow-file-access-from-files',
       '--no-first-run', '--user-data-dir=' + win(prof), '--virtual-time-budget=3500',
       '--window-size=1240,4400', '--dump-dom', url(tmp)]
p = subprocess.run(cmd, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, timeout=120)
dom = p.stdout.decode('utf-8', errors='replace')
m = re.search(r'<pre[^>]*id="diag-out"[^>]*>(.*?)</pre>', dom, re.S)
if not m:
    print('diag-out 未找到 dom_len=%d' % len(dom))
    raise SystemExit(1)
import html
data = json.loads(html.unescape(m.group(1)))
print(json.dumps(data, ensure_ascii=False, indent=1))

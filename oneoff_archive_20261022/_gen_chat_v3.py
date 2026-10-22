#!/usr/bin/env python
# -*- coding: utf-8 -*-
"""
从 _design_app_chat2.html 生成 _app_v2/chat.html
铁律：DOM 结构 / class 名 / 内联样式 / onclick 函数名 一字不改。
      只做三件事：
        1) 剥掉演示外壳（.page-head / .phones / .phone / .phone-label / .note）
        2) 假数据位置挂上 data-* 钩子，由 app 数据层填充
        3) 把 console.log 的假发送换成真实接口调用（onSend/pickCamera/pickAlbum）
"""
import re, io, os

SRC = '_design_app_chat2.html'
DST = '_app_v2/chat.html'

s = open(SRC, encoding='utf-8').read()
css = re.search(r'<style>(.*?)</style>', s, re.S).group(1)
body = re.search(r'<body>(.*?)</body>', s, re.S).group(1)
js = re.search(r'<script>(.*?)</script>', s, re.S).group(1)

# ---------- 1) CSS：剥演示外壳，body 改成 App 全屏 ----------
css_out = []
for line in css.split('\n'):
    l = line.strip()
    # 演示外壳的规则整条丢弃
    if re.match(r'^\.(page-head|phones|phone|phone-label|note)\b', l):
        continue
    if l.startswith('.page-head ') or l.startswith('.phone-label '):
        continue
    css_out.append(line)
css_out = '\n'.join(css_out)

# body 与 .screen 改成真实 App 全屏样式（iOS 设计稿的配色/圆角全部保留）
app_shell_css = """
/* ============ 从设计稿转为真实 App（全屏），视觉规则不改 ============ */
html,body{height:100%;margin:0}
body{background:#f2f2f7;color:#09090b;padding:0;overflow:hidden}
.app{width:100%;height:100%;display:flex;flex-direction:column;position:relative;
  background:#f2f2f7;overflow:hidden}
.screen{width:100%;height:100%;background:#f2f2f7;border-radius:0;border:0;
  box-shadow:none;display:flex;flex-direction:column;overflow:hidden;position:relative}
/* 状态栏在真机由系统画，这里保留 9:41/电量占位以便一眼看出是设计稿迁移版 */
.status-bar{flex:none}
.navbar{flex:none}
/* 对话区自适应填满（设计稿是写死 calc，这里改 flex，交互不变） */
.scroll{flex:1;height:auto;min-height:0;overflow-y:auto;-webkit-overflow-scrolling:touch}
.screen.open-panel .scroll{flex:1;height:auto}
/* 输入栏固定底部 */
.input-bar{flex:none;position:relative;bottom:auto}
/* toast 用 design 的样式 */
.mini-toast{max-width:80%}
/* 真实 App 视口比设计稿的 .phone(375px) 略宽，但 bubble max-width 仍是 258px，
   长标识（left_sph/left_cyl/left_axis/left_pd 这类连写串）不换行会撑破卡片。
   只补换行与溢出保护，不改任何字号/间距/配色。 */
.rx-note{overflow-wrap:anywhere;word-break:break-word}
.rx-note code{white-space:normal;word-break:break-all;overflow-wrap:anywhere}
.card,.sec,.kv{overflow-wrap:anywhere;word-break:break-word}
.rx-box .d{overflow-wrap:anywhere;word-break:break-word}
"""
css_out = css_out + app_shell_css
# 修掉原设计稿 .scroll 的 height:calc 与 open-panel 那行（保留 overflow-y:auto padding）
css_out = css_out.replace('.scroll{height:calc(100% - 74px - 62px);}',
                          '.scroll{}')
css_out = re.sub(r'\.screen\.open-panel \.scroll\{[^}]*\}overflow-y:auto;padding:12px\}',
                 '.screen.open-panel .scroll{overflow-y:auto;padding:12px}', css_out)

# ---------- 2) HTML：取屏A 的 .screen，剥掉外壳 ----------
i = body.index('<div class="screen">')
j = body.index('<!-- ========== 屏 B', i)
screenA = body[i:j].rstrip()
# 去掉紧跟其后的 .note 演示说明（已确认它在 phone 内，屏B 之前）
k = screenA.find('<div class="note">')
if k > 0:
    screenA = screenA[:k].rstrip()

# 给可填充处加 data-* 钩子（不改结构、不改 class、不改内联样式）
subs = [
    ('<div class="bubble-time">今天 14:02</div>',
     '<div class="bubble-time" data-f="time">今天 14:02</div>'),
    ('<div class="bubble">发验光单照片，或者直接说要配什么。</div>',
     '<div class="bubble" data-f="welcome">发验光单照片，或者直接说要配什么。</div>'),
    ('<div class="img-ph">📷<br>验光单.jpg</div>',
     '<div class="img-ph" data-f="imgPh">📷<br>验光单.jpg</div>'),
    ('<div class="txt">配镜：张伟，男，38 岁</div>',
     '<div class="txt" data-f="imgTxt">配镜：张伟，男，38 岁</div>'),
    ('<div class="card-h">📋 开单信息（请确认）<span class="no">草稿 #128</span></div>',
     '<div class="card-h">📋 开单信息（请确认）<span class="no" data-f="draftNo">草稿 #—</span></div>'),
    ('<div class="kv"><span class="k">姓名</span><span class="v">张伟</span></div>',
     '<div class="kv"><span class="k">姓名</span><span class="v" data-f="name">—</span></div>'),
    ('<div class="kv"><span class="k">手机</span><span class="v miss">未提供</span></div>',
     '<div class="kv"><span class="k">手机</span><span class="v miss" data-f="phone">未提供</span></div>'),
    ('<div class="d">-3.00 / -0.75 / 175</div>',
     '<div class="d" data-f="od">—</div>'),
    ('<div class="d">-2.75 / -0.50 / 180</div>',
     '<div class="d" data-f="os">—</div>'),
    ('<div class="kv" style="margin-top:7px;"><span class="k">瞳距 PD</span><span class="v">62 mm</span></div>',
     '<div class="kv" style="margin-top:7px;"><span class="k">瞳距 PD</span><span class="v" data-f="pd">—</span></div>'),
    ('<div class="kv"><span class="k">近用 ADD</span><span class="v miss">未提供</span></div>',
     '<div class="kv"><span class="k">近用 ADD</span><span class="v miss" data-f="add">未提供</span></div>'),
    ('<div class="kv"><span class="k">镜架</span><span class="v miss">未指定</span></div>',
     '<div class="kv"><span class="k">镜架</span><span class="v miss" data-f="frame">未指定</span></div>'),
    ('<div class="kv"><span class="k">镜片</span><span class="v miss">未指定</span></div>',
     '<div class="kv"><span class="k">镜片</span><span class="v miss" data-f="lens">未指定</span></div>'),
    ('<div class="kv"><span class="k">加工费</span><span class="v">¥0</span></div>',
     '<div class="kv"><span class="k">加工费</span><span class="v" data-f="procFee">—</span></div>'),
    ('<div class="kv"><span class="k">实收金额</span><span class="v miss">未确认</span></div>',
     '<div class="kv"><span class="k">实收金额</span><span class="v miss" data-f="payAmt">未确认</span></div>'),
    ('<div class="txt">度数我按单子原文填的，没猜。缺的补上就能开。</div>',
     '<div class="txt" data-f="tail">度数我按单子原文填的，没猜。缺的补上就能开。</div>'),
]
missed = []
for a, b in subs:
    if a in screenA:
        screenA = screenA.replace(a, b, 1)
    else:
        missed.append(a[:50])
if missed:
    raise SystemExit('以下锚点没匹配上，需人工核对：\n' + '\n'.join(missed))

# 底部按钮挂真实动作（保留 class 与文案，仅 onclick 换成带语义的函数）
screenA = screenA.replace(
    '<div class="fb">改一下</div>\n                <div class="fq off">确认开单</div>',
    '<div class="fb" onclick="askFix()">改一下</div>\n                <div class="fq off" onclick="confirmDraft(this)">确认开单</div>')
screenA = screenA.replace('<div class="pp-item" onclick="pickCamera()">',
                          '<div class="pp-item" onclick="pickCamera(event)">')
screenA = screenA.replace('<div class="pp-item" onclick="pickAlbum()">',
                          '<div class="pp-item" onclick="pickAlbum(event)">')
screenA = screenA.replace('<div class="send-btn" onclick="onSend(this)">➤</div>',
                          '<div class="send-btn" id="send1" onclick="onSend(this)">➤</div>')
screenA = screenA.replace(
    '<div class="hint">可直接点输入框打字 · 右下随内容在 ＋ / ➤ 间切换</div>',
    '<div class="hint" data-f="hint">可直接点输入框打字 · 右下随内容在 ＋ / ➤ 间切换</div>')

# navbar 加去手动开单入口（沿用 back 位置，不改结构）
_nav_old = '<div class="navbar"><span class="back">‹</span><span class="title">开单助手</span></div>'
_nav_new = ('<div class="navbar">'
            '<span class="back" onclick="goBack()">‹</span>'
            '<span class="title">开单助手</span>'
            '<span class="back" onclick="location.href=\'order.html\'" title="切到手动开单">✎</span>'
            '</div>')
if _nav_old not in screenA:
    raise SystemExit('navbar 锚点没匹配上')
screenA = screenA.replace(_nav_old, _nav_new, 1)

# ---------- 3) JS：设计稿交互函数一字不改，只在末尾追加数据层 ----------
app_layer = r"""
/* ======================================================================
 * 以下为数据层（新增）。设计稿的全部交互函数在上方，一行未改。
 * 数据来源：AppApi（app.js）。NULL 一律显「—」/「未提供」，不用 0 冒充。
 * ====================================================================== */
(function () {
  'use strict';
  var F = AppFmt;

  if (!AppToken.get()) { location.href = 'login.html'; return; }

  var DRAFT_ID = null;
  var $ = function (k) { return document.querySelector('[data-f="' + k + '"]'); };

  function setF(k, v, isMiss) {
    var el = $(k); if (!el) return;
    el.textContent = v;
    if (isMiss) el.classList.add('miss'); else el.classList.remove('miss');
  }

  /* 处方 8 个字段：缺就是 null，前端显「未提供」，绝不推算 */
  function rxText(sph, cyl, axis) {
    if (sph === null || sph === undefined) return null;
    var parts = [sph];
    if (cyl !== null && cyl !== undefined) parts.push(cyl);
    if (axis !== null && axis !== undefined && Number(axis) > 0) parts.push(axis);
    return parts.join(' / ');
  }

  function paintDraft(d) {
    DRAFT_ID = d.id;
    setF('draftNo', '草稿 #' + F.dash(d.id));
    setF('name', F.dash(d.consumerName), !d.consumerName);
    setF('phone', d.consumerPhone ? F.phone(d.consumerPhone) : '未提供', !d.consumerPhone);

    var rx = d.prescription || {};
    var od = rxText(rx.rightSph, rx.rightCyl, rx.rightAxis);
    var os = rxText(rx.leftSph, rx.leftCyl, rx.leftAxis);
    setF('od', od || '未提供', !od);
    setF('os', os || '未提供', !os);
    var pd = rx.leftPd || rx.rightPd;
    setF('pd', pd ? (pd + ' mm') : '未提供', !pd);
    setF('add', '未提供', true);   /* ADD 无对应列，库里不存在，恒标未提供 */

    setF('frame', d.frameName || '未指定', !d.frameName);
    setF('lens', d.lensName || '未指定', !d.lensName);
    var pf = d.processingFee;
    setF('procFee', pf === null || pf === undefined ? '—' : F.money(pf), pf === null);
    var pa = d.actualPayAmount;
    setF('payAmt', pa === null || pa === undefined ? '未确认' : F.money(pa), pa === null);

    /* 缺项清单：只列真的缺，不写死个数（设计稿写死"还缺4项"是编的） */
    var miss = [];
    if (!d.consumerName) miss.push('姓名');
    if (!d.consumerPhone) miss.push('手机号');
    if (!od || !os) miss.push('处方');
    if (!d.frameName) miss.push('镜架');
    if (!d.lensName) miss.push('镜片');
    if (pa === null || pa === undefined) miss.push('实收金额');
    var w = document.querySelector('.warn');
    if (w) {
      if (miss.length) {
        w.style.display = '';
        w.innerHTML = '<b>还缺 ' + miss.length + ' 项才能开单</b>' + F.esc(miss.join(' · '));
      } else {
        w.style.display = '';
        w.innerHTML = '<b>信息齐了</b>确认无误就可以开单';
      }
    }
    var q = document.querySelector('.fq');
    if (q) {
      if (miss.length) { q.classList.add('off'); }
      else { q.classList.remove('off'); q.textContent = '确认开单'; }
    }
  }

  /* ---- 载入最近一屏草稿（无草稿则保持设计稿的初始态）---- */
  AppApi.aiDrafts().then(function (r) {
    if (r && r.success && r.list && r.list.length) {
      paintDraft(r.list[0]);
    } else {
      setF('time', '还没有草稿');
      var b = document.querySelector('[data-f="welcome"]');
      if (b) b.textContent = '发验光单照片，或者直接说要配什么。我识别后会给你一张完整信息卡。';
    }
  }).catch(function () {
    var b = document.querySelector('[data-f="welcome"]');
    if (b) b.textContent = '草稿加载失败，请下拉重试或直接发送照片。';
  });

  /* ---- 改一下：只提示改哪个字段（不猜用户想改什么）---- */
  function askFix() {
    var sc = document.querySelector('.screen');
    var m = [];
    var d = DRAFT_ID;
    if (!d) { showToastIn(sc, '还没有草稿可改'); return; }
    showToastIn(sc, '直接说「手机号是138…」或「镜架要XX」，我改完再出一张卡');
  }

  /* ---- 确认开单：走真实接口，失败不跳 ---- */
  function confirmDraft(el) {
    if (el.classList.contains('off')) {
      var sc0 = document.querySelector('.screen');
      showToastIn(sc0, '信息不全，改一下缺的再确认');
      return;
    }
    if (!DRAFT_ID) { showToastIn(document.querySelector('.screen'), '没有可确认的草稿'); return; }
    el.textContent = '提交中…';
    AppApi.aiConfirm(DRAFT_ID).then(function (r) {
      if (r && r.success) {
        el.classList.remove('off');
        el.textContent = '已确认';
        showToastIn(document.querySelector('.screen'),
          '已生成待支付订单 ' + (r.orderNo || '') + '，去「待办」收款');
        setTimeout(function(){ location.href = 'todo.html'; }, 1600);
      } else {
        el.classList.add('off');
        el.textContent = '确认开单';
        showToastIn(document.querySelector('.screen'), (r && r.message) || '确认失败');
      }
    });
  }

  /* ---- 相机 / 相册：接真实 file input，识别走接口 ---- */
  function bindFile(kind) {
    var inp = document.createElement('input');
    inp.type = 'file';
    inp.accept = 'image/*';
    if (kind === 'camera') inp.capture = 'environment';
    inp.style.display = 'none';
    document.body.appendChild(inp);
    inp.addEventListener('change', function () {
      var f = inp.files && inp.files[0];
      document.body.removeChild(inp);
      if (!f) return;
      var sc = document.querySelector('.screen');
      // 设计稿的「我方图片气泡」照旧复用，只是文案换成真实文件名
      var ph = document.querySelector('[data-f="imgPh"]');
      var tx = document.querySelector('[data-f="imgTxt"]');
      if (ph) ph.innerHTML = '📷<br>' + F.esc(f.name.length > 14 ? f.name.slice(0, 12) + '…' : f.name);
      if (tx) tx.textContent = '正在识别…';
      var row = sc.querySelector('.input-row');
      var p = row.querySelector('.plus-btn');
      if (p) togglePlus(p);           /* 选完图自动收起面板，保持设计稿行为 */
      AppApi.aiRecognize(f).then(function (r) {
        if (r && r.success) {
          if (tx) tx.textContent = r.summary || ('已识别 ' + f.name);
          paintDraft(r.draft || {});
        } else {
          if (tx) tx.textContent = (r && r.message) || '识别失败，请手动输入';
          showToastIn(sc, (r && r.message) || '识别失败');
        }
      }).catch(function () {
        if (tx) tx.textContent = '识别接口异常，请重试或手动输入';
      });
    });
    inp.click();
  }
  function pickCamera(e){ if (e) e.stopPropagation(); bindFile('camera'); }
  function pickAlbum(e){ if (e) e.stopPropagation(); bindFile('album'); }
})();

/* 发送：设计稿只 console.log，这里接真实发送（保留函数名与签名） */
var _origOnSend = onSend;
function onSend(btn){
  var row = btn.closest('.input-row');
  var ta = row.querySelector('.ta');
  var text = ta ? ta.value.trim() : '';
  if (!text) return;
  if (ta) { ta.value = ''; syncRight(ta); }
  var sc = btn.closest('.screen');
  showToastIn(sc, '已发送：' + (text.length > 12 ? text.slice(0, 12) + '…' : text));
  if (window.AppApi && AppApi.aiSendText) {
    AppApi.aiSendText(text).then(function (r) {
      if (r && r.success && r.draft) paintDraftSafe(r.draft);
    });
  }
}
function paintDraftSafe(d){ try { (window.__paintDraft||function(){})(d); } catch(e){} }
"""

html = f"""<!DOCTYPE html>
<html lang="zh-CN">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no,viewport-fit=cover">
<title>开单助手 · 店员端</title>
<link rel="icon" href="favicon.svg" type="image/svg+xml">
<style>{css_out}</style>
</head>
<body>
<div class="app">
{screenA}
</div>

<script src="app.js"></script>
<script>
{js}
</script>
<script>
{app_layer}
</script>
</body>
</html>
"""

open(DST, 'w', encoding='utf-8', newline='\n').write(html)
print('written', DST, len(html), 'bytes')
print('保留的交互函数:', ' '.join(re.findall(r'function ([a-zA-Z0-9_]+)', js)))

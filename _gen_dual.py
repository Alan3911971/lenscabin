# -*- coding: utf-8 -*-
"""
生成「开单助手 ↔ 手动开单」双模式设计稿。

设计要点（基于已确认的聊天页视觉，1:1 复用其底部输入区）：
1. 顶部一个双向切换开关，可随时在 AI / 手动之间跳，不丢上下文
2. 手动模式是微信式的分段表单（不是传统后台长表单）
3. 两种模式共享同一份草稿数据：手动填的字段，AI 看得见；AI 识别的，手动能改
4. 商品缺失时在对话流里现场建档
"""
import io, re, os

BASE = os.path.dirname(os.path.abspath(__file__))
SRC = os.path.join(BASE, '_design_app_chat2.html')
OUT = os.path.join(BASE, '_design_app_dual.html')

src = io.open(SRC, encoding='utf-8').read()

# 复用已确认的底部输入区 CSS（input-bar 到 note 之前）
bottom_css = src[src.index('.input-bar{'):src.index('.note{width:375px;')]

# 直接抽取需要的函数块（从已确认版逐字复用，保证视觉与行为一致）
def func(name):
    m = re.search(r'function ' + name + r'\(.*?\n\}', src, re.S)
    return m.group(0) if m else ''

consts = re.search(r'var SUPPORTS_FIELD_SIZING.*?\n\}\)\(\);', src, re.S)
consts_js = consts.group(0) if consts else ''
sync_js = func('syncRight')
tv_js = func('toggleVoice')
orr_js = func('onRight')
osend_js = func('onSend')
tp_js = func('togglePlus')
hs_js = func('holdStart')
hm_js = func('holdMove')
he_js = func('holdEnd')
tr_js = func('toggleRecord')
st_js = func('showToastIn')

HOLD_STATE = """var HOLD = { active:false, dir:null, x0:0, y0:0, sc:null, el:null };"""

HTML = u'''<!DOCTYPE html>
<html lang="zh-CN"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>LensCabin 店员端 App · 开单（AI ↔ 手动自由切换）</title>
<style>
*{box-sizing:border-box;margin:0;padding:0}
body{background:#0f0f11;font-family:-apple-system,"PingFang SC","Microsoft YaHei",sans-serif;
  color:#e4e4e7;padding:30px 22px 60px}
.page-head h1{font-size:23px;font-weight:700;color:#fff;margin-bottom:6px}
.page-head p{font-size:13px;color:#a1a1aa;line-height:1.7}
.phones{display:flex;gap:24px;justify-content:center;flex-wrap:wrap;align-items:flex-start}

.phone{width:375px}
.phone-label{font-size:13px;color:#a1a1aa;margin-bottom:9px;display:flex;align-items:center;gap:8px}
.phone-label b{color:#fff;font-size:14px}
.badge{font-size:10.5px;padding:2px 8px;border-radius:9px;font-weight:600}
.badge.ai{background:#4f46e5;color:#fff}
.badge.manual{background:#ea580c;color:#fff}
.badge.key{background:#059669;color:#fff}
.badge.new{background:#f59e0b;color:#1c1917}

.screen{width:375px;height:812px;background:#f2f2f7;border-radius:28px;overflow:hidden;position:relative;
  box-shadow:0 12px 40px rgba(0,0,0,.5);border:8px solid #27272a}

/* ===== 顶部：模式切换开关 ===== */
.topbar{position:absolute;top:0;left:0;right:0;height:56px;background:#f7f7f9;
  border-bottom:1px solid #dcdce0;display:flex;align-items:center;padding:0 12px;z-index:20}
.topbar .back{width:30px;font-size:19px;color:#181818;cursor:pointer}
.seg{flex:1;display:flex;background:#e9e9ec;border-radius:9px;padding:3px;position:relative}
.seg .seg-btn{flex:1;text-align:center;font-size:13.5px;padding:6px 0;border-radius:7px;
  color:#6b6b70;cursor:pointer;transition:all .2s;position:relative;z-index:2;
  display:flex;align-items:center;justify-content:center;gap:5px}
.seg .seg-btn.on{background:#fff;color:#181818;font-weight:600;box-shadow:0 1px 3px rgba(0,0,0,.12)}
.seg .seg-btn.on.c-ai{color:#4f46e5}
.seg .seg-btn.on.c-manual{color:#ea580c}
.seg .seg-dot{width:6px;height:6px;border-radius:50%;background:#4f46e5}
.seg .seg-btn.on.c-manual .seg-dot{background:#ea580c}
.topbar .more{width:30px;text-align:right;font-size:18px;color:#8e8e93;cursor:pointer}

/* 上下文保留提示条 */
.ctx-tip{position:absolute;top:56px;left:0;right:0;background:#fffbeb;color:#92400e;
  font-size:11px;padding:7px 12px;display:none;align-items:center;gap:6px;
  border-bottom:1px solid #fde68a;z-index:19}
.ctx-tip.on{display:flex}
.ctx-tip .ico{font-size:12px}
.ctx-tip .act{margin-left:auto;color:#4f46e5;font-weight:600;cursor:pointer}

/* ===== 对话区 ===== */
.scroll{position:absolute;top:56px;left:0;right:0;bottom:104px;overflow-y:auto;
  padding:12px 12px 8px}
.scroll.with-tip{bottom:104px;top:88px}
.scroll::-webkit-scrollbar{width:0}

.msg{margin-bottom:11px;display:flex;gap:7px}
.msg.me{flex-direction:row-reverse}
.avatar{width:29px;height:29px;border-radius:5px;flex-shrink:0;display:flex;
  align-items:center;justify-content:center;font-size:12px;font-weight:700;color:#fff}
.avatar.ai{background:linear-gradient(135deg,#4f46e5,#7c3aed)}
.bubble{max-width:74%;padding:9px 12px;border-radius:9px;font-size:14.5px;line-height:1.55;
  position:relative;word-break:break-word}
.msg.ai .bubble{background:#fff;color:#181818}
.msg.me .bubble{background:#4f46e5;color:#fff}
.bubble .ph-img{background:#e8e8eb;color:#8e8e93;font-size:22px;height:96px;border-radius:6px;
  display:flex;align-items:center;justify-content:center;margin-bottom:6px;position:relative}
.bubble .ph-img .tag{position:absolute;bottom:5px;right:5px;background:rgba(0,0,0,.6);color:#fff;
  font-size:9.5px;padding:2px 6px;border-radius:4px}
.bubble small{font-size:11.5px;color:#8e8e93;display:block;margin-top:4px;line-height:1.5}
.msg.me .bubble small{color:#c7d2fe}

/* 完整信息卡（嵌在气泡里） */
.card{background:#fff;border-radius:10px;margin:2px 0;overflow:hidden}
.card .sec{padding:8px 11px;border-bottom:1px solid #f1f1f3}
.card .sec:last-of-type{border-bottom:0}
.card .sec-t{font-size:10.5px;color:#8e8e93;margin-bottom:4px;display:flex;align-items:center;gap:4px}
.card .sec-t .ic{font-size:11px}
.card .row{display:flex;justify-content:space-between;font-size:13px;padding:2px 0;align-items:baseline}
.card .row .k{color:#71717a;font-size:12px}
.card .row .v{font-weight:500}
.card .row .v.miss{color:#dc2626;font-size:12px}
.card .eyes{display:flex;gap:8px}
.card .eye{flex:1;background:#f8fafc;border-radius:6px;padding:6px 7px}
.card .eye .eye-t{font-size:10px;color:#8e8e93;margin-bottom:3px}
.card .eye .eye-v{font-size:12.5px;font-weight:600;font-variant-numeric:tabular-nums}
.card .eye .eye-v.miss{color:#dc2626;font-weight:500}
.card .amt{background:#f8fafc;padding:9px 11px;display:flex;justify-content:space-between;align-items:center}
.card .amt .l{font-size:12px;color:#71717a}
.card .amt .r{font-size:19px;font-weight:700;color:#059669}
.card .warn{background:#fef2f2;padding:8px 11px;font-size:11px;color:#991b1b;line-height:1.5;
  border-top:1px solid #fecaca}
.card .warn b{color:#7f1d1d}
.card .ok{background:#f0fdf4;padding:8px 11px;font-size:11px;color:#166534;line-height:1.5;
  border-top:1px solid #bbf7d0}
.card .foot{display:flex;gap:7px;padding:9px 11px;border-top:1px solid #f1f1f3}
.card .foot button{flex:1;height:33px;border:0;border-radius:6px;font-size:13px;font-weight:500;
  cursor:pointer;font-family:inherit}
.card .foot .fix{background:#f4f4f5;color:#3f3f46}
.card .foot .ok-b{background:#07c160;color:#fff}

/* 缺项提示 */
.missing{background:#fffbeb;border:1px solid #fde68a;border-radius:8px;padding:8px 11px;
  font-size:11.5px;color:#92400e;line-height:1.6;margin-top:5px}
.missing b{color:#78350f}

/* 商品建档卡 */
.pcard{background:#fff;border:1.5px solid #8b5cf6;border-radius:9px;margin:5px 0;overflow:hidden}
.pcard .ph{background:#f5f3ff;padding:7px 11px;font-size:11.5px;color:#5b21b6;font-weight:600;
  display:flex;align-items:center;gap:5px}
.pcard .pb{padding:10px 11px}
.pcard .fld{margin-bottom:8px}
.pcard .fld label{display:block;font-size:10.5px;color:#71717a;margin-bottom:3px}
.pcard .fld input,.pcard .fld select{width:100%;height:32px;border:1px solid #e4e4e7;border-radius:6px;
  padding:0 9px;font-size:13px;font-family:inherit;background:#fff}
.pcard .two{display:flex;gap:7px}
.pcard .two .fld{flex:1}
.pcard .shot{width:100%;height:64px;background:#f4f4f5;border:1px dashed #d4d4d8;border-radius:7px;
  display:flex;align-items:center;justify-content:center;font-size:11.5px;color:#8e8e93;cursor:pointer;gap:5px}
.pcard .pf{display:flex;gap:7px;padding:0 11px 11px}
.pcard .pf button{flex:1;height:33px;border:0;border-radius:6px;font-size:13px;cursor:pointer;
  font-family:inherit;font-weight:500}
.pcard .pf .later{background:#f4f4f5;color:#3f3f46}
.pcard .pf .create{background:#8b5cf6;color:#fff}

/* 收款码 */
.qr{background:#fff;border-radius:10px;padding:15px;text-align:center;margin:4px 0}
.qr .amt{font-size:31px;font-weight:700;color:#181818;margin:6px 0 3px;font-variant-numeric:tabular-nums}
.qr .who{font-size:12.5px;color:#71717a;margin-bottom:11px}
.qr .code{width:158px;height:158px;margin:0 auto;background:#f8fafc;border:1px solid #e4e4e7;
  border-radius:8px;display:flex;align-items:center;justify-content:center;font-size:46px;
  color:#09090b;letter-spacing:2px}
.qr .tip{font-size:11px;color:#8e8e93;margin-top:10px;line-height:1.6}
.qr .st{font-size:12px;color:#059669;font-weight:600;margin-top:7px}

/* 系统提示 */
.sysmsg{text-align:center;font-size:10.5px;color:#a1a1aa;margin:9px 0;line-height:1.5}

/* ===== 手动模式：分段表单 ===== */
.manual{position:absolute;top:56px;left:0;right:0;bottom:0;background:#f2f2f7;overflow-y:auto;
  display:none;padding-bottom:16px}
.manual::-webkit-scrollbar{width:0}
.manual.on{display:block}
.manual.with-tip{top:88px}
.msec{background:#fff;margin:9px 10px;border-radius:10px;overflow:hidden}
.msec .mh{background:#f8fafc;padding:8px 12px;font-size:12px;font-weight:600;color:#0f172a;
  border-bottom:1px solid #f1f1f3;display:flex;align-items:center;gap:5px}
.msec .mh .tag{margin-left:auto;font-size:10px;font-weight:500;padding:1px 7px;border-radius:8px}
.tag.ai{background:#dcfce7;color:#166534}
.tag.must{background:#fee2e2;color:#991b1b}
.tag.opt{background:#f1f5f9;color:#64748b}
.msec .mb{padding:11px 12px}
.mrow{display:flex;gap:9px;margin-bottom:9px;align-items:center}
.mrow:last-child{margin-bottom:0}
.mrow > label{width:66px;font-size:12.5px;color:#3f3f46;flex-shrink:0;display:flex;align-items:center;gap:3px}
.mrow > label .req{color:#dc2626;font-size:13px}
.mrow .mi{flex:1;display:flex;gap:7px}
.mrow input,.mrow select{flex:1;height:34px;border:1px solid #e4e4e7;border-radius:7px;padding:0 9px;
  font-size:13.5px;font-family:inherit;background:#fff;min-width:0}
.mrow input:focus,.mrow select:focus{outline:0;border-color:#4f46e5}
.mrow input.ai-filled{border-color:#22c55e;background:#f0fdf4}
.mrow input.missing{border-color:#dc2626;background:#fef2f2}
.mrow .unit{width:30px;font-size:11.5px;color:#a1a1aa;flex-shrink:0}
.eyes3{display:flex;gap:7px;flex:1}
.eyes3 .eye{flex:1}
.eyes3 .eye .el{font-size:10px;color:#a1a1aa;margin-bottom:2px;display:block}
.eyes3 .eye input{width:100%;height:32px;border:1px solid #e4e4e7;border-radius:6px;
  padding:0 5px;font-size:13px;font-family:inherit;text-align:center}
.eyes3 .eye input:focus{outline:0;border-color:#4f46e5}
.pick{display:flex;flex-wrap:wrap;gap:7px}
.pick .it{border:1px solid #e4e4e7;border-radius:8px;padding:7px 10px;font-size:12.5px;
  cursor:pointer;background:#fff;text-align:center;min-width:74px}
.pick .it b{display:block;font-size:14px;margin-top:2px;color:#059669}
.pick .it.on{border-color:#4f46e5;background:#eef2ff}
.pick .it.new{border-style:dashed;border-color:#8b5cf6;color:#7c3aed}
.amt-sum{background:#f8fafc;border-radius:8px;padding:10px 12px;margin-top:3px}
.amt-sum .r{display:flex;justify-content:space-between;font-size:12.5px;padding:3px 0}
.amt-sum .r.tot{border-top:1px solid #e4e4e7;margin-top:5px;padding-top:8px;font-size:15px;font-weight:700}
.amt-sum .r.tot .v{color:#059669}

/* 手动模式底部固定栏 */
.mbar{position:absolute;bottom:0;left:0;right:0;background:#f7f7f9;border-top:1px solid #dcdce0;
  padding:9px 10px;display:none;align-items:center;gap:8px}
.mbar.on{display:flex}
.mbar .ghost{flex:1;height:40px;border:1px solid #d4d4d8;border-radius:8px;background:#fff;
  color:#3f3f46;font-size:14px;cursor:pointer;font-family:inherit}
.mbar .go{flex:2;height:40px;border:0;border-radius:8px;background:#4f46e5;color:#fff;
  font-size:14.5px;font-weight:600;cursor:pointer;font-family:inherit}
.mbar .go.dis{background:#d4d4d8;cursor:not-allowed}

/* mini toast */
.mini-toast{position:absolute;left:50%;top:44%;transform:translateX(-50%);background:rgba(0,0,0,.82);
  color:#fff;font-size:13px;padding:9px 16px;border-radius:8px;z-index:30;display:none;
  max-width:78%;text-align:center;line-height:1.5}

.note{width:375px;background:#18181b;border-radius:9px;padding:12px;margin-top:10px;
  font-size:12.5px;line-height:1.85;color:#d4d4d8}
.note b{color:#fff}
.note .k{color:#f59e0b}
.note .c{color:#fbbf24}

/* ========== 底部输入区（与已确认版 1:1 一致） ========== */
''' + bottom_css + u'''
</style></head>
<body>

<div class="page-head">
  <h1>LensCabin 店员端 App · 开单（AI ↔ 手动 自由切换）</h1>
  <p>顶部一个开关随时互跳，<b style="color:#fbbf24">不丢上下文</b> · 两种模式共享同一份草稿<br>
     AI 识别的字段手动能改，手动填的 AI 看得见 —— 右边绿色边框 = AI 填的</p>
</div>

<div class="phones">

<!-- ============ 屏 1 · 开单助手（AI） ============ -->
<div class="phone">
  <div class="phone-label"><b>屏 1</b> 开单助手（AI 对话） <span class="badge ai">AI 模式</span></div>
  <div class="screen" id="sc1">

    <div class="topbar">
      <div class="back">‹</div>
      <div class="seg" id="seg1">
        <div class="seg-btn on c-ai" data-m="ai" onclick="switchMode(0,'ai')">
          <span class="seg-dot"></span>AI 助手</div>
        <div class="seg-btn" data-m="manual" onclick="switchMode(0,'manual')">手动填单</div>
      </div>
      <div class="more">⋯</div>
    </div>

    <div class="ctx-tip" id="tip1">
      <span class="ico">💬</span>
      <span id="tipText1">对话上下文已保留 · 手动填了 4 项</span>
      <span class="act" onclick="backToChat(0)">回到对话 ›</span>
    </div>

    <div class="scroll" id="scroll1">
      <div class="msg ai">
        <div class="avatar ai">AI</div>
        <div class="bubble">你好，我是开单助手。<br>
          拍验光单、说一句需求，或者直接说「手动填单」都行。</div>
      </div>

      <div class="msg me">
        <div class="bubble">张伟要配镜，昨天试戴过</div>
      </div>

      <div class="msg ai">
        <div class="avatar ai">AI</div>
        <div class="bubble">
          <div class="ph-img">📷<span class="tag">验光单.jpg</span></div>
          读到了，按原单填的。有两项要你确认：<small>原文摘录：右 SPH-2.75 CYL-0.50 AXIS 175</small></div>
      </div>

      <div class="msg ai">
        <div class="avatar ai">AI</div>
        <div class="bubble" style="max-width:82%;padding:4px">
          <div class="card">
            <div class="sec">
              <div class="sec-t"><span class="ic">👤</span>客户</div>
              <div class="row"><span class="k">姓名</span><span class="v">张伟</span></div>
              <div class="row"><span class="k">手机号</span><span class="v">138****6666</span></div>
            </div>
            <div class="sec">
              <div class="sec-t"><span class="ic">👓</span>验光处方</div>
              <div class="eyes">
                <div class="eye">
                  <div class="eye-t">右眼 OD</div>
                  <div class="eye-v">-2.75 / -0.50 / 175</div>
                </div>
                <div class="eye">
                  <div class="eye-t">左眼 OS</div>
                  <div class="eye-v miss">轴位未识别</div>
                </div>
              </div>
              <div class="row" style="margin-top:6px"><span class="k">瞳距 PD</span><span class="v">31.5mm</span></div>
              <div class="row"><span class="k">附加 ADD</span><span class="v miss">未识别</span></div>
            </div>
            <div class="sec">
              <div class="sec-t"><span class="ic">🕶</span>商品</div>
              <div class="row"><span class="k">镜架</span><span class="v">板材深棕方框</span></div>
              <div class="row"><span class="k">镜片</span><span class="v miss">未指定</span></div>
            </div>
            <div class="amt"><span class="l">实收</span><span class="r">¥798</span></div>
            <div class="warn">
              <b>左眼轴位反光没读出来</b>，其余都按原单填了，我没猜。
              你补一下，或者说「手动填单」自己改。
            </div>
            <div class="foot">
              <button class="fix" onclick="switchMode(0,'manual')">手动填单</button>
              <button class="ok-b" onclick="confirmOrder(0)">确认开单</button>
            </div>
          </div>
        </div>
      </div>

      <div class="sysmsg">— 手动填单中（对话已保留） —</div>

      <div class="msg ai">
        <div class="avatar ai">AI</div>
        <div class="bubble">手工改的这几项我看到了：<small>左轴位 180 · 镜片 1.67 非球面 · 加 80 · 共 ¥998</small><br>还差一个信息：<b>加工费</b>多少？</div>
      </div>
    </div>

    <div class="manual" id="man1">
      <div class="msec">
        <div class="mh">👤 客户<span class="tag ai">AI 填</span></div>
        <div class="mb">
          <div class="mrow"><label>姓名</label><div class="mi">
            <input class="ai-filled" value="张伟"></div></div>
          <div class="mrow"><label>手机号</label><div class="mi">
            <input class="ai-filled" value="138****6666"></div></div>
        </div>
      </div>
      <div class="msec">
        <div class="mh">👓 验光处方<span class="tag must">眼镜命门·必核</span></div>
        <div class="mb">
          <div class="mrow"><label>右眼 OD</label><div class="mi">
            <div class="eyes3"><div class="eye"><span class="el">SPH</span><input class="ai-filled" value="-2.75"></div>
              <div class="eye"><span class="el">CYL</span><input class="ai-filled" value="-0.50"></div>
              <div class="eye"><span class="el">AXIS</span><input class="ai-filled" value="175"></div></div></div></div>
          <div class="mrow"><label>左眼 OS</label><div class="mi">
            <div class="eyes3"><div class="eye"><span class="el">SPH</span><input class="ai-filled" value="-2.75"></div>
              <div class="eye"><span class="el">CYL</span><input class="ai-filled" value="-0.50"></div>
              <div class="eye"><span class="el">AXIS</span><input value="180" oninput="checkManual(0)"></div></div></div></div>
          <div class="mrow"><label>瞳距 PD</label><div class="mi">
            <input class="ai-filled" value="31.5"><span class="unit">mm</span></div></div>
          <div class="mrow"><label>ADD</label><div class="mi">
            <input class="missing" id="add1" placeholder="未识别" oninput="checkManual(0)"><span class="unit">mm</span></div></div>
        </div>
      </div>
      <div class="msec">
        <div class="mh">🕶 商品<span class="tag ai">AI 填 2 项</span></div>
        <div class="mb">
          <div class="mrow"><label style="width:auto">镜架</label><div class="mi">
            <div class="pick">
              <div class="it on">板材深棕方框<b>¥380</b></div>
              <div class="it new" onclick="showToast(this,'新：现场建一个')">＋ 现场建档</div>
            </div></div></div>
          <div class="mrow"><label style="width:auto">镜片</label><div class="mi">
            <div class="pick">
              <div class="it">1.60防蓝光<b>¥398</b></div>
              <div class="it on">1.67非球面<b>¥518</b></div>
              <div class="it">1.74高折射<b>¥618</b></div>
            </div></div></div>
        </div>
      </div>
      <div class="msec">
        <div class="mh">💰 金额<span class="tag must">必填</span></div>
        <div class="mb">
          <div class="amt-sum">
            <div class="r"><span>镜架</span><span>¥380</span></div>
            <div class="r"><span>镜片</span><span>¥518</span></div>
            <div class="r"><span>加工费</span><span class="missing" style="color:#dc2626">未填</span></div>
            <div class="r tot"><span>实收</span><span class="v">¥998</span></div>
          </div>
          <div class="mrow" style="margin-top:9px"><label>加工费</label><div class="mi">
            <input id="fee1" class="missing" placeholder="必填" oninput="checkManual(0)"><span class="unit">元</span></div></div>
        </div>
      </div>
    </div>

    <div class="mbar" id="mbar1">
      <button class="ghost" onclick="switchMode(0,'ai')">💬 回对话</button>
      <button class="go dis" id="go1" onclick="confirmOrder(0)">确认开单</button>
    </div>

<div class="input-bar">
      <div class="plus-panel" id="pp1">
        <span class="pp-close" onclick="togglePlus(this.parentNode.querySelector('.plus-btn'))">✕</span>
        <div class="pp-grid">
          <div class="pp-item" onclick="pickCamera(0)"><div class="pp-icon">📷</div><div class="pp-label">相机</div></div>
          <div class="pp-item" onclick="pickAlbum(0)"><div class="pp-icon">🖼️</div><div class="pp-label">相册</div></div>
        </div>
      </div>
      <div class="input-row">
        <div class="mode-btn" title="点此切换语音/键盘" onclick="toggleVoice(this)">⌨️</div>
        <div class="cmd-box">
          <textarea class="ta" rows="1" placeholder="说点什么…" oninput="syncRight(this)"></textarea>
          <div class="hold-layer" onmousedown="holdStart(this,event)" ontouchstart="holdStart(this,event)"
               onmousemove="holdMove(event)" ontouchmove="holdMove(event)"
               onmouseup="holdEnd()" ontouchend="holdEnd()" onclick="event.stopPropagation()">
            <div class="side-hint left">⌨️ 键盘</div>
            <div class="side-hint right">✕ 取消</div>
            <div class="hold"><span class="mic">🎤</span><span class="tip">按住 说话</span></div>
          </div>
        </div>
        <div class="plus-btn" onclick="onRight(this)">＋</div>
        <div class="send-btn" onclick="onSend(this)">➤</div>
        <div class="hold-hint">松开发送，上滑取消</div>
      </div>
      <div class="hint">左下 ⌨️ 切语音 · 右下 ＋ 选相机/相册</div>
    </div>
  </div>
  <div class="note">
    <b>屏 1 · AI 模式（当前显示）</b><br>
    顶部 <span class="k">AI 助手 / 手动填单</span> 一键切；切到手动时对话区上方出现黄色提示条，
    明写「对话上下文已保留」并给「回到对话」入口 —— <span class="k">不让导购以为前面对话丢了</span>。<br>
    卡片里 <span class="k">红色「轴位未识别」</span> 是故意留的反例：AI 读不出来就说读不出来，
    绝不填个常见值糊弄过去。度数错了就是错一副眼镜。
  </div>
</div>

<!-- ============ 屏 2 · 手动填单 ============ -->
<div class="phone">
  <div class="phone-label"><b>屏 2</b> 手动填单（分段表单） <span class="badge manual">手动模式</span></div>
  <div class="screen" id="sc2">

    <div class="topbar">
      <div class="back">‹</div>
      <div class="seg" id="seg2">
        <div class="seg-btn" data-m="ai" onclick="switchMode(1,'ai')">
          <span class="seg-dot"></span>AI 助手</div>
        <div class="seg-btn on c-manual" data-m="manual" onclick="switchMode(1,'manual')">手动填单</div>
      </div>
      <div class="more">⋯</div>
    </div>

    <div class="ctx-tip on" id="tip2">
      <span class="ico">💬</span>
      <span>对话上下文已保留 · AI 已识别 6 项</span>
      <span class="act" onclick="backToChat(1)">回到对话 ›</span>
    </div>

    <div class="manual on with-tip" id="man2">
      <div class="msec">
        <div class="mh">👤 客户<span class="tag ai">AI 填</span></div>
        <div class="mb">
          <div class="mrow"><label>姓名</label><div class="mi">
            <input class="ai-filled" value="张伟"></div></div>
          <div class="mrow"><label>手机号</label><div class="mi">
            <input class="ai-filled" value="138****6666"></div></div>
        </div>
      </div>
      <div class="msec">
        <div class="mh">👓 验光处方<span class="tag must">眼镜命门·必核</span></div>
        <div class="mb">
          <div class="mrow"><label>右眼 OD</label><div class="mi">
            <div class="eyes3"><div class="eye"><span class="el">SPH</span><input class="ai-filled" value="-2.75"></div>
              <div class="eye"><span class="el">CYL</span><input class="ai-filled" value="-0.50"></div>
              <div class="eye"><span class="el">AXIS</span><input class="ai-filled" value="175"></div></div></div></div>
          <div class="mrow"><label>左眼 OS</label><div class="mi">
            <div class="eyes3"><div class="eye"><span class="el">SPH</span><input class="ai-filled" value="-2.75"></div>
              <div class="eye"><span class="el">CYL</span><input class="ai-filled" value="-0.50"></div>
              <div class="eye"><span class="el">AXIS</span><input value="180" oninput="checkManual(0)"></div></div></div></div>
          <div class="mrow"><label>瞳距 PD</label><div class="mi">
            <input class="ai-filled" value="31.5"><span class="unit">mm</span></div></div>
          <div class="mrow"><label>ADD</label><div class="mi">
            <input class="missing" id="add2" placeholder="未识别" oninput="checkManual(1)"><span class="unit">mm</span></div></div>
        </div>
      </div>
      <div class="msec">
        <div class="mh">🕶 商品<span class="tag ai">AI 填 2 项</span></div>
        <div class="mb">
          <div class="mrow"><label style="width:auto">镜架</label><div class="mi">
            <div class="pick">
              <div class="it on">板材深棕方框<b>¥380</b></div>
              <div class="it new" onclick="showToast(this,'新：现场建一个商品')">＋ 现场建档</div>
            </div></div></div>
          <div class="mrow"><label style="width:auto">镜片</label><div class="mi">
            <div class="pick">
              <div class="it">1.60防蓝光<b>¥398</b></div>
              <div class="it on">1.67非球面<b>¥518</b></div>
              <div class="it">1.74高折射<b>¥618</b></div>
            </div></div></div>
        </div>
      </div>
      <div class="msec">
        <div class="mh">💰 金额<span class="tag must">缺 1 项</span></div>
        <div class="mb">
          <div class="amt-sum">
            <div class="r"><span>镜架</span><span>¥380</span></div>
            <div class="r"><span>镜片</span><span>¥518</span></div>
            <div class="r"><span>加工费</span><span class="missing" style="color:#dc2626">未填</span></div>
            <div class="r tot"><span>实收</span><span class="v">¥998</span></div>
          </div>
          <div class="mrow" style="margin-top:9px"><label>加工费</label><div class="mi">
            <input id="fee2" class="missing" placeholder="必填（留空会被拦住）" oninput="checkManual(1)"><span class="unit">元</span></div></div>
        </div>
      </div>
      <div style="height:8px"></div>
    </div>

    <div class="mbar on" id="mbar2">
      <button class="ghost" onclick="switchMode(1,'ai')">💬 回对话</button>
      <button class="go dis" id="go2" onclick="confirmOrder(1)">缺 1 项 · 确认开单</button>
    </div>
  </div>
  <div class="note">
    <b>屏 2 · 手动模式</b><br>
    刻意做成<span class="k">分段卡片</span>而不是后台那种一长条表单 —— 手机上四个段落分区，
    拇指够得着，一屏能看全「还差什么」。<br>
    <span class="c">绿边框 = AI 填的</span>，<span class="c">红边框 = 缺失/待核</span>，一眼分清哪些要自己负责。<br>
    缺「加工费」时确认按钮<span class="k">置灰并明写缺几项</span>，不让稀里糊涂提交 ——
    金额对不上就是真金白银的损失。
  </div>
</div>

<!-- ============ 屏 3 · 商品缺失现场建档 ============ -->
<div class="phone">
  <div class="phone-label"><b>屏 3</b> 商品不在库 → 现场建档 <span class="badge key">关键屏</span></div>
  <div class="screen" id="sc3">

    <div class="topbar">
      <div class="back">‹</div>
      <div class="seg" id="seg3">
        <div class="seg-btn on c-ai" data-m="ai" onclick="switchMode(2,'ai')">
          <span class="seg-dot"></span>AI 助手</div>
        <div class="seg-btn" data-m="manual" onclick="switchMode(2,'manual')">手动填单</div>
      </div>
      <div class="more">⋯</div>
    </div>

    <div class="scroll" id="scroll3" style="bottom:104px">
      <div class="msg me"><div class="bubble">镜架要深棕色板材的，别家没有这款</div></div>

      <div class="msg ai">
        <div class="avatar ai">AI</div>
        <div class="bubble">
          <div class="ph-img">📷<span class="tag">包装标签.jpg</span></div>
          标签上写的是 <b>「醋酸板材 · 深棕 · 方框 52□19-140」</b>。<br>
          库里没有这个型号，可以直接建档：</div>
      </div>

      <div class="msg ai">
        <div class="avatar ai">AI</div>
        <div class="bubble" style="max-width:86%;padding:4px">
          <div class="pcard">
            <div class="ph">🆕 现场建档 · 镜架（3 项必填）</div>
            <div class="pb">
              <div class="fld"><label>名称 *</label>
                <input id="pn3" value="醋酸板材深棕方框"></div>
              <div class="two">
                <div class="fld"><label>售价 *</label><input id="pp3" value="380"></div>
                <div class="fld"><label>成本</label><input id="pc3" value="120"></div>
              </div>
              <div class="fld"><label>规格</label>
                <input value="52□19-140"></div>
              <div class="fld"><label>标签照片（留证，店长审核要用）</label>
                <div class="shot" id="shot3" onclick="pickShot(2)">📷 拍包装标签</div></div>
            </div>
            <div class="pf">
              <button class="later" onclick="showToast(this,'稍后再说，先用其他镜架')">稍后</button>
              <button class="create" onclick="createProduct(2)">建档并用上</button>
            </div>
          </div>
        </div>
      </div>

      <div class="msg ai" id="after3" style="display:none">
        <div class="avatar ai">AI</div>
        <div class="bubble" style="max-width:82%;padding:4px">
          <div class="card">
            <div class="sec">
              <div class="sec-t"><span class="ic">👤</span>客户</div>
              <div class="row"><span class="k">姓名</span><span class="v">张伟</span></div>
              <div class="row"><span class="k">手机号</span><span class="v">138****6666</span></div>
            </div>
            <div class="sec">
              <div class="sec-t"><span class="ic">👓</span>验光处方</div>
              <div class="eyes">
                <div class="eye"><div class="eye-t">右眼 OD</div><div class="eye-v">-2.75 / -0.50 / 175</div></div>
                <div class="eye"><div class="eye-t">左眼 OS</div><div class="eye-v">-2.75 / -0.50 / 180</div></div>
              </div>
              <div class="row" style="margin-top:6px"><span class="k">瞳距 PD</span><span class="v">31.5mm</span></div>
            </div>
            <div class="sec">
              <div class="sec-t"><span class="ic">🕶</span>商品</div>
              <div class="row"><span class="k">镜架</span><span class="v" style="color:#7c3aed">醋酸板材深棕方框 <span style="font-size:10px">（新建）</span></span></div>
              <div class="row"><span class="k">镜片</span><span class="v">1.67 非球面</span></div>
            </div>
            <div class="amt"><span class="l">实收</span><span class="r">¥998</span></div>
            <div class="ok">✓ 全部字段齐了，可以确认开单</div>
            <div class="foot">
              <button class="fix" onclick="switchMode(2,'manual')">手动填单</button>
              <button class="ok-b" onclick="confirmOrder(2)">确认开单</button>
            </div>
          </div>
        </div>
      </div>
    </div>

    <div class="manual" id="man3">
      <div class="msec">
        <div class="mh">🕶 手动改（建档后可直接修改）<span class="tag ai">AI 填</span></div>
        <div class="mb">
          <div class="mrow"><label style="width:auto">镜架</label><div class="mi">
            <div class="pick">
              <div class="it on" id="p3frame">醋酸板材深棕方框<b>¥380</b></div>
              <div class="it new" onclick="showToast(this,'新：现场建一个')">＋ 现场建档</div>
            </div></div></div>
          <div class="mrow"><label style="width:auto">镜片</label><div class="mi">
            <div class="pick">
              <div class="it">1.60防蓝光<b>¥398</b></div>
              <div class="it on">1.67非球面<b>¥518</b></div>
              <div class="it">1.74高折射<b>¥618</b></div>
            </div></div></div>
          <div class="mrow"><label>加工费</label><div class="mi">
            <input id="fee3" class="missing" placeholder="必填" oninput="checkManual(2)"><span class="unit">元</span></div></div>
        </div>
      </div>
    </div>

    <div class="mbar" id="mbar3">
      <button class="ghost" onclick="switchMode(2,'ai')">💬 回对话</button>
      <button class="go dis" id="go3" onclick="confirmOrder(2)">缺 1 项 · 确认开单</button>
    </div>

    <div class="input-bar">
      <div class="plus-panel" id="pp3">
        <span class="pp-close" onclick="togglePlus(this.parentNode.querySelector('.plus-btn'))">✕</span>
        <div class="pp-grid">
          <div class="pp-item" onclick="pickCamera(2)"><div class="pp-icon">📷</div><div class="pp-label">相机</div></div>
          <div class="pp-item" onclick="pickAlbum(2)"><div class="pp-icon">🖼️</div><div class="pp-label">相册</div></div>
        </div>
      </div>
      <div class="input-row">
        <div class="mode-btn" title="点此切换语音/键盘" onclick="toggleVoice(this)">⌨️</div>
        <div class="cmd-box">
          <textarea class="ta" rows="1" placeholder="说点什么…" oninput="syncRight(this)"></textarea>
          <div class="hold-layer" onmousedown="holdStart(this,event)" ontouchstart="holdStart(this,event)"
               onmousemove="holdMove(event)" ontouchmove="holdMove(event)"
               onmouseup="holdEnd()" ontouchend="holdEnd()" onclick="event.stopPropagation()">
            <div class="side-hint left">⌨️ 键盘</div>
            <div class="side-hint right">✕ 取消</div>
            <div class="hold"><span class="mic">🎤</span><span class="tip">按住 说话</span></div>
          </div>
        </div>
        <div class="plus-btn" onclick="onRight(this)">＋</div>
        <div class="send-btn" onclick="onSend(this)">➤</div>
        <div class="hold-hint">松开发送，上滑取消</div>
      </div>
      <div class="hint">左下 ⌨️ 切语音 · 右下 ＋ 选相机/相册</div>
    </div>
  </div>
  <div class="note">
    <b>屏 3 · 商品缺失兜底</b><br>
    实测库里只有 <span class="k">15 个 SKU</span>，而眼镜长尾极长 —— 顾客要的样子大概率不在库里，
    所以现场建档是<span class="c">日常路径，不是例外</span>。<br>
    AI 先从包装标签把「醋酸板材 / 深棕 / 方框 52□19-140」读出来预填，
    导购只需<span class="k">核对价格</span>，不用从零打字。<br>
    标签照片强制留证 —— 店长事后审核「价格填得对不对」要靠它。
  </div>
</div>

</div>

<script>
''' + consts_js + u'''

function showToast(el, msg){
  var sc = el.closest('.screen') || document.querySelector('.screen');
  var t = sc.querySelector('.mini-toast');
  if (!t) {
    t = document.createElement('div');
    t.className = 'mini-toast';
    sc.appendChild(t);
  }
  t.textContent = msg; t.style.display = 'block';
  setTimeout(function(){ t.style.display = 'none'; }, 1600);
}

/* ================================================================
 * 模式切换：AI ↔ 手动，两屏独立，互不影响
 * ================================================================ */
function switchMode(i, mode){
  var sc = document.getElementById('sc' + (i + 1));
  var segs = sc.querySelectorAll('.seg-btn');
  var man = sc.querySelector('.manual');
  var mbar = sc.querySelector('.mbar');
  var scroll = sc.querySelector('.scroll');
  var tip = sc.querySelector('.ctx-tip');

  /* 顶部开关 */
  for (var k = 0; k < segs.length; k++) {
    var isOn = segs[k].getAttribute('data-m') === mode;
    segs[k].classList.toggle('on', isOn);
  }

  /* 手动态可能在某些屏没有对话区/提示条（如「纯手动模式」那一屏）。
     一律判空再操作 —— 上版直接 scroll.style 抛 TypeError，整屏切换全废。 */
  if (mode === 'manual') {
    if (man)  { man.classList.add('on'); man.classList.add('with-tip'); }
    if (mbar) mbar.classList.add('on');
    if (tip)  tip.classList.add('on');
    if (scroll) { scroll.style.display = 'none'; scroll.classList.remove('with-tip'); }
    showToast(sc, '已切到手动填单 · 对话保留着');
  } else {
    if (man)  { man.classList.remove('on'); man.classList.remove('with-tip'); }
    if (mbar) mbar.classList.remove('on');
    if (tip)  tip.classList.remove('on');
    if (scroll) { scroll.style.display = ''; scroll.classList.remove('with-tip'); }
    showToast(sc, '回到对话 · 手动填的都在');
  }
}

function backToChat(i){
  switchMode(i, 'ai');
}

/* 手动模式：必填项检查 */
function checkManual(i){
  var sc = document.getElementById('sc' + (i + 1));
  var go = sc.querySelector('.mbar .go');
  if (!go) return;
  /* 只数「值为空」的必填项。
     之前无差别把所有 .missing 都算上，导致「左轴位已填 180」（类名是 AI 未识别时留下的）
     也被当成缺失，填了加工费仍显示「缺 1 项」—— 那是我的类名用错，不是用户填错。 */
  var miss = 0;
  var reqs = sc.querySelectorAll('.mrow input.missing');
  for (var k = 0; k < reqs.length; k++) {
    if (!reqs[k].value.trim()) miss++;
  }
  /* 输入框一旦有值就摘掉 missing 高亮，反之恢复 —— 类名跟着值走 */
  var all = sc.querySelectorAll('.mrow input');
  for (var m = 0; m < all.length; m++) {
    var v = all[m].value.trim();
    if (all[m].classList.contains('missing')) {
      if (v) all[m].classList.remove('missing');
    }
  }
  if (miss > 0) {
    go.classList.add('dis');
    go.textContent = '缺 ' + miss + ' 项 · 确认开单';
  } else {
    go.classList.remove('dis');
    go.textContent = '确认开单';
  }
}

function confirmOrder(i){
  var sc = document.getElementById('sc' + (i + 1));
  var go = sc.querySelector('.mbar .go');
  if (go && go.classList.contains('dis')) {
    showToast(sc, '还缺必填项，补齐才能提交');
    return;
  }
  showToast(sc, '已提交 → 生成收款码');
}

function pickShot(i){
  var el = document.getElementById('shot' + (i + 1));
  el.innerHTML = '✓ 包装标签.jpg<br><span style="font-size:10px">已拍照，留证</span>';
  el.style.background = '#f0fdf4';
  el.style.borderColor = '#22c55e';
  el.style.color = '#166534';
}

function createProduct(i){
  var sc = document.getElementById('sc' + (i + 1));
  var name = document.getElementById('pn' + (i + 1));
  var price = document.getElementById('pp' + (i + 1));
  var shot = document.getElementById('shot' + (i + 1));
  if (!name.value.trim()) { showToast(sc, '名称必填'); return; }
  if (!price.value.trim()) { showToast(sc, '售价必填'); return; }
  if (!shot.dataset.ok) { showToast(sc, '请先拍包装标签（店长审核要用）'); return; }
  showToast(sc, '已建档并用上「' + name.value + '」');
  document.getElementById('after' + (i + 1)).style.display = '';
  document.getElementById('scroll' + (i + 1)).scrollTop = 99999;
}

function pickCamera(i){ showToast(document.getElementById('sc'+(i+1)), '调相机'); }
function pickAlbum(i){ showToast(document.getElementById('sc'+(i+1)), '调相册'); }

/* 拍标签后标记，用于建档校验 */
document.addEventListener('DOMContentLoaded', function(){
  var obs = new MutationObserver(function(){
    var s = document.getElementById('shot3');
    if (s && s.style.background === 'rgb(240, 253, 244)') s.dataset.ok = '1';
  });
  var s = document.getElementById('shot3');
  if (s) obs.observe(s, {attributes:true});
});

/* 屏幕 3 的拍照按钮打标记（演示用） */
function markShot3(){
  var s = document.getElementById('shot3');
  if (s) s.dataset.ok = '1';
}
var _origPick = pickShot;
pickShot = function(i){ _origPick(i); markShot3(); };

''' + sync_js + u'''
''' + tv_js + u'''
''' + orr_js + u'''
''' + osend_js + u'''
''' + tp_js + u'''
''' + hs_js + u'''
''' + hm_js + u'''
''' + he_js + u'''
''' + HOLD_STATE + u'''

window.addEventListener('load', function(){
  document.querySelectorAll('.ta').forEach(function(ta){ syncRight(ta); });
  /* 屏 3 演示：默认已拍好标签，直接点建档即可看到合并卡 */
  markShot3();
});
window.__READY = true;
</script>
</body></html>'''

io.open(OUT, 'w', encoding='utf-8', newline='').write(HTML)
print('已生成:', OUT)
print('大小:', len(HTML), 'bytes')
print('屏数:', HTML.count('class="screen"'))
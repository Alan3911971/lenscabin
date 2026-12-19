# -*- coding: utf-8 -*-
r"""规矩 30：生产后台真实浏览器演示 —— 多账户绑定 + 二维码解码校验
用 CDP 驱动已开 CDP 端口的浏览器（9222），真实点击/输入，产出截图。
"""
import sys, time, json, os
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from _cdp import open_tab

BASE = 'https://lenscabin.com/merchant'
OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), '_demo1010')
os.makedirs(OUT, exist_ok=True)

c, tid = open_tab(BASE + '/login', 3500)
print('[1] 打开登录页 ->', c.js('location.href'))

# ---- 登录（真实键盘输入；已登录则跳过）----
if '/login' in (c.js('location.href') or ''):
    ids = c.js("(function(){var a=Array.from(document.querySelectorAll('input'));var o=[];"
               "for(var i=0;i<a.length;i++){if(a[i].type==='password')o.push('P:'+(a[i].id||a[i].name||''));"
               "else if(a[i].type==='text')o.push('T:'+(a[i].id||a[i].name||''));}return o.join(',');})()")
    print('    登录表单字段:', ids)
    tsel = '#' + ids.split(',')[0].split(':')[1] if ids else '#username'
    psel = '#' + ids.split('P:')[1].split(',')[0] if 'P:' in ids else '#password'
    c.type_text(tsel, 'sjdz', 300)
    c.type_text(psel, 'admin321', 300)
    c.js("(function(){var b=document.querySelector('button[type=submit]');"
         "if(b){b.click();return 'clicked';}"
         "var a=Array.from(document.querySelectorAll('button'));"
         "for(var i=0;i<a.length;i++){if((a[i].textContent||'').indexOf('登录')>=0){a[i].click();return 'clicked-txt';}}"
         "return 'no-btn';})()")
    time.sleep(4)
else:
    print('    （浏览器会话已登录，跳过登录）')
print('[2] 登录后 ->', c.js('location.href'))

# ---- 进分发页 ----
c.goto(BASE + '/ai/distribute', 4000)
c.js("(function(){var t=Array.from(document.querySelectorAll('*'));"
     "for(var i=0;i<t.length;i++){if((t[i].textContent||'').trim()==='账号绑定'||(t[i].textContent||'').indexOf('平台账号')>=0){"
     "t[i].scrollIntoView({block:'center'});break;}}return 1;})()")
time.sleep(3)
print('[3] 分发页 ->', c.js('location.href'), '| title:', c.js('document.title'))

# 账号区是否已渲染
info = c.js("(function(){var g=window.DS_PA_BYPLAT;if(!g)return 'NO_DS_PA_BYPLAT';"
            "var ks=Object.keys(g);var o={};for(var i=0;i<ks.length;i++){o[ks[i]]=g[ks[i]].length;}"
            "return JSON.stringify(o);})()")
print('[4] DS_PA_BYPLAT =', info)
c.shot(os.path.join(OUT, 'A_分发页_当前账号.png'), full=False)

# ---- 点抖音卡里的「＋ 新增账号」（真实鼠标点击）----
def click_by_onclick(frag, label):
    # 先瞬时滚动（不用 smooth，避免取到滚动中的旧坐标），等 800ms 稳定后再取坐标
    ok = c.js("(function(){var a=Array.from(document.querySelectorAll('button,[onclick]'));"
              "for(var i=0;i<a.length;i++){var oc=a[i].getAttribute('onclick')||'';"
              "if(oc.indexOf(%s)>=0){a[i].scrollIntoView({block:'center',behavior:'auto'});return true;}}"
              "return false;})()" % json.dumps(frag))
    if not ok:
        raise RuntimeError('找不到按钮: ' + label)
    time.sleep(0.8)
    p = c.js("(function(){var a=Array.from(document.querySelectorAll('button,[onclick]'));"
             "for(var i=0;i<a.length;i++){var oc=a[i].getAttribute('onclick')||'';"
             "if(oc.indexOf(%s)>=0){var r=a[i].getBoundingClientRect();"
             "return {x:r.left+r.width/2,y:r.top+r.height/2,w:r.width,h:r.height};}}"
             "return null;})()" % json.dumps(frag))
    if not p or p.get('y', 0) < 0 or p.get('y', 0) > 900:
        raise RuntimeError('元素不在可视区，暂不点击: %s -> %s' % (label, p))
    for t in ('mousePressed', 'mouseReleased'):
        c.send('Input.dispatchMouseEvent', {'type': t, 'x': p['x'], 'y': p['y'],
                                            'button': 'left', 'clickCount': 1,
                                            'buttons': 1 if t == 'mousePressed' else 0}, wait=False)
    time.sleep(1.2)
    return p

click_by_onclick("dsAddAccount('DOUYIN')", '抖音-新增账号')
print('[5] 已点抖音「＋ 新增账号」，弹窗存在 =', c.js("!!document.getElementById('dsAddModal')"))
c.shot(os.path.join(OUT, 'B_新增账号弹窗.png'))

# ---- 输入备注名（真实键盘）----
c.type_text('#dsAddName', '城南门店号', 400)
print('[6] 备注名 =', c.js("(document.getElementById('dsAddName')||{}).value"))
c.shot(os.path.join(OUT, 'C_填备注名.png'))

# ---- 点「生成二维码」----
click_by_onclick("dsAddGo('DOUYIN')", '生成二维码')
time.sleep(3)
print('[7] 扫码弹窗 =', c.js("!!document.getElementById('dsScanModal')"))
print('    弹窗标题 =', c.js("(function(){var m=document.getElementById('dsScanModal');"
                            "return m?m.querySelector('div').textContent.slice(0,40):'';})()"))

# 轮询观察（最长 45 秒）
for i in range(28):
    time.sleep(3)
    st = c.js("(function(){var e=document.getElementById('dsScanState');return e?e.textContent:'(弹窗已关)';})()")
    img = c.js("(function(){var e=document.getElementById('dsScanImg');"
               "return e?(e.style.display+'|'+e.getAttribute('src')+'|'+e.naturalWidth):'(无)';})()")
    ph = c.js("(function(){var e=document.getElementById('dsScanPh');"
              "return e?(e.style.display+'|'+e.textContent.slice(0,40)):'(无)';})()")
    print('    [%2ds] state=%s | img=%s | ph=%s' % ((i + 1) * 3, st, img, ph))
    if i == 4:
        c.shot(os.path.join(OUT, 'D_新账号扫码弹窗.png'))
    if '已扫码' in st or '没找到' in st or '失败' in st or '超时' in st:
        break

c.shot(os.path.join(OUT, 'E_新账号扫码结果.png'))
c.js("(function(){var m=document.getElementById('dsScanModal');if(m)m.remove();return 1;})()")
print('[8] 抖音新账号演示结束\n')

# ---- 解码校验演示：微信公众号（真码）----
c.goto(BASE + '/ai/distribute', 3500)
time.sleep(2)
click_by_onclick("dsScanBind('WECHAT_OA'", '微信公众号-扫码')
print('[9] 微信公众号弹窗 =', c.js("!!document.getElementById('dsScanModal')"))
for i in range(10):
    time.sleep(3)
    st = c.js("(function(){var e=document.getElementById('dsScanState');return e?e.textContent:'(弹窗已关)';})()")
    img = c.js("(function(){var e=document.getElementById('dsScanImg');"
               "return e?(e.style.display+'|'+e.naturalWidth):'(无)';})()")
    print('    [%2ds] %s | img=%s' % ((i + 1) * 3, st, img))
    if '已扫码' in st or '没找到' in st or '失败' in st or '超时' in st or '已登录' in st:
        break
    if img.startswith('block'):
        break
c.shot(os.path.join(OUT, 'F_微信公众号.png'))
c.js("(function(){var m=document.getElementById('dsScanModal');if(m)m.remove();return 1;})()")

# ---- 解码校验演示：大众点评（此前是假码：首页风景图）----
c.goto(BASE + '/ai/distribute', 3500)
time.sleep(2)
click_by_onclick("dsScanBind('DIANPING'", '大众点评-扫码')
print('[10] 大众点评弹窗 =', c.js("!!document.getElementById('dsScanModal')"))
for i in range(28):
    time.sleep(3)
    st = c.js("(function(){var e=document.getElementById('dsScanState');return e?e.textContent:'(弹窗已关)';})()")
    img = c.js("(function(){var e=document.getElementById('dsScanImg');"
               "return e?(e.style.display+'|'+e.naturalWidth):'(无)';})()")
    ph = c.js("(function(){var e=document.getElementById('dsScanPh');return e?e.textContent.slice(0,50):'(无)';})()")
    print('    [%2ds] %s | img=%s | ph=%s' % ((i + 1) * 3, st, img, ph))
    if '已扫码' in st or '没找到' in st or '失败' in st or '超时' in st or '已登录' in st:
        break
c.shot(os.path.join(OUT, 'G_大众点评_假码已被拦截.png'))
c.js("(function(){var m=document.getElementById('dsScanModal');if(m)m.remove();return 1;})()")

print('\nDEMO_DONE 截图目录:', OUT)
c.close()

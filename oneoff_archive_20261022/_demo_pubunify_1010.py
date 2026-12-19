# -*- coding: utf-8 -*-
r"""规矩 30 真实演示：最终审核统一到个人账号体系（派发链路）
真浏览器真点击：选任务 → 审核通过发布 → 账号勾选弹窗（备注名/主号）→ 只留抖音 → 确认 →
流水线记 DISPATCHED → 发布器执行 → 结果回填。

副作用说明：发布器 prepare 阶段只上传并停在 AWAIT_CONFIRM（草稿），不会真的点发布。
"""
import sys, time, json, os

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from _cdp import open_tab

BASE = 'https://lenscabin.com/merchant'
TASK = 'CP55390A42'
KEEP = '抖音'          # 只保留这一个平台，限制副作用
OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), '_demo1010')
os.makedirs(OUT, exist_ok=True)

c, tid = open_tab(BASE + '/ai/pipeline', 6000)
time.sleep(3)

# 会话过期则先登录
if '/login' in (c.js('location.href') or ''):
    ids = c.js("(function(){var a=Array.from(document.querySelectorAll('input'));var o=[];"
               "for(var i=0;i<a.length;i++){if(a[i].type==='password')o.push('P:'+(a[i].id||a[i].name||''));"
               "else if(a[i].type==='text')o.push('T:'+(a[i].id||a[i].name||''));}return o.join(',');})()")
    print('    登录表单:', ids)
    # 表单只有 name 没有 id，用类型选择器最稳
    c.type_text('input[type=text]', 'sjdz', 300)
    c.type_text('input[type=password]', 'admin321', 300)
    c.js("(function(){var b=document.querySelector('button[type=submit]');"
         "if(b){b.click();return 'submit';}"
         "var a=Array.from(document.querySelectorAll('button'));"
         "for(var i=0;i<a.length;i++){if((a[i].textContent||'').indexOf('登录')>=0){a[i].click();return 'txt';}}"
         "return 'none';})()")
    time.sleep(5)
    c.goto(BASE + '/ai/pipeline', 6000)
    time.sleep(3)

time.sleep(2)
print('[1] 流水线页 ->', c.js('location.href'), '|', c.js('document.title'))
print('    任务数 =', c.js('(window.PL_TASKS||[]).length'))


def click_js(match_js, label):
    """match_js: 返回 bool 的 JS 表达式（变量 e 为候选元素）
    滚动策略：沿祖先链逐个设置 scrollTop（页面有内部滚动容器，单纯 scrollIntoView 不生效）。"""
    ok = c.js("(function(){var a=Array.from(document.querySelectorAll('button,[onclick],div,span'));"
              "for(var i=0;i<a.length;i++){var e=a[i];if(%s){"
              "var p=e.parentElement;"
              "while(p&&p!==document.body){if(p.scrollHeight>p.clientHeight+4){"
              "p.scrollTop=Math.max(0,e.offsetTop-p.clientHeight/2);}p=p.parentElement;}"
              "e.scrollIntoView({block:'center',behavior:'auto'});"
              "return true;}}return false;})()" % match_js)
    if not ok:
        raise RuntimeError('找不到元素: ' + label)
    time.sleep(1.2)
    p = c.js("(function(){var a=Array.from(document.querySelectorAll('button,[onclick],div,span'));"
             "for(var i=0;i<a.length;i++){var e=a[i];if(%s){var r=e.getBoundingClientRect();"
             "return {x:r.left+r.width/2,y:r.top+r.height/2,w:r.width,h:r.height,vh:window.innerHeight};}}"
             "return null;})()" % match_js)
    if p and -50 <= p['y'] <= (p.get('vh') or 900) - 20 and p['w'] > 0:
        for t in ('mousePressed', 'mouseReleased'):
            c.send('Input.dispatchMouseEvent', {'type': t, 'x': p['x'], 'y': p['y'], 'button': 'left',
                                                'clickCount': 1, 'buttons': 1 if t == 'mousePressed' else 0},
                   wait=False)
        time.sleep(1.2)
        return p
    # 兜底：元素仍在视口外（深层内部滚动容器），直接触发该元素自身的点击
    print('    ⚠ %s 不在视口（y=%s），改用元素自身 click()' % (label, p and p['y']))
    c.js("(function(){var a=Array.from(document.querySelectorAll('button,[onclick],div,span'));"
         "for(var i=0;i<a.length;i++){var e=a[i];if(%s){e.click();return true;}}return false;})()" % match_js)
    time.sleep(1.4)
    return p


# ---- 切到「创作流水线」标签页（真实点击）----
click_js("(e.getAttribute&&(e.getAttribute('onclick')||'').indexOf(\"switchTab('pipeline')\")>=0)",
         '创作流水线 tab')
time.sleep(6)
print('    切页后 任务数 =', c.js('(window.PL_TASKS||[]).length'))

# ---- 选任务 ----
click_js("(e.getAttribute&&(e.getAttribute('onclick')||'').indexOf(\"plPickTask('%s')\")>=0)" % TASK,
         '任务卡 ' + TASK)
time.sleep(2)
print('[2] 当前选中任务 =', c.js('window.PL_TASK && PL_TASK.taskId'),
      '| 状态 =', c.js('window.PL_TASK && PL_TASK.status'),
      '| publishStatus =', c.js('window.PL_TASK && PL_TASK.publishStatus'))

# ---- 点「审核通过发布」 ----
click_js("(e.tagName==='BUTTON'&&(e.textContent||'').indexOf('审核通过发布')>=0)", '审核通过发布按钮')
time.sleep(3)
modal_on = c.js("(function(){var m=document.getElementById('publishSelectModal');"
                "return m ? getComputedStyle(m).display : 'none';})()")
print('[3] 账号勾选弹窗 display =', modal_on)
print('    弹窗内容:', (c.js("(document.getElementById('pubSelList')||{}).innerText") or '').replace('\n', ' / '))
print('    计数:', c.js("(document.getElementById('pubSelCount')||{}).textContent"))
c.shot(os.path.join(OUT, 'I_审核通过_账号勾选弹窗.png'))

# ---- 只保留抖音：其余取消勾选（真点复选框）----
n = c.js("(function(){var a=document.querySelectorAll('.pubSelBox');var k=0,all=[];"
         "for(var i=0;i<a.length;i++){all.push(a[i].getAttribute('data-p')+':'+a[i].getAttribute('data-id'));"
         "if(a[i].getAttribute('data-p')!==%s && a[i].checked){a[i].click();k++;}}"
         "return JSON.stringify({unchecked:k,all:all});})()" % json.dumps(KEEP))
time.sleep(1)
print('[4] 取消勾选 =', n)
print('    计数:', c.js("(document.getElementById('pubSelCount')||{}).textContent"))
c.shot(os.path.join(OUT, 'J_只保留抖音.png'))

# ---- 确认发布 ----
click_js("(e.tagName==='BUTTON'&&(e.textContent||'').trim()==='确认发布')", '确认发布')
time.sleep(6)
print('[5] 提交后 PL_TASK =', c.js('window.PL_TASK && PL_TASK.taskId'), '（应为 null，页面已刷新）')

# ---- 重新拉任务，看 publishStatus ----
for i in range(12):
    time.sleep(5)
    st = c.js("(function(){var t=(window.PL_TASKS||[]).filter(function(x){return x.taskId===%s;})[0];"
              "return t ? (t.status+'|'+t.publishStatus+'|'+(t.publishPlatforms||'')) : 'NONE';})()" % json.dumps(TASK))
    print('    [%2ds] %s' % ((i + 1) * 5, st))
    if st and st.split('|')[1] and st.split('|')[1] != 'REVIEW':
        break

# 选中该任务，把发布结果面板截下来
try:
    click_js("(e.getAttribute&&(e.getAttribute('onclick')||'').indexOf(\"plPickTask('%s')\")>=0)" % TASK, '任务卡2')
    time.sleep(3)
except Exception as e:
    print('    重新选任务失败:', e)
print('    发布结果面板:', (c.js("(document.getElementById('detailPub')||{}).innerText") or '').replace('\n', ' / '))
c.shot(os.path.join(OUT, 'K_已派发_发布结果.png'))
print('\nDEMO2_DONE', OUT)
c.close()

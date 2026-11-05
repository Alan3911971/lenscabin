# -*- coding: utf-8 -*-
"""生产静态页替换后的验收（第二轮，含 cache-busting 与断言）。
只读页面 + 走一次真实验证码登录，不写任何业务数据。"""
import json, re, time
from playwright.sync_api import sync_playwright

BASE = 'https://lenscabin.com'
PHONE = '13851918986'
CODE = '123456'
CB = str(int(time.time()))
R, F = {}, []

def chk(name, cond, detail=''):
    R[name] = {'pass': bool(cond), 'detail': detail}
    F.append(cond)
    print(('[PASS] ' if cond else '[FAIL] ') + name + ('  ' + detail if detail else ''), flush=True)

with sync_playwright() as pw:
    b = pw.chromium.launch(headless=True, args=['--no-sandbox','--no-zygote','--disable-dev-shm-usage'])
    ctx = b.new_context(viewport={'width': 420, 'height': 900})
    page = ctx.new_page()

    # ---- 1. login：验证码按钮真发请求 ----
    page.goto(BASE + '/login.html?cb=' + CB, wait_until='domcontentloaded', timeout=45000)
    page.click('.login-tab[data-type="code"]')
    page.fill('#codeMobile', PHONE)
    try:
        with page.expect_response(lambda r: '/auth/sms/send' in r.url, timeout=20000) as ri:
            page.click('#sendCodeBtn')
        st, body = ri.value.status, ri.value.text()[:120]
    except Exception as e:
        st, body = 0, str(e)
    chk('1 登录页「获取验证码」真调接口', st == 200 and 'success' in body, 'HTTP %s %s' % (st, body))
    time.sleep(1)
    btn = page.inner_text('#sendCodeBtn')
    chk('2 按钮进入倒计时', bool(re.match(r'^\d+s$', btn.strip())), btn)

    # ---- 2. 登录 + 登录态带 id ----
    page.fill('#code', CODE)
    page.click('#codeLoginForm .login-btn')
    try:
        page.wait_for_url(re.compile(r'member\.html'), timeout=25000)
    except Exception:
        pass
    time.sleep(1.5)
    u = page.evaluate("() => { try { return JSON.parse(localStorage.getItem('lenscabin_user')||'{}') } catch(e){ return {} } }")
    chk('3 登录后落地会员中心', 'member.html' in page.url, page.url)
    chk('4 登录态含数字 id', isinstance(u.get('id'), int) and u.get('id') > 0,
        'id=%s memberId=%s nickname=%s' % (u.get('id'), u.get('memberId'), u.get('nickname')))

    # ---- 3. 会员中心：试戴记录 ----
    time.sleep(3)
    tr = page.evaluate("""() => {
        const e = document.getElementById('tryonRecords');
        return e ? {text: e.innerText.replace(/\\s+/g,' ').slice(0,160), imgs: e.querySelectorAll('img').length} : {text:'(元素缺失)', imgs:0};
    }""")
    chk('5 AI试戴记录有数据', tr['imgs'] > 0 and '暂无' not in tr['text'],
        '%d 张图 | %s' % (tr['imgs'], tr['text'][:110]))

    # ---- 4. 会员中心：会员订单已支付显示已完成 ----
    rows = page.evaluate("""() => {
        const lines = document.body.innerText.split('\\n').map(s=>s.trim()).filter(Boolean);
        const out = [];
        lines.forEach((l,i) => { if (l.indexOf('知遇会员（') === 0) out.push(lines.slice(i, i+4).join(' | ')); });
        return out;
    }""")
    joined = ' || '.join(rows)
    chk('6 会员中心：0.01 会员单显示已完成', '已完成' in joined and '知遇会员（0.01元）' in joined, joined[:150])
    chk('7 会员中心：297 会员单仍待付款（未支付不误判）', '待付款' in joined, joined[:150])

    # ---- 5. 订单页：会员单不出现加工/物流 ----
    page.goto(BASE + '/orders.html?cb=' + CB, wait_until='domcontentloaded', timeout=45000)
    time.sleep(4)
    cards = page.evaluate("""() => {
        const out = [];
        document.querySelectorAll('#ordersContainer .order-card').forEach(c => {
            const t = c.innerText.replace(/\\s+/g,' ');
            if (t.indexOf('知遇会员') >= 0) {
                const badge = c.querySelector('.status') ? c.querySelector('.status').innerText.trim() : '';
                out.push({badge, tags: (c.querySelector('.oi-tags')||{innerText:''}).innerText.replace(/\\s+/g,' ').trim(),
                          hasFlow: !!c.querySelector('.order-flow'), text: t.slice(0,120)});
            }
        });
        return out;
    }""")
    paid = [c for c in cards if '0.01' in c['text']]
    chk('8 订单页：已支付会员单徽标=已完成', bool(paid) and paid[0]['badge'] == '已完成',
        json.dumps(paid, ensure_ascii=False)[:200] if paid else '未找到 0.01 会员单')
    chk('9 订单页：不再出现「快递配送」', not any('快递配送' in c['tags'] for c in cards),
        ' | '.join(c['tags'] for c in cards)[:160])
    chk('10 订单页：不再出现「待加工」', not any('待加工' in c['tags'] for c in cards),
        ' | '.join(c['tags'] for c in cards)[:160])
    chk('11 订单页：会员单不渲染加工进度条', not any(c['hasFlow'] for c in paid), 'flow=%s' % [c['hasFlow'] for c in paid])
    chk('12 订单页：会员单显示「会员权益/已生效」',
        bool(paid) and '会员权益' in paid[0]['tags'] and '已生效' in paid[0]['tags'],
        paid[0]['tags'] if paid else '')

    # ---- 6. 入口 → 专区（按 DOM 判定：fission.html 无 #statBalance，专区页才有。
    #        不用 page.url —— location.replace 后 playwright 可能仍读到旧 URL，误判为未跳转）----
    page.goto(BASE + '/fission.html?cb=' + CB, wait_until='load', timeout=45000)
    jumped = False
    try:
        page.wait_for_selector('#statBalance', state='attached', timeout=15000)
        jumped = True
    except Exception:
        jumped = False
    time.sleep(1)
    chk('13 知遇会员入口直进专区', jumped, 'url=%s 专区元素=%s' % (page.url, jumped))

    if jumped:
        time.sleep(2)
        stat = page.evaluate("""() => {
            const g = id => { const e = document.getElementById(id); return e ? e.innerText.replace(/\\s+/g,'').trim() : '(缺失)'; };
            // 提现面板默认隐藏，innerText 读不到 → 用 textContent
            const all = document.body.textContent;
            return {balance: g('statBalance'), teams: g('statTeams'), directs: g('statDirects'),
                    earned: g('statEarned'), dividend: g('statDividend'),
                    fee: (all.match(/手续费\\s*[0-9.]+%/)||['(无)'])[0]};
        }""")
        chk('14 专区四指标为小程序口径',
            stat['teams'].endswith('/7') and stat['directs'].endswith('/9') and stat['earned'] != '(缺失)',
            json.dumps(stat, ensure_ascii=False))
        chk('15 提现文案写 1.3% 手续费', '1.3%' in stat['fee'], stat['fee'])

    # ---- 7. intro=1 回链不跳 ----
    page.goto(BASE + '/fission.html?intro=1&cb=' + CB, wait_until='domcontentloaded', timeout=45000)
    time.sleep(3.5)
    still_intro = page.evaluate("() => !document.getElementById('statBalance')")
    chk('16 「活动介绍」回链 ?intro=1 不被踢回专区', still_intro, page.url)

    b.close()

print('\n=== 汇总：%d/%d 通过 ===' % (sum(1 for x in F if x), len(F)))
print('===RESULT_JSON===')
print(json.dumps(R, ensure_ascii=False, indent=1))

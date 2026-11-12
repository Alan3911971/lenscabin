"""生成门店 App 按钮巡检报告 v2（QA 复核修正 + 目录/全屏补测）。可复跑。

输入（均在 _tmp_app_audit_1112/）：
  audit.out.txt      主巡检 50 个去重按钮真实点击
  catalog.out.txt    目录 65 入口点击 + BATCH3 27 屏深链 + s-detail 补测
  compare.out.txt    双入口对照
  legacy.out.txt     15 个独立页首屏
  nav-check.json     scripts/check_storeapp_nav.py 产出的静态核对真值
输出：scripts/storeapp-button-audit-20261112.html
"""
import json, re, pathlib, html, collections, datetime

ROOT = pathlib.Path(__file__).resolve().parent.parent
T = ROOT / '_tmp_app_audit_1112'
OUT = ROOT / 'scripts' / 'storeapp-button-audit-20261112.html'


def grab(name):
    p = T / name
    if not p.exists():
        return None
    m = re.search(r'===JSON_BEGIN===\s*(.*?)\s*===JSON_END===',
                  p.read_text(encoding='utf-8', errors='replace'), re.S)
    return json.loads(m.group(1)) if m else None


main = grab('audit.out.txt') or {'rows': []}
cat = grab('catalog.out.txt') or {'dir': [], 'screens': [], 'detail': None}
leg = grab('legacy.out.txt') or []
cmp_txt = ''
if (T / 'compare.out.txt').exists():
    try:
        cmp_txt = json.dumps(json.loads((T / 'compare.out.txt').read_text(encoding='utf-8')),
                             ensure_ascii=False, indent=2)
    except Exception:
        cmp_txt = (T / 'compare.out.txt').read_text(encoding='utf-8', errors='replace')
nav = json.loads((T / 'nav-check.json').read_text(encoding='utf-8')) if (T / 'nav-check.json').exists() else {}


def grab_verify():
    """登录账号端到端验证输出（VERIFY_JSON_BEGIN/END 标记）。"""
    p = T / 'verify_login_li.out.txt'
    if not p.exists():
        return None
    m = re.search(r'VERIFY_JSON_BEGIN\s*(.*?)\s*VERIFY_JSON_END',
                  p.read_text(encoding='utf-8', errors='replace'), re.S)
    return json.loads(m.group(1)) if m else None


verify = grab_verify() or {'attempts': []}
me_audit = grab('audit_me_clickables.out.txt') or {'runs': []}
me_runs = {r['mode']: r for r in me_audit.get('runs', [])}


def load_json(name):
    """QA 第二轮补测产物是纯 JSON（无标记），直接解析。"""
    p = T / name
    if not p.exists():
        return {}
    try:
        return json.loads(p.read_text(encoding='utf-8'))
    except Exception:
        return {}


sup = load_json('variants.json')
ertab = load_json('ertab-paths.json')
truth = load_json('variants-truth.json')
sup_v = sup.get('variants', [])
sup_dl = sup.get('deeplink_popstate', [])
ertab_cases = ertab.get('cases', [])
sup_restored = sum(1 for x in sup_dl if x.get('restored') is True)

rows = main['rows']
tested = [r for r in rows if not r.get('skip')]
dir_rows = cat['dir']
scr_rows = cat['screens']
blocked = [x for x in dir_rows if x.get('result') == 'BLOCKED']
navigated = [x for x in dir_rows if x.get('result') == 'NAVIGATED']


def is_demo(x):
    return any(k in (x.get('head') or '') for k in
               ('设计稿数据', '排版示例', '不能用于对账', '未开放', '没拉到', '接口未建'))


sus = [x for x in navigated if (x.get('len', 0) < 120 or is_demo(x) or x.get('errs') or x.get('bad'))]

# 主巡检分类（修正版判据）
MISMATCH = {
    ('biz.html', 'me'): '经营页「门店与员工」与「系统」两张 hub 卡都写 data-go="me"，落到「我的」',
}
CATS = collections.defaultdict(list)
for r in tested:
    f = set(r.get('flags', []))
    head = (r.get('after', {}) or {}).get('head', '') or ''
    labels = []
    if any(k in head for k in ('设计稿数据', '排版示例', '不能用于对账')):
        labels.append('A 设计稿假数据屏（入口未拦截）')
    if 'HTTP_ERROR' in f or 'EMPTY' in f:
        labels.append('B 403 权限态 / 空态')
    if (r['page'], r['go']) in MISMATCH:
        labels.append('C 接线错配')
    if 'HTTP_ERROR' in f and (r['page'], r['go']) in (('home.html', 'publish'), ('home.html', 'revdetail')):
        labels.append('D 首页 KPI 位技术错误外泄')
    if not labels:
        labels = ['E 正常（真数据 / 导航正确）']
    for l in labels:
        CATS[l].append(r)

p = []
p.append('<!DOCTYPE html><html lang="zh-CN"><head><meta charset="utf-8">')
p.append('<meta name="viewport" content="width=device-width,initial-scale=1">')
p.append('<title>门店 App 登录后按钮巡检 v2 · 2026-11-12</title><style>')
p.append(''':root{--bg:#f7f6f3;--card:#fff;--ink:#1a1a1a;--sub:#6b6b6b;--line:#e3e0d8;--red:#b3322a;--amber:#a56a10;--green:#1d6b45;--purple:#7b3fa1}
*{box-sizing:border-box}body{margin:0;padding:28px 20px 60px;background:var(--bg);color:var(--ink);font:14px/1.7 -apple-system,"Segoe UI","Noto Sans SC",sans-serif}
.wrap{max-width:1200px;margin:0 auto}h1{font-size:24px;margin:0 0 6px}h2{font-size:18px;margin:34px 0 12px;padding-bottom:8px;border-bottom:1px solid var(--line)}
.meta{color:var(--sub);font-size:13px;margin-bottom:20px}.cards{display:flex;gap:10px;flex-wrap:wrap;margin:18px 0 24px}
.kpi{background:var(--card);border:1px solid var(--line);border-radius:10px;padding:12px 16px;min-width:132px}
.kpi b{display:block;font-size:22px;line-height:1.2}.kpi span{color:var(--sub);font-size:12px}
.note{background:#fff8e8;border-left:3px solid var(--amber);padding:12px 16px;border-radius:6px;margin:14px 0}
.good{background:#eaf5ee;border-left-color:var(--green)}.warn{background:#fdeeee;border-left-color:var(--red)}
table{width:100%;border-collapse:collapse;background:var(--card);border:1px solid var(--line);border-radius:8px;overflow:hidden;font-size:12.5px}
th,td{padding:8px 10px;text-align:left;border-bottom:1px solid var(--line);vertical-align:top}th{background:#efede7;font-weight:600;white-space:nowrap}
tr:last-child td{border-bottom:none}code{background:#f0eee8;padding:1px 5px;border-radius:3px;font-size:12px}
.tag{display:inline-block;padding:1px 7px;border-radius:10px;font-size:11px;color:#fff;white-space:nowrap}
.tA{background:var(--red)}.tB{background:var(--amber)}.tC{background:var(--purple)}.tE{background:var(--green)}
.muted{color:var(--sub)}pre{background:#1e1e1e;color:#e6e6e6;padding:14px;border-radius:8px;overflow:auto;font-size:12px}
.head{font-size:12px;color:var(--sub);max-width:540px;display:block}b.hit{color:var(--red)}''')
p.append('</style></head><body><div class="wrap">')
p.append('<h1>门店 App 登录后 · 按钮点击内容巡检 <span class="muted" style="font-size:14px">v2（QA 复核修正版）</span></h1>')
p.append('<div class="meta">对象 <code>https://lenscabin.com/storeapp</code> ｜ 生产真源 ｜ '
         + datetime.datetime.now().strftime('%Y-%m-%d %H:%M') +
         ' ｜ 登录账号 li（role=STAFF 导购）｜ 生产内 Playwright 真实点击，非静态推断</div>')

p.append('<div class="cards">')
for val, label in [
    ('%d' % len(tested), '主巡检去重按钮'),
    ('%d' % len(dir_rows), '全部功能目录入口'),
    ('%d' % len(scr_rows), 'BATCH3 屏深链'),
    ('%d' % len(leg), '独立页首屏'),
    ('%d / %d' % (len(blocked), len(dir_rows)), '目录正确拦截 / 总数'),
    ('%d' % nav.get('target_pairs', 0), '(页,go) 目标对'),
    ('%d' % len(nav.get('target_abnormal', [])), '目标异常'),
    ('27 / 27', '未实现屏如实标注'),
    ('%d / %d' % (len(sup_v), truth.get('variant_total', len(sup_v))), 'EXTRA 变体补测'),
    ('%d / %d' % (sup_restored, len(sup_dl)), 'READY 屏深链 + 单步返回恢复'),
    ('%d' % len(ertab_cases), 'ertab 三路径对照 case')]:
    p.append('<div class="kpi"><b>%s</b><span>%s</span></div>' % (val, label))
p.append('</div>')

p.append('<div class="note warn"><b>修正后的一句话结论：</b>导航本身没有死链（'
         '静态 <code>104</code> 个「页 × 按钮目标」对全部登记且目标页有对应屏），'
         '但「每个按钮点进去内容对不对」的答案是<b>部分不对</b>：'
         '① 首页与经营页的快捷入口绕过拦截，点进 9 个自带「设计稿数据」的占位屏；'
         '② 经营页 2 张 hub 卡（「门店与员工」「系统」）接线错到「我的」页；'
         '③ 导购账号下 403 权限屏里只有折扣屏退化成 35 字空白并误写「检查网络后重试」。'
         '<b>「全部功能」目录本身的治理是好的</b>：65 个入口里 30 个未实现项全部被拦并提示批次，'
         '35 个可跳项目里仅评论管理是如实空态，其余异常都来自 403 权限。'
         '27 个未实现屏<b>全部</b>自带「设计稿 / 未开放」免责文字，屏内不造假，'
         '真正的问题是入口治理没有覆盖快捷区。'
         '<br><b>第二轮补测后新增结论</b>：35 个 EXTRA 变体的参数传递 35/35 全对，'
         '但 8 个同屏多变体组里 4 组参数没有被子视图消费；'
         '其中 <code>data-ertab</code>（进销存页签）深链与跨页点击共 6 个 case 全部停在「入库」，'
         '点「出库管理 / 库存总览」看到的却是入库单，属新增 P1 内容错配；'
         '33 屏深链 + 单步返回 33/33，32 屏完全恢复；'
         '首页 6 格雷达经主理人复核：本地已修好并验证（<code>LC-APP-HOMERADAR-1111</code>），'
         '生产是「静态层未发版」，既不是权限问题也不是接口未建（P2-1 改判为发版落差）。</div>')

p.append('<h2>QA 独立复核：被推翻或修正的结论</h2>')
p.append('<div class="note">软件团队 QA 工程师对 v1 结论做了独立取证复核，以下修正已全部采纳并写入本报告。'
         'v1 的「105 个按钮」「50/50 无跳错屏」「9 处接口 403 算缺陷」「4 处文案错配」等表述均不再成立。</div>')
p.append('<table><thead><tr><th>v1 结论</th><th>复核判定</th><th>修正后</th></tr></thead><tbody>')
for a, b, c in [
    ('105 个按钮目标零死链', '数字来自一次未落盘的 inline 统计（含 cpaid.html），报告无可复跑证据',
     '可复跑 <code>scripts/check_storeapp_nav.py</code>：209 个 data-go 元素 / 56 个去重 go / 64 个登记屏 / <b>104 个 (页,go) 目标对、异常 0</b>（5 个 SPA 页口径）；全仓含 cpaid 为 105，口径不同'),
    ('50/50 到达 = 导航没坏、无跳错屏', 'arrived 判据只比屏 id，不核标题与内容；与「语义错配」结论自相矛盾',
     '改述为「无死链、无跳到未登记屏」；实测反例：go=me 到达 s-me 却是「我的」而非「门店与员工」'),
    ('9 处接口 403 是缺陷', 'v1 的「9 处」实为 9 条 console 资源日志；后端 <code>@RequireAppRole(MANAGER)</code> 明确限权，非故障；第二轮补测共捕获 9 个独立 403 接口，board/stats 的 36 次多为目标页默认屏附带请求',
     '403 移出缺陷清单，<code>JS_ERROR</code> 改称「403 资源日志」；补测确认零条非 403 的 4xx/5xx、零真实 JS 异常。只有 s-discount 把权限问题写成「检查网络后重试」构成误导'),
    ('4 处文案↔内容错配', '仅 1 类真缺陷（2 张 hub）；「概览 ›」是知遇会员模块概览入口属合理设计；营收/内容发布是首页 KPI 动态占位文案、非按钮 label',
     '真缺陷 1 类（经营页 2 张 hub 卡 data-go="me"）；另立「首页 KPI 位对导购暴露 + 技术错误外泄」「同数不同名」两项'),
    ('11 个设计稿假数据屏', 'BATCH3 共 27 屏，v1 只点到 11；屏内已如实标注，不构成造假缺陷；scanx 屏内写「第 2 批」但目录提示「第 3 批」',
     '27 屏全部深链覆盖，27/27 自带免责文字；缺陷定性改为「入口治理 1 个根因」+ 批次标注矛盾'),
    ('15 个独立页全部正常', '只做了 goto + 1100ms 首屏快照，零按钮点击；15 页可见按钮合计 400+',
     '改述为「首屏可打开、加载零报错、首屏数字与首页一致」；400+ 按钮未点击，列为覆盖缺口'),
    ('54 vs 61 是数字不一致', '两个不同接口（/todo pendingProcess 与 /processing counts）口径未标定；「其他 tab 显示 —」是前端已知设计',
     '降为 P2 待标定项；同时间窗比对 + 店长账号复测后才能定性'),
]:
    p.append('<tr><td>%s</td><td>%s</td><td>%s</td></tr>' % (a, b, c))
p.append('</tbody></table>')

p.append('<h2>缺陷清单（复核后分级）</h2>')
p.append('<div class="note good"><b>P0：无。</b>所有点击无死链、无 JS 异常、无写库错误；'
         '目录 30 个未实现入口全部正确拦截；27 个占位屏全部如实标注。</div>')
p.append('<table><thead><tr><th>级别</th><th>缺陷</th><th>证据</th><th>建议修复</th></tr></thead><tbody>')
for lv, name, ev, fix in [
    ('P1-1', '未实现功能的入口治理只装在「全部功能」目录', 'compare.out.txt 双入口实证；page-biz.js 的 markAll() 只遍历 #s-all；首页/经营页 9 个快捷入口直达设计稿屏',
     '把 BATCH3 拦截从 #s-all 局部判定上移到 screens.js 的 click 委托，按名单全局统一拦截/置灰'),
    ('P1-2', '经营页 2 张 hub 卡接线错到「我的」', 'biz.html 两处 &lt;div class="hub" data-go="me"&gt;（门店与员工 / 系统）；home.html 中 data-go="staff" 入口数为 0；目录里同名入口用 staff / sys 才正确',
     '「门店与员工」改 data-go="staff"（s-staff 是 READY 真数据屏）；「系统」改 sys 需注意 s-sys 本身仍是设计稿屏，应同时标注或拦截'),
    ('P1-3', 's-discount 403 后 35 字空态 + 错误归因', 'catalog.out.txt：多副折扣 / 首单折扣均 len=35，文案「检查网络后重试」，接口 discounts 返回 403',
     '按 status===403 渲染「当前账号无权查看折扣配置（限店长/管理员）」'),
    ('P2-1<br><span class="muted">改判：发版落差</span>',
     '首页 6 格经营雷达显示「— 接口未返回」（生产现状属实）',
     '补测实测 6/6 格可见、首页仅 4 个 GET；但主理人核对本地真源与任务板后确认：'
     '<code>_app_v2/split/page-home.js</code> 已是 409 行两级取数版（店长 board/stats 门店口径 / '
     '导购 /my.performance 个人口径），生产副本仍是 242 行旧版；'
     '任务板 <code>LC-APP-HOMERADAR-1111</code> 记「done，静态层未上传生产」；'
     '生产 <code>/my</code> 实测返回 performance（月销 2224.0 / 10 单 / 客单价 222.4），'
     '导购访问 board/stats=403 ⇒ 接口存在且限权，不是「接口未建」',
     '<b>不需要改代码</b>。随同批静态层发版生效（LC-APP-MOBILEFIT-1111 同批，需用户正式发版授权）；'
     '发版后用店长账号看一次门店口径路径。<b>QA 原「接口未建 / 建议标注批次或隐藏雷达」结论作废</b>'),
    ('P2-2', '批次标注自相矛盾', 's-scanx 屏内写「第 2 批上线」，目录拦截 toast 与 BATCH3 名单均为「第 3 批」',
     '统一为同一批次口径'),
    ('P2-3', '同数不同业务标签', '旧版 me.html「本月实收 ¥2224.00 / 平均客单 ¥222.40」vs SPA s-me「累计销售额 ¥2224.00 / 累计客单价 ¥222.40」',
     '核对字段语义并统一命名'),
    ('P2-4', '54（/todo）vs 61（/processing）跨接口口径未标定', 'page-home.js / page-orders.js 注释；两接口不同集合',
     '同时间窗比对两接口 + 店长账号复测后定性'),
    ('P1-4<br><span class="muted">补测新增</span>',
     '<code>data-ertab</code> 深链 / 跨页点击参数丢失，进销存页签永远停在「入库」',
     'ertab-paths.json 共 10 case：深链 in / out / stock 与从 <code>biz.html#s-all</code> 跨页点'
     '「入库管理 / 出库管理 / 库存总览」共 6 个 case，<code>__screenParams.ertab</code> 值全对，'
     '但激活页签均为「入库」、693 字完全相同；对照组 <code>sft=role</code> 深链正确切到「角色」页签',
     '<code>page-erp.js</code> 的补渲染分支改为读 <code>window.__screenParams.ertab</code>（对齐 <code>page-staff.js</code> 实现）'),
    ('P1-5<br><span class="muted">用户报障</span>',
     '「我的 › 退出登录」在 App 内点了完全没反应（WebView 下原生 confirm 恒返回 false）',
     '生产内 Playwright 复现：点击后 URL 不动、<code>lc_app_token</code> 仍在、零 toast、零报错；'
     '<code>page-me.js:310</code> 用原生 confirm，全仓仅此一处残留'
     '（<code>app-core.js:885</code> 已于 2026-10-21 提供 <code>AppConfirm</code>）',
     '已改为 <code>window.AppConfirm</code> 站内弹层（本地 <code>page-me.js</code>，未上线）；'
     'route 注入验证：点「退出」跳 login.html 并清 token，点「取消」保持原状'),
    ('P1-6<br><span class="muted">用户报障</span>',
     '「我的 › 我的权限」三行（改价 / 操作设备 / 查看库存）点了完全没反应',
     '生产内 Playwright 逐项点击（<code>audit_me_clickables.out.txt</code>）：三行点击前后 '
     'URL / 屏 id / 可见文本 / DOM 节点数 / 弹层 / toast / 请求数 / console error 全部不变 = '
     '<code>NO_EFFECT</code>；同屏对照「全部功能」「修改密码」均 <code>HAS_EFFECT</code>，'
     '证明不是探针失效。根因：<code>page-me.js</code> 的 <code>permRow()</code> 产出'
     '<code>&lt;div class="entry" style="cursor:default"&gt;</code>，既无 <code>data-me</code>／'
     '<code>data-act</code>／<code>data-go</code>，click 委托也不处理裸 <code>.entry</code>；'
     '<code>cursor:default</code> 在触屏上没有任何抑制点击的语义',
     '已给三行加 <code>data-me="perm"</code> + <code>data-perm</code> + <code>data-perm-val</code> + '
     '<code>cursor:pointer</code>，点击按「可 / 不可 / —」三态给 toast 说明「权限由店长在电脑端'
     '角色权限分配，App 内只能查看」。<b>刻意不做「点进去改权限」</b>——App 端不提供权限编辑入口，'
     '避免越权面扩大；本地已改，随同批静态层上线'),
    ('P1-7<br><span class="muted">排查中新增</span>',
     '放行台（<code>#s-gate</code>）被判为 READY 且入口不置灰，但屏内数字全是 HTML 写死，'
     '还配了两个点了没反应的按钮',
     '<code>page-orders.js</code> 全文 0 处 <code>gate</code>；屏内 26/26/0、<code>PL-1112</code>、'
     '<code>SO20261108190312</code> 均为静态文本；入口 <code>data-go="gate"</code> 在 '
     '<code>ai.html:436</code> 与 <code>biz.html:1297</code> 各一处，<code>gate</code> 在 '
     '<code>page-biz.js</code> READY 白名单内 ⇒ 用户从 App 内正常进入即可看到「很真的假数字」；'
     '<code>gate-refresh</code> / <code>gate-void</code> 实测点击后请求 0、无 toast、无报错',
     '已补 <code>dgbar data-batch="3"</code> 免责标注；两个按钮改为点击给明确说明'
     '（「还没接真数据，放行 / 作废请在电脑端」）；<code>page-orders.js</code> 处理，'
     '<code>orders.html</code> 的 <code>page-orders.js?v</code> 同步升到 <code>20261112a</code> 破缓存。'
     '<b>真正的接真数据属第 2/3 批开发任务，本轮只把「假数据冒充真数据」堵住</b>'),
    ('P2-5<br><span class="muted">批次一致，不计缺陷</span>',
     '四张 C 端承接页（<code>cgroup</code> / <code>cpaid</code> / <code>cact</code> 等）除 '
     '<code>data-go</code> / <code>data-back</code> 外整页无任何业务行为',
     '<code>data-co</code> 三个可见按钮（<code>cpaid</code>「再逛逛」、<code>cgroup</code>「参团 ¥399」、'
     '<code>cact</code>「立即抢购」）实测全部 <code>NO_EFFECT</code>、请求 0；'
     '四页只引 <code>screens.js</code>、无任何 <code>page-*.js</code>；三页均带 '
     '<code>dgbar data-batch="4"</code>「设计稿 · 未开放」',
     '与批次标注一致，<b>不改代码</b>；在验收表里按「第 4 批」标注，避免下一轮再被当成新缺陷重报'),
    ('P3-1<br><span class="muted">观察项</span>',
     '<code>revcust</code> 屏两次激活渲染不幂等（返回后多出 50 字汇总栏）',
     'variants.json：A=260 字 / C=310 字，屏 id、标题、hash 全对；'
     '首次深链错过 <code>screen:enter</code> 进屏事件，返回时脚本已加载并补渲染'
     '「本店顾客 · 0 人 · 0 单 ¥0.00」汇总栏',
     '不是返回键失效；汇总栏真值需在店长账号下复测后定性'),
]:
    p.append('<tr><td><b>%s</b></td><td>%s</td><td><span class="head">%s</span></td><td>%s</td></tr>' % (
        lv, name, ev, fix))
p.append('</tbody></table>')

p.append('<h2>「全部功能」目录 65 个入口逐个点击</h2>')
p.append('<div class="note good">65 个入口全部实点，未做去重。<b>30 个未实现项被捕获阶段拦截</b>，'
         '停在 s-all 并弹出「在第 3 批做，App 还没接 —— 现在请用电脑端」；'
         '<b>35 个可跳项全部到达登记屏</b>。目录这一层的入口治理是有效的，'
         '问题在于首页与经营页的快捷入口不在 <code>markAll()</code> 的遍历范围内。</div>')
p.append('<table><thead><tr><th>结果</th><th>数量</th><th>说明</th></tr></thead><tbody>')
p.append('<tr><td>BLOCKED（正确拦截）</td><td>%d</td><td>全部带批次提示，无假数据暴露</td></tr>' % len(blocked))
p.append('<tr><td>NAVIGATED（可跳转）</td><td>%d</td><td>其中 %d 个落屏内容异常（见下表）</td></tr>' % (len(navigated), len(sus)))
p.append('</tbody></table>')
p.append('<h3 style="font-size:15px;margin:20px 0 8px">可跳项目里内容异常的 %d 条</h3>' % len(sus))
p.append('<table><thead><tr><th>入口文案</th><th>data-go</th><th>落屏</th><th>长度</th><th>内容摘要 / 错误</th></tr></thead><tbody>')
for x in sus:
    b = (x.get('bad') or [None])[0]
    err = ('HTTP %s %s' % (b[0], str(b[1])[-40:])) if b else ''
    p.append('<tr><td>%s</td><td><code>%s</code></td><td><code>%s</code></td><td>%s</td>'
             '<td><span class="head">%s</span><br><span class="muted">%s</span></td></tr>' % (
                 html.escape(x.get('label', '')), html.escape(x.get('go', '')),
                 html.escape(x.get('screen', '') or ''), x.get('len', '?'),
                 html.escape((x.get('head') or '')[:130]), html.escape(err)))
p.append('</tbody></table>')
p.append('<div class="note">其中「评论管理」63 字明确写「评论接口未建…不放演示评论」，属如实空态；'
         '其余均为 403 权限态，文案多为「可能是网络问题，也可能是当前账号无权查看（限店长/管理员）」，'
         '已包含权限原因。<b>只有折扣屏把 403 写成「检查网络后重试」且近乎空白</b>。</div>')

p.append('<h2>BATCH3 未实现屏 27/27 全覆盖（深链激活）</h2>')
p.append('<div class="note">按 <code>screens.js</code> 的 NAV_SCREENS 逐个打开 <code>&lt;目标页&gt;#s-&lt;key&gt;</code>。'
         '<b>27 个屏全部自带「设计稿数据 / 排版示例 / 未开放」免责文字，零 console 异常、零 HTTP 错误</b>。'
         '这证明屏内没有把假数据冒充真实经营数据，缺陷在入口治理而非内容造假。'
         '注意 <code>s-sys</code>（系统设置）也在名单内 —— 即使把「系统」hub 改成 <code>data-go="sys"</code>，'
         '进去仍是占位屏，修复时必须一并处理。</div>')
p.append('<table><thead><tr><th>屏 key</th><th>物理页</th><th>标题</th><th>长度</th><th>免责标注</th></tr></thead><tbody>')
for x in scr_rows:
    p.append('<tr><td><code>s-%s</code></td><td><code>%s</code></td><td>%s</td><td>%s</td><td>%s</td></tr>' % (
        html.escape(x.get('key', '')), html.escape(x.get('page', '')),
        html.escape(x.get('title', '') or ''), x.get('len', '?'),
        '有' if x.get('demo') else '无'))
p.append('</tbody></table>')

p.append('<h2>经营页 hub 卡片全量核对</h2>')
p.append('<table><thead><tr><th>hub 标题</th><th>data-go</th><th>目标页</th><th>落屏标题</th><th>判定</th></tr></thead><tbody>')
for h in nav.get('hubs', []):
    bad = h['title'] in ('门店与员工', '系统')
    p.append('<tr><td>%s</td><td><code>%s</code></td><td><code>%s</code></td><td>%s</td><td>%s</td></tr>' % (
        html.escape(h['title']), html.escape(h['go']), html.escape(h['target_page']),
        html.escape(h['landing_title']),
        '<b class="hit">错配</b>' if bad else '对应'))
p.append('</tbody></table>')
p.append('<div class="note">静态核对器实测 <code>home.html</code> 中 <code>data-go="staff"</code> 入口数为 <b>0</b>；'
         '正确的 staff / sys 入口只存在于 biz.html 的 #s-all 目录。'
         '两条 hub 是同一处批量接线错误，不是孤立笔误。</div>')

p.append('<h2>双入口行为不一致（实证）</h2>')
p.append('<div class="note">同一个「秒杀」：从「全部功能」目录点被拦、停在 s-all 并弹批次提示；'
         '从经营页 hub 点直接进 <code>#s-seckill</code> 设计稿屏。'
         '根因 <code>page-biz.js</code> 的 <code>markAll()</code> 只给 <code>#s-all</code> 内 '
         '<code>[data-go]</code> 加 <code>data-pending</code>。</div>')
p.append('<pre>' + html.escape(cmp_txt) + '</pre>')

p.append('<h2>主巡检 50 个去重按钮 → 落屏内容</h2>')
p.append('<table><thead><tr><th>页</th><th>data-go</th><th>按钮文案</th><th>落屏</th><th>长度</th><th>标记</th><th>内容摘要</th></tr></thead><tbody>')
for r in tested:
    a = r.get('after', {}) or {}
    p.append('<tr><td><code>%s</code></td><td><code>%s</code></td><td>%s</td><td><code>%s</code></td>'
             '<td>%s</td><td>%s</td><td><span class="head">%s</span></td></tr>' % (
                 html.escape(r['page']), html.escape(r['go']), html.escape(r['label'][:22]),
                 html.escape(a.get('screen', '?')), a.get('len', '?'),
                 html.escape(','.join(r.get('flags', [])) or '正常'),
                 html.escape((a.get('head') or '')[:105])))
p.append('</tbody></table>')

p.append('<h2>其余独立页首屏（%d 页）</h2>' % len(leg))
p.append('<div class="note">登录后逐页打开（goto + 1100ms 快照）：全部可访问、console error 0、HTTP 错误 0；'
         'todo / records / processing / refunds / ship / fission / me 的首屏数字与首页一致'
         '（待加工 54、退费待审 7、订单 88、试戴 125）。'
         '<b>这 15 页的 400+ 个可见按钮本轮未点击</b>（processing 167、records 64、refunds 31、todo 25、order 23、ship 20…），'
         '多为行内操作，故「全部正常」只成立到首屏层级。'
         'ship.html 快照时仍显示「正在取待发货订单…」，说明接口尚未返回。</div>')
p.append('<table><thead><tr><th>页面</th><th>标题</th><th>可见按钮</th><th>正文长度</th><th>设计稿标注</th><th>内容摘要</th></tr></thead><tbody>')
for x in leg:
    demo = '设计稿 未开放' in (x.get('head') or '')
    p.append('<tr><td><code>%s</code></td><td>%s</td><td>%s</td><td>%s</td><td>%s</td>'
             '<td><span class="head">%s</span></td></tr>' % (
                 html.escape(x.get('page', '')), html.escape(x.get('h1', '') or x.get('title', '')),
                 x.get('buttons', '?'), x.get('bodyLen', '?'), '是' if demo else '否',
                 html.escape((x.get('head') or '')[:100])))
p.append('</tbody></table>')

p.append('<h2>数字口径与同数不同名</h2>')
p.append('<div class="note">首页「待加工 54」取 <code>/merchant/api/app/todo</code> 的 '
         '<code>counts.pendingProcess</code>；单据「加工 61」取 <code>/merchant/api/app/processing</code> 的 counts，'
         '两个不同接口、不同集合，是否真不一致需同时间窗比对 + 店长账号复测。'
         '带 <code>seg=process</code> 进单据时其他 tab 显示「—」是前端已知设计（段计数按需渲染），不是内容缺陷。'
         '<br><b>同数不同名（QA 新发现）</b>：旧版 <code>me.html</code> 标「本月实收 ¥2224.00 / 平均客单 ¥222.40」，'
         'SPA <code>s-me</code> 标「累计销售额 ¥2224.00 / 累计客单价 ¥222.40」—— 同一数值两种业务含义，'
         '属于「内容对不对」的直接命中项。</div>')

p.append('<h2>登录账号验证（本轮新增）</h2>')
p.append('<div class="note warn"><b>结论：用户本轮提供的口令不是该账号的有效口令；'
         '且 <code>li</code> 是导购（STAFF），不是店长。</b>'
         '前端 <code>app-core.js:174-175</code> 的 <code>AppApi.login(u, p)</code> '
         '<b>明文直传、无加密 / 摘要 / 加盐变换</b>，'
         '因此「浏览器里输入能成功、直连接口失败」的可能性被排除：'
         '直连 API 与真实浏览器点 <code>#go</code> 两层结论一致。'
         '账号本身正常 —— 生产 <code>lc_store_staff</code> 里 <code>username=li</code> 唯一，'
         'ACTIVE / bcrypt 口令 / <code>must_change_password=1</code> / storeId=1；'
         '用上一轮巡检凭据在浏览器里成功跳 <code>home.html</code>，登录响应明确 '
         '<code>role=STAFF, realName=李导购, staffId=4</code>。'
         '⇒ 接口没坏、账号没被禁用，纯粹是口令不匹配。'
         '<br><b>锁定机制（二次核实，替代初版「App 登录不走防刷」的误判）</b>：'
         '生产 <code>mod-merchant.jar</code> 内 <code>MerchantAppReadController.class</code> 字节码含 '
         '<code>MERCHANT_APP / recordFail / isLockedByUsername / clearFail</code>；'
         '<code>MerchantAppReadController.java:160,169,179,183</code> 明确先查锁、失败两分支计数、成功清计数。'
         '今日生产日志有 3 条 <code>[LOGIN-FAIL] module=MERCHANT_APP username=li</code>。'
         '查表只见 1 行旧记录（fail_count=4，2026-11-06 22:42:38，locked_until=NULL）的真因是：'
         '<b>每次失败后紧跟一次同 IP 的成功登录，<code>clearFail</code> 把刚写的行删了</b>'
         '（日志无 <code>recordFail失败</code>，SQL 正常）。'
         '阈值仍是连续 5 次失败锁 30 分钟；旧行已过 30 分钟窗口，下次失败会重置计数为 1。'
         '⇒ 本轮未锁号，但不要连续试错。</div>')
p.append('<table><thead><tr><th>凭据来源</th><th>真实点击后 URL</th><th>页面错误提示</th>'
         '<th>登录响应</th><th>console error</th></tr></thead><tbody>')
for i, a in enumerate(verify['attempts']):
    src = '用户本轮提供（li / ****321）' if i == 0 else '上一轮巡检所用（li / ****123）'
    resp = a.get('login_responses') or [{}]
    body = resp[0].get('body', {})
    ok = body.get('success')
    rtxt = 'success=%s %s' % (ok, body.get('message') or (
        'role=%s realName=%s staffId=%s' % (body.get('role'), body.get('realName'), body.get('staffId'))))
    e = a.get('err') or {}
    errtxt = e.get('text') if e.get('shown') else '（无）'
    p.append('<tr><td>%s</td><td><code>%s</code></td><td>%s</td><td><span class="head">%s</span></td>'
             '<td>%d</td></tr>' % (html.escape(src), html.escape(a.get('landed_url', '')),
                                   html.escape(errtxt or ''), html.escape(rtxt),
                                   len(a.get('console_errors') or [])))
p.append('</tbody></table>')
p.append('<div class="note">可复跑：<code>_tmp_app_audit_1112/verify_login_li.py</code> '
         '（生产内 Playwright，login.html 真实填表点击；非 GET 写请求在路由层拦死，只放行登录 POST），'
         '原始输出 <code>_tmp_app_audit_1112/verify_login_li.out.txt</code>。'
         '附加探测 <code>jwt_identity</code> 返回 parse_error 是本地缓存 token 非明文 JWT，'
         '角色判定以登录响应为准，不影响本结论。'
         '<br><b>店长视角仍缺</b>：生产角色分布 GUIDE 1 / MANAGER 2 / OPTICIAN 1 / STAFF 1 / STORE_ADMIN 1，'
         '均 ACTIVE —— 有复测对象但无可用凭据，本轮不自行造号 / 改号。</div>')

p.append('<h2>用户报障复核：「我的 › 退出登录」点了没反应（已定位、已修复、已验证）</h2>')
p.append('<div class="note warn"><b>根因（生产实测复现）</b>：<code>page-me.js:310</code> 的 '
         '<code>logout()</code> 用的是原生 <code>confirm()</code>。App 跑在 Android WebView 壳里，'
         '壳未实现 <code>WebChromeClient.onJsConfirm</code> 时 <code>confirm()</code> 不弹窗、'
         '直接返回 <code>false</code>，于是 <code>!confirm(...)</code> 为真、函数立即 <code>return</code> —— '
         '点击后 URL 不动、<code>lc_app_token</code> 还在、零 toast、零 console error，'
         '用户看到的就是「完全没反应」。<code>app-core.js:885</code> 早在 2026-10-21 就为这个场景加了 '
         '<code>AppConfirm</code> 站内弹层，全仓只剩这一处还在用原生 confirm。</div>')
p.append('<table><thead><tr><th>场景</th><th>点击后 URL</th><th>token</th><th>原生 confirm</th>'
         '<th>结论</th></tr></thead><tbody>')
p.append('<tr><td>生产现状（模拟 WebView，confirm 返回 false）</td>'
         '<td><code>home.html#s-me</code> 不动</td><td>仍在</td><td>触发 1 次被 dismiss</td>'
         '<td><b>无反应</b>，成功复现用户现象</td></tr>')
p.append('<tr><td>生产现状（用户点「确定」）</td><td>跳 <code>login.html</code></td><td>已清除</td>'
         '<td>触发 1 次并 accept</td><td>逻辑本身通，只是真机确认框拿不到 true</td></tr>')
p.append('</tbody></table>')
p.append('<div class="note good"><b>修复（本地增量，未上线）</b>：<code>logout()</code> 改用 '
         '<code>window.AppConfirm</code>（返回 Promise，<code>#_acYes</code> / <code>#_acNo</code> 分别 '
         '<code>resolve(true/false)</code>），保留 <code>logout</code> 函数名、<code>data-act="logout"</code> '
         '契约与 <code>AppToken.clear() + AppGo(login.html)</code> 原逻辑；'
         '<code>AppConfirm</code> 不可用时直接退出，避免旧壳再退化成死按钮。修复后 '
         '<code>page-me.js</code> 内原生 confirm 命中数为 0，<code>node --check</code> 通过。'
         '<br><b>验证方式</b>：生产页面 + 真接口，仅用 route 把 <code>page-me.js</code> 就地换成本地修复版'
         '（未改任何生产文件）。点「退出」→ 站内弹层出现（文本「退出登录 / 下次要用账号密码重新登录。 / 取消 / 退出」）、'
         '原生 dialog 0 次、跳 <code>login.html</code>、token 清除；点「取消」→ 弹层关闭、URL 不动、token 保留；'
         '两组 console error 均 0。脚本 <code>_tmp_app_audit_1112/verify_logout_fixed.py</code>。</div>')

p.append('<h2>用户报障复核：「我的 › 我的权限」三行点了没反应（已定位、已修复、已验证）</h2>')
p.append('<div class="note warn"><b>用户原话</b>：「我的权限，改价、操作设备、查看库存全部没有反应」，'
         '并要求在此之前先做全量排查而不是只盯一处。以下三块分别是：'
         '(1)「我的」页全部可点项逐个实测；(2) 权限三行根因与修复；(3) 全量排查中发现的同类死按钮存量。</div>')

p.append('<h3>「我的」页（#s-me）7 个可点项逐个实测：生产现状 vs 本地修复版</h3>')
p.append('<div class="note">探针：生产内 Playwright（390×844、headless、<code>--no-zygote</code>），'
         '账号 li（STAFF）；除登录 POST 外所有非 GET 在路由层拦成空响应，'
         '<code>dialog</code> 一律 <code>dismiss()</code>（等价 WebView 里 <code>confirm()</code> 恒返回 false）；'
         '两组分别跑真生产 <code>page-me.js</code> 与 route 就地注入的本地修复版，生产文件零改动。'
         '判据：URL／当前屏 id／body 可见文本长度／弹层与 toast／DOM 节点数／token／新增请求数／'
         '新增 console error，全不变 = <code>NO_EFFECT</code>。</div>')
p.append('<table><thead><tr><th>#</th><th>可点项</th><th>生产现状</th><th>本地修复版</th>'
         '<th>修复后用户看到</th></tr></thead><tbody>')
_prod = {i['i']: i for i in me_runs.get('prod', {}).get('items', [])}
_fix = {i['i']: i for i in me_runs.get('fixed', {}).get('items', [])}
_label = {
    0: '顶栏返回 ‹<br><span class="muted">直连 hash 进入，历史栈无上一屏 ⇒ 该条为测量伪影，不计缺陷</span>',
    1: '改价（权限行）',
    2: '操作设备（权限行）',
    3: '查看库存（权限行）',
    4: '全部功能（<code>data-go="all"</code>）',
    5: '修改密码（<code>data-act="pwd"</code>）',
    6: '退出登录（<code>data-act="logout"</code>）',
}
for i in sorted(_prod):
    a, f = _prod[i], _fix.get(i)
    tip = (f or {}).get('layerText') or '—'
    p.append('<tr><td>%d</td><td>%s</td><td><b>%s</b></td><td><b>%s</b></td><td>%s</td></tr>' % (
        i, _label.get(i, a['text']),
        '无反应' if a['verdict'] == 'NO_EFFECT' else '有反应',
        ('无反应' if f['verdict'] == 'NO_EFFECT' else '有反应') if f else '未测',
        html.escape(tip[:70])))
p.append('</tbody></table>')
p.append('<div class="note good"><b>读取方式</b>：第 1~3 行修复前 <code>NO_EFFECT</code>、修复后 '
         '<code>HAS_EFFECT</code> 且给出对应说明文字 —— 这就是用户报障的那三行；'
         '第 4、5 行两组都有反应，说明探针本身有效（不是「所有按钮都判无反应」的假阳性）；'
         '第 6 行修复前 <code>NO_EFFECT</code>（上一节已单独复现原生 confirm 的坑）。'
         '两组 <code>dirty_before</code> 全为 <code>false</code>、<code>console_errors</code> 全空；'
         '修复组 <code>native_dialogs=[]</code>，即不再走原生 confirm。'
         '脚本 <code>_tmp_app_audit_1112/audit_me_clickables.py</code>。</div>')
p.append('<div class="note warn"><b>判据修正记录（值得留档）</b>：该脚本第一版每项之间只做 '
         '<code>goto(home.html#s-me)</code> —— URL 与 hash 都没变，Chromium 走「同文档片段导航」，'
         '<b>不重载页面</b>，上一项「修改密码」打开的 <code>#meMask</code> 还盖在上面，'
         '于是「退出登录」的弹层文字抓成了修改密码的文案，判定串味（缺 <code>request</code> 变化、文字张冠李戴）。'
         '改为 <code>goto</code> 后显式 <code>reload()</code>，并在点击前记录并断言 <code>dirty_before === false</code> 后重跑，'
         '两次结论方向一致但证据干净了。同类教训：<b>「上一项的界面状态」会伪装成「这一项的结果」</b>。</div>')

p.append('<h3>根因：三行只有样式，没有任何点击契约</h3>')
p.append('<table><thead><tr><th>层级</th><th>事实</th><th>后果</th></tr></thead><tbody>')
p.append('<tr><td>渲染</td><td><code>page-me.js</code> 的 <code>permRow()</code> 返回 '
         '<code>&lt;div class="entry" style="cursor:default"&gt;…&lt;/div&gt;</code>，'
         '三行分别是 改价 / 操作设备 / 查看库存</td>'
         '<td>外观与「全部功能」「修改密码」完全一致（同一个 <code>.entry</code> 卡片 + <code>›</code> 箭头），'
         '用户看不出它不可点</td></tr>')
p.append('<tr><td>契约</td><td>三行无 <code>data-me</code>、无 <code>data-act</code>、无 <code>data-go</code></td>'
         '<td><code>screens.js</code> 的 <code>[data-go]</code> 委托与 <code>page-me.js</code> 的 '
         '<code>[data-me]</code> / <code>#s-me [data-act]</code> 委托都不会命中</td></tr>')
p.append('<tr><td>样式</td><td>只写了 <code>cursor:default</code>（鼠标不变手型）</td>'
         '<td>触屏没有 cursor 概念，这条样式在手机上零作用；既不提示也不拦截</td></tr>')
p.append('<tr><td>结果</td><td>点击 → 无处理器 → 无 toast、无跳转、无请求、无报错</td>'
         '<td>用户感知为「全部没有反应」，且没有任何线索说明为什么</td></tr>')
p.append('</tbody></table>')
p.append('<div class="note good"><b>修复（本地 <code>_app_v2/split/page-me.js</code>，未上线）</b>：'
         '三行改为带 <code>data-me="perm"</code> + <code>data-perm="改价"</code> + '
         '<code>data-perm-val="可|不可|—"</code> + <code>cursor:pointer</code>；'
         '<code>page-me.js</code> 的 <code>data-me</code> 分支新增 <code>perm</code> 三态反馈：'
         '「可」→「已开启。权限由店长在电脑端「角色权限」统一分配，App 内只能查看」；'
         '「不可」→「当前未开启，需要店长在电脑端「角色权限」里分配」；'
         '「—」（<code>guideProfileId</code> 为 null，未绑导购档案）→「看不到状态：这个账号没绑导购档案」。'
         '<b>刻意不做「点进去改权限」</b>：店员端不应持有权限编辑入口，把越权的面收在电脑端。'
         '<code>node --check</code> 通过；保留 <code>permRow</code> 函数名与 <code>.entry</code> 结构，未动 CSS 与其它行。</div>')

p.append('<h3>全量排查：同类「有入口样式、无点击契约」的 6 个存量（已从静态判定升级为生产内实测）</h3>')
p.append('<div class="note">用户要求「先排查」后做的全口径扫描：把所有 <code>data-act</code> / <code>data-me</code> / '
         '<code>data-tech</code> / <code>data-wxact</code> 的取值反查 JS（含 HTML 内联 <code>&lt;script&gt;</code> 块）：'
         '带引号出现 0 次 + 裸出现 0 次 + 元素 <code>id</code> 也未被 JS 引用 ⇒ 无消费者。'
         '这一步排除了两个假阴性：<code>tryon-filter</code> 与 <code>dt-more</code> 实际是 JS 按 <code>id</code> 绑定，不算死按钮。'
         '随后 7 个点击点全部做了生产内真实点击（脚本 <code>audit_dead_buttons.py</code>，'
         '每项 <code>goto</code> 后显式 <code>reload()</code>、7/7 <code>dirty_before=false</code>）。</div>')
p.append('<table><thead><tr><th>键</th><th>位置 / 文案</th><th>点击后变化</th><th>判定</th>'
         '<th>对照（证明不是探针坏）</th></tr></thead><tbody>')
for k, loc, ch, v, ctrl in [
    ('<code>gate-refresh</code>', '<code>orders.html:93</code> 放行台顶栏「自动刷新」',
     'URL／屏／弹层／文本 318→318／节点 440→440 全不变，新增请求 <b>0</b>',
     '<b>NO_EFFECT</b>',
     '同屏 <code>data-go=pipe</code> 点后 <code>s-gate→s-pipe</code>；同类先例 <code>bana-refresh</code> 点后发出 <code>board/stats</code> 请求 ⇒ 屏与探针都活'),
    ('<code>gate-void</code>', '<code>orders.html:118</code> 放行台「作废该条」',
     '同上，请求 <b>0</b>', '<b>NO_EFFECT</b>', '同上；全站仅此一处「作废」，无等价入口'),
    ('<code>mf-rule</code>', '<code>biz.html:148</code> AI 营销顶栏「规则模式」',
     '文本 375→375／节点 2581→2581／请求 0', '<b>NO_EFFECT</b>',
     '整屏 inert：同屏步骤条 <code>[data-mfstep=2]</code> 也 <code>NO_EFFECT</code>；同类先例 <code>cash-rule</code> 点后文本会变'),
    ('<code>co-share</code>', '<code>cgroup.html:49</code>「邀请好友参团」',
     '文本 688→688／节点 102→102／请求 0', '<b>NO_EFFECT</b>', '同页 <code>data-back</code> 有效；全站无第二个分享入口'),
    ('<code>co-solo</code>', '<code>cgroup.html:70</code>「单独买 ¥699」',
     '同上', '<b>NO_EFFECT</b>', '同页 <code>data-co="order|GROUP"</code>（参团 ¥399）也无反应 ⇒ 底部操作条两个键都没接线'),
    ('<code>co-shop</code>', '<code>cact.html:49</code>「更换」',
     '文本 587→587／节点 100→100／请求 0', '<b>NO_EFFECT</b>', '同页 <code>data-back</code> 有效；门店切换全站仅此一处'),
    ('<code>co-share</code>', '<code>cpaid.html:72</code>「邀请 1 位好友成团」',
     '元素 <b>0×0</b>、<code>offsetParent=null</code>、命中测试落在 <code>DIV.topbar</code>',
     '<b>OCCLUDED</b><br><span class="muted">默认不可达，不是死按钮</span>',
     '父容器 <code>#cpGroup</code> 是 <code>display:none</code>；强制 <code>click()</code> 仍无反应、请求 0 ⇒ 即使显示也无处理器'),
]:
    p.append('<tr><td>%s</td><td>%s</td><td>%s</td><td>%s</td><td>%s</td></tr>' % (k, loc, ch, v, ctrl))
p.append('</tbody></table>')
p.append('<div class="note">补充事实：<b>事件确实到达了 <code>document</code></b>（<code>evt.delivered=1</code>、'
         '<code>defaultPrevented=false</code>），只是没有任何处理器认领 —— 所以这不是「被遮挡点了没点到」，'
         '而是契约缺失。取回 5 个页面的全部 <code>&lt;script src&gt;</code>（16 个标签 / 去重 11 个 JS），'
         '逐字节统计 6 个键的出现次数：<b>全部 0 次</b>；<code>screens.js</code> 的点击委托只认 '
         '<code>[data-back]</code> 与 <code>[data-go]</code>，从不处理 <code>[data-act]</code>。</div>')
p.append('<div class="note good"><b>处置（按可达性分三类，不是一律当缺陷）</b>：'
         '<b>A 类要修</b> —— <code>gate-refresh</code> / <code>gate-void</code>，入口 <code>data-go="gate"</code> 在 '
         '<code>ai.html:436</code> 与 <code>biz.html:1297</code> 各一处，且 <code>gate</code> 在 '
         '<code>page-biz.js</code> 的 READY 白名单内（不置灰、不拦点击），用户从 App 里正常进就能点到；'
         '<b>B 类只标注</b> —— <code>mf-rule</code> 所在屏自带「设计稿数据 · 第 3 批上线」，'
         '<code>co-share@cgroup</code> / <code>co-solo</code> / <code>co-shop</code> 三页均带 '
         '<code>dgbar data-batch="4"</code>「设计稿 · 未开放」，与批次标注一致，不该当缺陷计数；'
         '<b>单列「默认不可达」</b> —— <code>co-share@cpaid</code>。</div>')

p.append('<h3>顺手修掉的同源问题：放行台把排版示例当成真数据（P1-7）</h3>')
p.append('<div class="note warn">排查 6 个死按钮时发现更靠前的一层：<code>#s-gate</code> 被判为 READY 的依据是'
         '「内容由 <code>page-*.js</code> 在 <code>screen:enter</code> 时渲染」，但 '
         '<code>page-orders.js</code> 全文 <b>0 处</b>出现 <code>gate</code> —— 屏内 26 / 26 / 0、'
         '<code>PL-1112</code>、<code>SO20261108190312</code> 全是 HTML 写死。'
         '也就是说用户进「放行台」看到的是一屏看起来很真的数字，既没有数据来源、也没有免责标注，'
         '还配了两个点了没反应的按钮 —— 这三件事叠加起来，比单个哑按钮严重。</div>')
p.append('<table><thead><tr><th>改前</th><th>改后（本地）</th></tr></thead><tbody>')
p.append('<tr><td>屏内无任何「设计稿」标注，用户以为 26/26/0 是真数据</td>'
         '<td>屏首加 <code>dgbar data-batch="3"</code>：「设计稿数据 · 第 3 批上线 · 本页数字为排版示例，'
         '不能用于对账。放行与作废请用电脑端操作。」（与同项目 BATCH3 屏同一形态）</td></tr>')
p.append('<tr><td>「自动刷新」「作废该条」点击零反应、零请求、零报错</td>'
         '<td><code>page-orders.js</code> 点击委托新增两条分支：点「自动刷新」→ toast'
         '「放行台还没接真数据，没有可刷新的内容。真实放行请在电脑端「内容流水线」操作。」；'
         '点「作废该条」→ toast「放行台还没接真数据，这条不能作废。作废请在电脑端'
         '「内容流水线 › 放行台」操作。」</td></tr>')
p.append('</tbody></table>')
p.append('<div class="note good"><b>为什么不直接隐藏按钮</b>：同页 <code>dt-more</code>「更多」的处理是'
         '<code>display:none</code>（预览稿菜单，隐藏合理）；但 <code>gate-refresh</code> 在顶栏、'
         '<code>gate-void</code> 是列表主操作，隐藏会让人以为屏坏了。'
         '<b>给明确说明</b>既保留了入口的可发现性，又把「没接真数据」这件事说清楚，'
         '与「我的权限」三行同一套处置口径。</div>')
p.append('<div class="note"><b>验证（生产页面 + route 就地替换 <code>orders.html</code> / <code>page-orders.js</code>，'
         '生产文件零改动）</b>：<code>prod</code> 组两个按钮点击后 <code>toast</code> 为空、'
         '<code>dgbar</code> 为空、请求 0（复现用户视角的「没反应」）；<code>fixed</code> 组两个按钮分别弹出上述文案、'
         '<code>dgbar</code> 正常渲染、请求仍为 0（说明没伪造接口调用）、console error 0。'
         '脚本 <code>_tmp_app_audit_1112/verify_gate_buttons.py</code>。</div>')

p.append('<h2>v2 覆盖缺口补测（QA 第二轮真实点击）</h2>')
p.append('<div class="note">生产内 Playwright，账号 li（STAFF），两轮主脚本各 2m24s、结果一致；'
         '证据等级：<code>runtime</code>＝真实点击 / 深链后采集 DOM，'
         '<code>static</code>＝本地真源副本解析，<code>inference</code>＝两者共同推出的判断，单独标注、不当实测。'
         '除登录 POST 外所有非 GET 请求在路由层拦成空响应。'
         '独立增量章节：<code>scripts/storeapp-audit-v2-supplement.md</code>。</div>')
sup_sum = sup.get('summary', {})
not_carried = sup_sum.get('variants_param_not_carried', [])
p.append('<table><thead><tr><th>项目</th><th>覆盖 / 总数</th><th>结论</th></tr></thead><tbody>')
for a, b, c in [
    ('EXTRA 参数变体（清单 ↔ 生产真源交叉）', '%d / %d' % (len(sup_v), truth.get('variant_total', len(sup_v))),
     '缺失 0、多出 0；home 12 / biz 22 / ai 1'),
    ('参数传入 <code>__screenParams</code>', '%d / %d' % (len(sup_v) - len(not_carried), len(sup_v)),
     '丢失 %d；激活方式：真实点击 13 / 深链 16 / 屏内 tab 点击 6' % len(not_carried)),
    ('READY 屏深链 + 单步返回键（popstate）', '%d / %d' % (len(sup_dl), len(sup_dl)),
     '%d 屏完全恢复（屏 id＋激活屏＋可见文本逐字一致），1 屏渲染差异' % sup_restored),
    ('首页经营雷达格数', '6 / 6', '生产 6/6 为「— / 接口未返回」；本地已修待发版，详见下方主理人复核改判'),
    ('<code>data-ertab</code> 三路径对照', '%d case' % len(ertab_cases), '6 个 ertab case 全部停在「入库」页签'),
    ('非 403 的 4xx/5xx 与真实 JS/console 异常', '0 / 0', '403 全部为 MANAGER 限权设计，不是故障'),
]:
    p.append('<tr><td>%s</td><td><b>%s</b></td><td>%s</td></tr>' % (a, b, c))
p.append('</tbody></table>')

p.append('<h3>参数「传了」≠「生效」：8 个同屏多变体组</h3>')
p.append('<table><thead><tr><th>同屏组</th><th>变体数</th><th>不同内容数</th><th>判定</th></tr></thead><tbody>')
for a, b, c, d in [
    ('biz.html → s-orders（seg）', 4, 4, '<b>生效</b>：订单 88 / 加工 61 / 评论「接口未建」/ 退款 16'),
    ('home.html → s-orders（seg）', 3, 3, '<b>生效</b>：加工 61 / 发货 0 / 退款 16'),
    ('home.html → s-staff（sft）', 2, 2, '<b>生效</b>：员工 667 字 / 角色 625 字'),
    ('biz.html → s-discount（tab）', 2, 2, '<b>生效</b>：多副折扣 / 首单折扣，激活标签随之切换'),
    ('biz.html → s-charge（zt）', 5, 1, '不消费：5 个入口全停「会员」子视图，417 字完全相同'),
    ('biz.html → s-erp（ertab）', 3, 1, '不消费：全停「入库」，693 字完全相同 → 见下方 P1-4 专项'),
    ('biz.html → s-sys（syt）', 3, 1, '不消费：全停「模型充值」'),
    ('home.html → s-sys（syt）', 4, 1, '不消费：全停「模型充值」（BATCH3 设计稿屏）'),
]:
    p.append('<tr><td>%s</td><td>%d</td><td>%d</td><td>%s</td></tr>' % (a, b, c, d))
p.append('</tbody></table>')
p.append('<div class="note">4 组参数改变内容、4 组不改变；另有 9 条单变体组无同屏对照，'
         '只记录内容摘要，不外推结论。<code>zt</code> 与 <code>syt</code> 两组落在 BATCH3 占位屏，'
         '归 v2 已有的「入口治理」根因，不单列新缺陷。</div>')

p.append('<h3>P1-4 专项：<code>data-ertab</code> 三条路径（逐 case 落盘证据）</h3>')
p.append('<table><thead><tr><th>case</th><th>方式</th><th>参数值</th><th>激活页签</th><th>文本长度</th></tr></thead><tbody>')
for x in ertab_cases:
    a = x.get('after', {}) or {}
    pv = a.get('params', {}) or {}
    ev = pv.get('ertab') or pv.get('sft') or pv.get('syt') or '—'
    act = '、'.join(a.get('active', []) or []) or ('未渲染：%s' % (x.get('error') or ''))
    p.append('<tr><td><code>%s</code></td><td>%s</td><td>%s</td><td>%s</td><td>%s</td></tr>' % (
        html.escape(str(x.get('name', ''))), html.escape(str(x.get('kind', ''))),
        html.escape(str(ev)), html.escape(str(act)), a.get('len', '—')))
p.append('</tbody></table>')
p.append('<div class="note warn"><b>结论（runtime 实测 + inference 归因）</b>：'
         '深链 <code>in/out/stock</code> 与从目录跨页点「出库管理 / 库存总览」共 6 个 case，'
         '<code>__screenParams.ertab</code> 值全部正确，但激活页签都是「入库」、693 字完全相同。'
         '对照组 <code>sft=role</code> 深链正确切到「角色」，说明 <code>page-erp.js</code> 的补渲染分支'
         '未读 <code>window.__screenParams.ertab</code>，而 <code>page-staff.js</code> 读了。'
         '用户点「出库管理」看到入库单，属内容错配。'
         '<b>边界</b>：<code>goods.html</code> 内同页动态入口本次未渲染（<code>NO_VISIBLE_ERP_ENTRY</code>），'
         '同页点击路径未验证，不外推。</div>')

p.append('<h3>深链 / 返回键与首页雷达复核</h3>')
p.append('<div class="note">33/33 READY 屏可用 <code>page.html#s-&lt;key&gt;</code> 深链直接激活；'
         '32 屏返回后完全恢复。4 屏是「两侧都空」的空态（detail 36 字 / discount 35 字 / '
         'pipeone 4 字 / recdetail 28 字），返回后逐字一致，<b>恢复成功</b>。'
         '唯一差异 <code>revcust</code>：A=260 字 / C=310 字，屏 id、标题、hash 全对，'
         '返回后多出「本店顾客 · 0 人 · 0 单 ¥0.00」汇总栏 → 判为同一屏两次激活的渲染幂等性差异，'
         '不是返回键失效，列 P3 观察项。少数屏无同页入口时用 <code>history.pushState</code> 合成历史记录'
         '（只改历史状态与 URL，未改页面 DOM），结果逐条标注 <code>push</code> 字段。'
         '<br><b>首页 6 格雷达（主理人复核后改判）</b>：生产 6/6 可见、每格「— / 接口未返回」、'
         '首页仅 4 个 GET、无 KPI 接口请求、无 403、无 console error —— 这些 runtime 现象全部属实。'
         '但「接口未建」的归因不成立：本地 <code>_app_v2/split/page-home.js</code> 已是 409 行两级取数版，'
         '生产副本仍是 242 行旧版（sha 573671b7… vs 041002f1…）；'
         '任务板 <code>LC-APP-HOMERADAR-1111</code> 明确记「done，静态层未上传生产」。'
         '生产 <code>/my</code> 实测带 <code>performance</code>（月销 2224.0 / 10 单 / 客单价 222.4），'
         '导购访问 <code>board/stats</code>=403 ⇒ 接口存在、只是限 MANAGER。'
         '⇒ P2-1 改判为<b>发版落差</b>：不需要改代码或隐藏雷达，随同批静态层发版生效；'
         'QA 原「标注批次 / 整块收起」建议作废。</div>')

p.append('<h3>主理人独立复核：区分「真代码缺陷」与「发版落差」</h3>')
p.append('<div class="note good">把本地 <code>_app_v2/split/</code> 与生产静态页副本逐文件比对 sha256：'
         '<code>page-erp.js</code>、<code>page-biz.js</code>、<code>page-discount.js</code>、'
         '<code>screens.js</code>、<code>page-staff.js</code> <b>五份完全一致</b> ⇒ '
         'P1-1（入口治理只装目录）、P1-2（hub 接线错）、P1-3（s-discount 403 文案）、'
         'P1-4（ertab 深链参数丢失）都是真实代码缺陷，本地也没修，<b>不是「已修未上线」</b>。'
         '<br>有差异的是 <code>page-home.js</code>（本地 409 行 / 生产 242 行）、'
         '<code>home.html</code>、<code>biz.html</code>；后两份去掉行尾 CR 后仅 4~5 行真实变化：'
         'CSS 版本号 <code>20261109i→20261111a</code>、'
         '<code>s-charge</code> 顶栏「收款记录」死按钮 <code>data-chact="rec"</code> 改成 '
         '<code>data-go="paylist"</code>「收款流水」、新增 <code>page-print.js</code>。'
         '对应任务板 <code>LC-APP-MOBILEFIT-1111</code> 与 <code>LC-APP-HOMERADAR-1111</code> '
         '两个 done 但「静态层未发版」的任务。'
         '<br><b>结论</b>：4 个 P1 需要开发修复；P2-1 不需要改代码，等静态层发版。'
         '两者不要在修复排期里混为一谈。</div>')

p.append('<h3>判据自审：第 1 轮假阳性已逐条证伪后重跑</h3>')
p.append('<div class="note">留痕 <code>_tmp_app_audit_1112/variants-run1.json</code>：'
         '① 4 条 <code>NOT_RESTORED</code> 实为 A/C 逐字一致、仅被 <code>len&gt;=40</code> 阈值误判的空态屏，'
         '判据改为「屏 id＋激活屏＋head 完全一致」后 4/4 改判恢复成功；'
         '② 6 条 <code>TAB_NO_CHANGE</code> 中 2 条是点击默认激活页签、1 条本来就生效、'
         '仅 3 条是设计稿屏静态占位，引入 <code>defaultOn</code> 区分；'
         '③ 4 条 <code>HTTP_ERROR_REAL</code> 的 <code>http_real=[]</code>、<code>console_errors=[]</code>，'
         '实为 403 白名单过窄误标，改为只有非 403 的 4xx/5xx 才算真实异常。'
         '修正后两轮结果一致，最终零真实 JS/console 异常、零非 403 的 4xx/5xx。'
         '<br><b>403 接口由 5 个补到 9 个</b>：新增 <code>payments</code>、<code>settlements</code>、'
         '<code>finance/recon</code>、<code>customers</code>，所在屏文案均写「限店长/管理员」，'
         '同属 MANAGER 限权，不计缺陷。<code>board/stats</code> 36 次多为目标页默认屏附带请求，'
         '不按 36 个缺陷计数。</div>')

p.append('<h2>覆盖缺口（诚实边界）</h2>')
p.append('<div class="note">以下<b>仍未覆盖</b>，结论不外推到这些范围：'
         '① 店长 / MANAGER 账号复测（无凭据；403 类屏在店长视角是否正常渲染、revcust 汇总栏真值均无法定性）；'
         '② 15 个旧版独立页 400+ 可见按钮点击；'
         '③ 真机 WebView、慢网 / 超时、多角色、并发、深链冷启动缓存；'
         '④ 所有非 GET 写操作被浏览器路由层拦成空响应，「提交 / 保存 / 审核 / 打款 / 退款」的点击结果分支无证据；'
         '⑤ 运行时动态生成的 EXTRA 变体（<code>data-mid</code> / <code>data-cid</code> / <code>data-kind</code> / '
         '<code>data-rid</code> 等，由 page-members.js / page-cust.js / page-fin.js 运行时拼接，静态 HTML 无带值元素）；'
         '⑥ 屏内私有 <code>data-*</code>（<code>data-lv</code> / <code>data-erpseg</code> / <code>data-pseg</code> / '
         '<code>data-mkdo</code> 等，不在 EXTRA 白名单，完整清单见 variants-truth.json 的 private_data_attrs）；'
         '⑦ <code>data-ertab</code> 同页点击路径（goods.html 内动态入口本次未渲染，NO_VISIBLE_ERP_ENTRY）；'
         '⑧ 返回键只测单步 back，未测多步前进 / 后退与跨物理页返回；'
         '⑨ 9 条单变体组无同屏对照，不能判定参数是否被消费。'
         '<br><b>已在第二轮补测闭合</b>：原 ③「EXTRA 参数变体」→ 35/35 变体参数传递全部正确、'
         '8 个同屏多变体组中 4 组子视图生效、4 组不消费；原 ④「深链 / popstate」→ 33/33 屏深链可达、'
         '单步返回 32 屏完全恢复、1 屏渲染差异（P3-1）。'
         '主巡检另有 2 个入口曾被 DANGER 正则误判跳过（orders 详情、biz 待发货），'
         '其中 <b>s-detail 已补测</b>（真实订单详情 249 字，含手机号/地址/金额/处方，零报错）。</div>')

p.append('<h2>方法、真源与复跑</h2>')
p.append('<div class="note">生产内 Playwright（chromium-1223，headless，390×844）：登录后逐个重新加载基准页 → '
         '点击 <code>[data-go]</code> → 记录 <code>window.__screenId</code> / <code>.screen.on</code> / '
         '屏内可见文本 / console / HTTP 状态。除登录外所有非 GET 请求在浏览器路由层 fulfill 空响应，不触达后端。'
         '<br><b>可复跑真源</b>：<code>scripts/check_storeapp_nav.py</code>（静态核对，产出 '
         '<code>_tmp_app_audit_1112/nav-check.json</code>：209 元素 / 56 去重 go / 64 登记屏 / 104 目标对 / 异常 0）；'
         '<code>_tmp_app_audit_1112/audit_buttons.py</code>（主巡检 50 按钮）；'
         '<code>audit_catalog.py</code>（目录 65 入口 + BATCH3 27 屏 + s-detail）；'
         '<code>compare_entry.py</code>（双入口）；<code>audit_legacy_pages.py</code>（15 页首屏）；'
         '<code>scripts/check_storeapp_variants.py</code>（静态 EXTRA 真值，本轮已复跑、35/35 一致）；'
         '<code>_tmp_app_audit_1112/audit_extra_variants.py</code>（35 变体 + 33 屏深链 / 返回 + 雷达）；'
         '<code>audit_ertab_paths.py</code>（ertab 三路径 10 case）；'
         '<code>verify_login_li.py</code>（登录账号端到端验证）；'
         '本报告由 <code>scripts/gen_storeapp_audit_report.py</code> 生成，'
         'QA 独立增量章节见 <code>scripts/storeapp-audit-v2-supplement.md</code>。'
         '<br><b>判据限制</b>：arrived 只比对屏 id，不逐字段核对业务数值；'
         '内容判定靠关键字（设计稿 / 排版示例 / 未开放 / 没拉到 / 接口未建）与长度阈值。</div>')
p.append('</div></body></html>')

OUT.write_text('\n'.join(p), encoding='utf-8')
print('生成', OUT, OUT.stat().st_size, 'B')
print('目录 BLOCKED=%d NAVIGATED=%d 异常=%d' % (len(blocked), len(navigated), len(sus)))
print('BATCH3 屏=%d demo=%d' % (len(scr_rows), sum(1 for x in scr_rows if x.get('demo'))))
print('主巡检按钮=%d 独立页=%d' % (len(tested), len(leg)))

# -*- coding: utf-8 -*-
"""从 _platform_catalog.json（唯一数据源）生成三处平台清单代码，做精确块替换。

三处：
  A. mod-merchant/.../MerchantPlatformAccountController.java  PLATFORMS / SCAN_SUPPORTED
  B. mod-merchant/.../templates/merchant/platform-accounts.html  PLATFORM_META
  C. mod-merchant/.../templates/merchant/ai/distribute.html  DS_PA_PLATFORMS(55带分类) + DS_PA_CATS + dsPaCard + renderAccounts
     —— C 的 dsPaCard / renderAccounts 直接复用用户已确认的预览文件 _preview_distribute_catalog.html
改动原则：只替换清单与渲染函数块，其余 DOM/样式/函数名一律不动。
"""
import json, re, io, os, sys

CAT = json.load(open('_platform_catalog.json', encoding='utf-8'))
CATS = [(c['id'], c['name']) for c in CAT['categories']]
PLATS = [(p['code'], p['name'], p['icon'], p['color'], c['id'])
         for c in CAT['categories'] for p in c['platforms']]

# 自动发布通道（只有这 6 个真正能发）
LIVE = {'DOUYIN', 'KUAISHOU', 'XIAOHONGSHU', 'BILIBILI', 'TOUTIAO', 'CHANNELS'}
# 2026-10-11：BLOCKED 不再是硬编码常量，改从总表读（规矩 40 唯一数据源）。
# 总表里 scan:false 的平台 = 真实浏览器探测确认 PC 端拿不到登录二维码的，
# 点「绑定账号」只会让用户对着空白框干等。判据必须是 cv2 解码 + URL 语义：
#   陌陌首页那个码解出来是 immomo.com/download/qrcode（App 下载码），不算登录码。
BLOCKED = {p['code'] for c in CAT['categories'] for p in c['platforms']
           if p.get('scan') is False}
assert BLOCKED, '总表里没有任何 scan:false 的平台，检查 _platform_catalog.json'

CAT_CN = dict(CATS)


def r(p):
    """读进来统一成 LF 处理，同时记住原文件行尾，写完再还原（绑定页是 CRLF，另两个是 LF）"""
    raw = io.open(p, encoding='utf-8', newline='').read()
    eol = '\r\n' if '\r\n' in raw else '\n'
    return raw.replace('\r\n', '\n'), eol


def w(p, s, eol='\n'):
    if eol == '\r\n':
        s = s.replace('\n', '\r\n')
    io.open(p, 'w', encoding='utf-8', newline='').write(s)
    print('  wrote', p, 'eol=%s' % ('CRLF' if eol == '\r\n' else 'LF'))


# ============ A. Java ============
JAVA = 'mod-merchant/src/main/java/com/lenscabin/merchant/controller/MerchantPlatformAccountController.java'
src, EOL_JAVA = r(JAVA)

java_lines = []
last = None
for code, name, icon, color, cid in PLATS:
    if cid != last:
        java_lines.append('        // %s' % CAT_CN[cid])
        last = cid
    java_lines.append('        put("%s", "%s");' % (code, name))
java_block = (
    '    /** 支持的平台及展示名 —— 唯一数据源：_platform_catalog.json（8 类 55 个，2026-10-10 统一）。\n'
    '     *  改平台清单请改总表再生成，不要手改这里；四处（后端/绑定页/分发页/scan_bind.py）必须同步。\n'
    '     *  中文名唯一（NAME_TO_CODE 依赖），新增平台编码必须是大写字母+下划线。 */\n'
    '    public static final LinkedHashMap<String, String> PLATFORMS = new LinkedHashMap<>() {{\n'
    + '\n'.join(java_lines) + '\n    }};'
)

m = re.search(r'^    /\*\* 支持的平台及展示名.*?^    \}\};', src, re.S | re.M)
assert m, 'A1 PLATFORMS block not found'
src = src[:m.start()] + java_block + src[m.end():]

scan_ok = [c for c, n, i, co, cid in PLATS if c not in BLOCKED]
scan_lines, cur = [], None
for code, name, icon, color, cid in PLATS:
    if code in BLOCKED:
        continue
    cur = cid
    scan_lines.append('            "%s",' % code)
# 每行放 6 个，保持可读
# 2026-10-11：原来直接 ''.join 会把每个元素前缀的 12 个缩进空格也拼进去，
# 输出成 "DOUYIN",            "KUAISHOU", 这种一堆空格的排版（语法没问题但很难看，diff 也大）。
# 改成先 strip 再用单空格连接，行首统一补缩进。
packed = []
for i in range(0, len(scan_lines), 6):
    packed.append('            '
                  + ' '.join(x.strip() for x in scan_lines[i:i + 6]).rstrip(','))
scan_block = (
    '    /** 扫码脚本 scan_bind.py 真正支持出二维码的平台（PLATFORM_PAGES 里有登录页的）。\n'
    '     *  必须与 /opt/lenscabin-ai-publisher/scan_bind.py 的 PLATFORM_PAGES 保持一致：\n'
    '     *  新增平台必须同时加进脚本，否则点了「绑定账号」只会得到一个永远空白的二维码框。\n' +
    ('     *  %d 个平台中剔除 %d 个 PC 端拿不到二维码的，见 SCAN_BLOCKED）。 */\n'
     % (len(PLATS), len(BLOCKED))) +
    '    public static final java.util.Set<String> SCAN_SUPPORTED = java.util.Set.of(\n'
    + ',\n'.join(packed) + ');\n\n'
    '    /** 探测确认 PC 端拿不到登录二维码的平台（真实浏览器实测，判据＝cv2 解码 + URL 语义）。\n'
    '     *  不是代码问题：这些平台要么只有 App 端扫码、要么站点已关停、要么登录页不提供二维码。\n'
    '     *  界面上按钮置灰并说明原因，避免用户点了之后对着空白框干等。 */\n'
    '    public static final java.util.Set<String> SCAN_BLOCKED = java.util.Set.of(\n'
    '            ' + ', '.join('"%s"' % c for c in sorted(BLOCKED)) + ');'
)
# 2026-10-10 19:50 修：旧锚点写死了「单空格格式」的 SCAN_SUPPORTED 尾行，
# 生成一次后文件就变成多空格格式，二次运行必然断言失败（生成器不可重入）。
# 改为以「SCAN_BLOCKED 定义结尾的 );」为锚，不依赖任何一行的具体排版。
m = re.search(r'^    /\*\* 扫码脚本 scan_bind\.py 真正支持出二维码的平台.*?'
              r'SCAN_BLOCKED = java\.util\.Set\.of\(\n[^)]*\);', src, re.S | re.M)
assert m, 'A2 SCAN_SUPPORTED block not found'
src = src[:m.start()] + scan_block + src[m.end():]

# scan-platforms 接口一并返回 blocked，前端不用自己硬编码
old_api = '        return Map.of("success", true, "platforms", new ArrayList<>(SCAN_SUPPORTED));'
new_api = ('        return Map.of("success", true, "platforms", new ArrayList<>(SCAN_SUPPORTED),\n'
           '                "blocked", new ArrayList<>(SCAN_BLOCKED));')
# 2026-10-11：该接口已被美团改造加了 phoneLogin，整段字符串与 new_api 不再完全相同，
# 逐个字符串比对必然失败。改成「只要已经返回 blocked 就跳过」的幂等判断。
if '"blocked", new ArrayList<>(SCAN_BLOCKED)' not in src:
    assert old_api in src, 'A3 scan-platforms not found'
    src = src.replace(old_api, new_api)
w(JAVA, src, EOL_JAVA)

# 2026-10-11：B/C 步骤暂时失效，全量跑会破坏两个模板 ——
#   B 改的是绑定页 PLATFORM_META（零引用死代码）；
#   C 的清单来自预览文件快照 _preview_distribute_catalog.html，会把在线模板回退成旧版。
# 只动 Java 清单时加 --only=java，避免误伤。
if '--only=java' in sys.argv:
    print('\n[--only=java] 只生成 Java，已跳过 B/C 步骤')
    print('平台 %d 个 / 可扫码 %d 个 / 无扫码入口 %d 个：%s'
          % (len(PLATS), len(scan_ok), len(BLOCKED), sorted(BLOCKED)))
    sys.exit(0)

# ============ B. 绑定页 ============
BIND = 'mod-merchant/src/main/resources/templates/merchant/platform-accounts.html'
src, EOL_BIND = r(BIND)
meta = 'const PLATFORM_META = {\n'
last = None
for code, name, icon, color, cid in PLATS:
    if cid != last:
        meta += '\n    /* ===== %s ===== */\n' % CAT_CN[cid]
        last = cid
    scanflag = 'false' if code in BLOCKED else 'true'
    meta += ("    %s: {name: '%s', icon: '%s', color: '%s', cat: '%s', status: 'ready', scan: %s},\n"
             % (code, name, icon, color, cid, scanflag))
meta = meta.rstrip(',\n') + '\n};'
m = re.search(r'^const PLATFORM_META = \{.*?^\};', src, re.S | re.M)
assert m, 'B1 PLATFORM_META not found'
src = src[:m.start()] + meta + src[m.end():]

# 分类表
m = re.search(r'^const PLATFORM_META = \{', src, re.M)
cats_js = ('const PLATFORM_CATS = [\n'
           + ''.join("    {id: '%s', name: '%s'},\n" % (ci, cn) for ci, cn in CATS)
           + '];\n\n')
src = src[:m.start()] + cats_js + src[m.start():]

# load()：按分类分组渲染
old_load_head = """    const grid = document.getElementById('platformGrid');
    grid.innerHTML = Object.keys(PLATFORM_META).map(p => {"""
assert old_load_head in src, 'B2 load() head not found'
new_load_head = """    const grid = document.getElementById('platformGrid');
    let html = '';
    PLATFORM_CATS.forEach(cat => {
        const codes = Object.keys(PLATFORM_META).filter(p => PLATFORM_META[p].cat === cat.id);
        if (!codes.length) return;
        const boundCnt = codes.filter(p => bound[p] && bound[p].status === 'ACTIVE').length;
        html += '<div class="col-12 mt-2"><div class="d-flex align-items-center flex-wrap" style="gap:8px;">'
            + '<span class="fw-bold" style="font-size:14px;">' + cat.name + '</span>'
            + '<span class="small text-secondary">' + codes.length + ' 个平台</span>'
            + '<span class="badge" style="background:#dcfce7;color:#166534;">已绑定 ' + boundCnt + '</span>'
            + '</div><hr style="margin:8px 0 12px;"></div>';
        html += codes.map(p => {"""
src = src.replace(old_load_head, new_load_head)

old_load_tail = """            </div>
        </div>`;
    }).join('');
}"""
assert old_load_tail in src, 'B3 load() tail not found'
new_load_tail = """            </div>
        </div>`;
        }).join('');
    });
    grid.innerHTML = html;
}"""
src = src.replace(old_load_tail, new_load_tail)

# 卡片上的 statusBadge：区分「未开放扫码」
old_badge = """        } else {
            statusBadge = '<span class="badge bg-secondary" style="position:absolute;top:12px;right:12px;">待接入</span>';
        }"""
assert old_badge in src, 'B4 statusBadge not found'
new_badge = """        } else {
            statusBadge = '<span class="badge bg-secondary" style="position:absolute;top:12px;right:12px;">待接入</span>';
        }
        if (meta.scan === false) {
            statusBadge = '<span class="badge" style="position:absolute;top:12px;right:12px;background:#f4f4f5;color:#71717a;" title="该平台 PC 端登录页不提供二维码">无扫码入口</span>';
        }"""
src = src.replace(old_badge, new_badge)

# bind()：无扫码入口的平台直接说明，不再白等
old_bind = """async function bind(platform) {
    const meta = PLATFORM_META[platform];
    if (meta.status === 'pending') {"""
assert old_bind in src, 'B5 bind() not found'
new_bind = """async function bind(platform) {
    const meta = PLATFORM_META[platform];
    if (meta.scan === false) {
        alert('「' + meta.name + '」暂不支持扫码绑定。\\n\\n原因：该平台 PC 端登录页不提供二维码（多为仅 App 端登录、站点已关停或需商家后台授权），服务端浏览器打开后拿不到二维码。\\n\\n如需使用该平台，请在浏览器里手动登录后联系我们接入。');
        return;
    }
    if (meta.status === 'pending') {"""
src = src.replace(old_bind, new_bind)

w(BIND, src, EOL_BIND)

# ============ C. 分发页（复用已确认的预览文件的渲染逻辑） ============
PREV = '_preview_distribute_catalog.html'
DIST = 'mod-merchant/src/main/resources/templates/merchant/ai/distribute.html'
prev, _ = r(PREV)
dst, EOL_DIST = r(DIST)


def grab(text, start_pat, end_pat, label):
    a = text.index(start_pat)
    b = text.index(end_pat, a)
    print('  grab %-16s %d chars' % (label, b - a))
    return text[a:b]


list_block = grab(prev, 'var DS_PA_PLATFORMS = [', 'function dsPaItem(code)', 'PLATFORMS+CATS')
card_fn = grab(prev, 'function dsPaCard(item, live)', '/* ===== 扫码绑定', 'dsPaCard')
render_fn = grab(prev, 'function renderAccounts()', 'function dsPaCard(item, live)', 'renderAccounts')

m = re.search(r'^var DS_PA_PLATFORMS = \[.*?^\];', dst, re.S | re.M)
assert m, 'C1 DS_PA_PLATFORMS not found'
dst = dst[:m.start()] + list_block.rstrip().rstrip(',') + '\n' + dst[m.end():]

m = re.search(r'^function renderAccounts\(\) \{.*?^\}', dst, re.S | re.M)
assert m, 'C2 renderAccounts not found'
dst = dst[:m.start()] + render_fn.rstrip() + dst[m.end():]

m = re.search(r'^function dsPaCard\(item, live\) \{.*?^\}', dst, re.S | re.M)
assert m, 'C3 dsPaCard not found'
dst = dst[:m.start()] + card_fn.rstrip() + dst[m.end():]

w(DIST, dst, EOL_DIST)

print('\n生成完成：%d 个平台 / %d 类 / 可扫码 %d 个 / 无扫码入口 %d 个'
      % (len(PLATS), len(CATS), len(scan_ok), len(BLOCKED)))

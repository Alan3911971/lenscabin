# -*- coding: utf-8 -*-
"""把「平台账号绑定」页（/merchant/platform-accounts）的账号卡片与操作，
替换成 ai/distribute.html（分发页）里那一套。

用户原话：外面的平台绑定按替换成分发里面的。
差异根因：绑定页 `bound[a.platform] = a` 只保留同平台的最后一个账号（多账号被覆盖），
         且扫码弹窗只有 noVNC 远程桌面，**没有短信验证码填码入口**；
         分发页那套支持一个平台挂 N 个账号（各自重新扫码/解绑）+「＋新增账号」
         + 二维码图 + 短信填码窗口 + 远程桌面折叠兜底。

做法：整体复用分发页的账号模块代码（showToast / 图标 / helper / 清单 / 全部账号函数），
      只保留绑定页原有的 PLATFORM_META / PLATFORM_CATS 常量，删掉被取代的旧函数。
"""
import io, re

DIST = 'mod-merchant/src/main/resources/templates/merchant/ai/distribute.html'
BIND = 'mod-merchant/src/main/resources/templates/merchant/platform-accounts.html'

dist = io.open(DIST, encoding='utf-8', newline='').read().replace('\r\n', '\n').split('\n')


def seg(a, b, label):
    """取分发页第 a..b 行（1-based，含）"""
    s = '\n'.join(dist[a - 1:b])
    print('  抽取 %-22s %4d 行 %6d chars  [%s]' % (label, b - a + 1, len(s), dist[a - 1][:52].strip()))
    return s


show_toast = seg(155, 181, 'showToast')
img_base = seg(186, 186, 'DS_IMG_BASE')
icons = seg(266, 282, 'dsIconUrl/dsIcon')
helpers = seg(308, 314, 'dsEsc/dsShort/dsFmt')
def line_of(prefix, start=0):
    """找到以 prefix 开头的第一行行号（1-based）"""
    for i in range(start, len(dist)):
        if dist[i].startswith(prefix):
            return i + 1
    raise AssertionError('未找到: ' + prefix)


# 到 loadPublishTasks 的前一行为止（再往后是发布任务模块，不属于账号）
accounts = seg(325, line_of('function loadPublishTasks') - 1, '账号模块(清单+全部函数)')

# 移植到绑定页：容器 id 不同，其余原样
accounts = accounts.replace("getElementById('platGrid')", "getElementById('platformGrid')")

CSS_ADD = """
        /* ===== 2026-10-10：与分发页「账号卡片」统一（用户要求：外面的绑定页用分发页那套）=====
           绑定页原先一个平台只显示一个账号（同平台多账号被 bound[platform]=a 覆盖），
           现在换成分发页同款卡片：真实平台图标 + 账号列表（各自重新扫码/解绑）+ ＋新增账号。 */
        .platform-card { background: #fff; border: 1px solid #e4e4e7 !important; border-radius: 12px; padding: 16px !important; display: flex; flex-direction: column; align-items: stretch; gap: 10px; box-shadow: 0 1px 3px rgba(0,0,0,.05); }
        .platform-card .p-info { display: flex; align-items: center; gap: 12px; }
        .platform-card .p-icon { width: 56px; height: 56px; border-radius: 12px; display: flex; align-items: center; justify-content: center; font-size: 24px; font-weight: 600; flex: none; }
        .platform-card .p-icon.p-icon-img { padding: 0; }
        .platform-card .p-icon-img { background: #fff; border: 1px solid #f0f0f2; }
        .platform-card .p-icon-img img { width: 36px; height: 36px; object-fit: contain; display: block; }
        .platform-card .p-name { font-size: 14px; font-weight: 600; }
        .platform-card .p-desc { font-size: 12px; color: #71717a; margin-top: 2px; }
        .tag { display: inline-block; padding: 2px 10px; border-radius: 999px; font-size: 12px; line-height: 20px; }
        .tag-green { background: #f0fdf4; color: #16a34a; }
        .tag-red { background: #fef2f2; color: #dc2626; }
        .tag-orange { background: #fff7ed; color: #ea580c; }
        .link { color: #2563eb; cursor: pointer; }
        .link.danger { color: #dc2626; }
"""

src = io.open(BIND, encoding='utf-8', newline='').read().replace('\r\n', '\n')

# 1) 补 CSS
m = re.search(r'\n    </style>', src)
assert m, 'CSS 结束标记未找到'
src = src[:m.start()] + '\n' + CSS_ADD.rstrip() + src[m.start():]

# 2) 容器改成 grid（分发页卡片用 grid-column:1/-1 做分类头，必须是 grid 容器）
old_grid = '<div class="row g-3" id="platformGrid">'
assert old_grid in src, 'platformGrid 容器未找到'
src = src.replace(old_grid,
                  '<div class="row g-3" id="platformGrid" '
                  'style="display:grid;grid-template-columns:repeat(auto-fill,minmax(330px,1fr));gap:14px;">')

# 3) 删掉被取代的旧函数（load/bind/reScan/showScanModal/confirmBind/pollScan/unbind），保留 PLATFORM_META/CATS
m = re.search(r'\nasync function load\(\) \{', src)
assert m, 'load() 未找到'
tail_marker = '\nload();\n'
i = src.index(tail_marker, m.start())
src = src[:m.start()] + src[i + len(tail_marker):]

# 4) 追加移植过来的账号模块
inject = ('\n/* ==================================================================\n'
          '   2026-10-10 起：本页账号卡片与操作整体复用 ai/distribute.html 那套，\n'
          '   两页行为完全一致（多账号 / ＋新增账号 / 二维码 / 短信填码 / 远程桌面兜底）。\n'
          '   ================================================================== */\n'
          'var DS_DEMO = null;\n'
          + show_toast + '\n'
          + img_base + '\n'
          + icons + '\n'
          + helpers + '\n'
          + accounts + '\n\n'
          'loadAccounts();\n')

m = re.search(r'\n</script>', src)
assert m, 'script 结束未找到'
src = src[:m.start()] + inject + src[m.start():]

io.open(BIND, 'w', encoding='utf-8', newline='').write(src.replace('\n', '\r\n'))
print('  写入', BIND)
print('移植完成')

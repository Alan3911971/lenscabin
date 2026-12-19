# -*- coding: utf-8 -*-
"""大屏去假：无真实数据源的模块不再保留演示数字，改为明确的「—/暂无数据」。

覆盖两个活的大屏模板（结构同构）：
  merchant-board-fullscreen.html（全厂汇总）
  store-board-fullscreen.html   （门店，登录落地页）

只改数据展示与文案，不动 class / 栅格 / 字号 / 颜色。
"""
import shutil
import sys

FILES = [
    'mod-merchant/src/main/resources/templates/merchant/merchant-board-fullscreen.html',
    'mod-merchant/src/main/resources/templates/merchant/store-board-fullscreen.html',
]

RULES = [
    # 1) 排行列表无数据 → 明确暂无，不保留演示条目
    (
        "      el.title = '该模块暂无真实数据来源，当前显示的是原版演示数据';\n      return;",
        "      el.title = '该模块暂无真实数据来源';\n"
        "      el.innerHTML = '<li class=\"rank-empty\">暂无数据（无业务记录）</li>';\n"
        "      return;",
    ),
    # 2) 表格无数据 → 空表 + 一行说明
    (
        "      el.title = '该表暂无真实数据来源，当前显示的是原版演示数据';\n      return 'empty';",
        "      el.title = '该表暂无真实数据来源';\n"
        "      el.innerHTML = '<tr><td colspan=\"' + n + '\" style=\"text-align:center;"
        "color:var(--text-dim);padding:14px 0;\">暂无数据（无业务记录）</td></tr>';\n"
        "      return 'empty';",
    ),
    # 3) KPI 卡无真实值 → 数值打「—」，副标题说明
    (
        "        card.title = '该指标暂无真实数据来源，当前显示的是原版演示数据';\n        return;",
        "        card.title = '该指标暂无真实数据来源';\n"
        "        if (val) val.textContent = '\u2014';\n"
        "        if (sub) sub.textContent = '\u6682\u65e0\u6570\u636e\u6765\u6e90';\n"
        "        return;",
    ),
    # 4) 图表替换失败/为空 → 清空演示曲线，画「暂无数据来源」
    (
        "          if (ce) ce.title = '该图暂无真实数据来源，当前显示的是原版演示数据';",
        "          if (ce) {\n"
        "            ce.title = '该图暂无真实数据来源';\n"
        "            try {\n"
        "              var i2 = (typeof echarts !== 'undefined') ? echarts.getInstanceByDom(ce) : null;\n"
        "              if (i2) { i2.clear(); i2.setOption({ title: { text: '\u6682\u65e0\u6570\u636e\u6765\u6e90',"
        " left: 'center', top: 'middle', textStyle: { fontSize: 12, color: '#8a94a6', fontWeight: 'normal' } } }, true); }\n"
        "            } catch (e2) {}\n"
        "            maskChart(id);\n"
        "          }",
    ),
    # 5) 后端完全没有该图数据 → 同上
    (
        "        el.title = '该图暂无真实数据来源，当前显示的是原版演示数据';",
        "        el.title = '该图暂无真实数据来源';\n"
        "        try {\n"
        "          var i3 = (typeof echarts !== 'undefined') ? echarts.getInstanceByDom(el) : null;\n"
        "          if (i3) { i3.clear(); i3.setOption({ title: { text: '\u6682\u65e0\u6570\u636e\u6765\u6e90',"
        " left: 'center', top: 'middle', textStyle: { fontSize: 12, color: '#8a94a6', fontWeight: 'normal' } } }, true); }\n"
        "        } catch (e3) {}\n"
        "        maskChart(el.id);",
    ),
    # 6) 角标文案：不再说「部分为示例」，说清有多少项暂无数据源
    (
        "      f.textContent = '真实数据（部分为示例）';\n"
        "      f.title = '本页 ' + FB + ' 个模块暂无真实数据来源，沿用原版演示数据；其余均为后端实时数据';",
        "      f.textContent = '真实数据 \u00b7 ' + FB + ' 项暂无数据源';\n"
        "      f.title = '本页 ' + FB + ' 个模块暂无真实数据来源，已显示为「\u2014 / 暂无数据」；其余均为后端实时数据';",
    ),
    # 7) 强制真实模式，不再读 localStorage 的演示开关
    (
        "  var mode = 'real';\n  try { mode = localStorage.getItem(KEY) || 'real'; } catch (e) {}",
        "  var mode = 'real';   /* 2026-11-02：移除演示模式，本页只展示真实数据 */",
    ),
    # 8) 删「切到演示数据」按钮
    ("  <button id=\"boardModeBtn\">\u5207\u5230\u6f14\u793a\u6570\u636e</button>\n", ""),
    # 9) 删演示水印
    ("<div id=\"boardDemoWatermark\"><span>\u6f14\u793a\u6570\u636e</span></div>\n", ""),
    # 10) 删页头「示例数据」徽标（角标已如实说明）
    ("<span class=\"demo-badge\">\u793a\u4f8b\u6570\u636e</span>", ""),
    # 11) 遮罩文案统一
    ("    m.textContent = '\u6682\u65e0\u8bb0\u5f55\uff08\u5f53\u524d 0 \u6761\uff09';",
     "    m.textContent = '\u6682\u65e0\u6570\u636e';"),
]

ok = True
for p in FILES:
    s = open(p, 'rb').read().decode('utf-8')
    name = p.split('/')[-1]
    shutil.copy(p, 'D:/devtools/_tmp/board_' + name + '.pre.bak')
    applied = 0
    for i, (old, new) in enumerate(RULES, 1):
        c = s.count(old)
        if c == 0:
            print('  [MISS] %s rule#%d' % (name, i))
            ok = False
            continue
        s = s.replace(old, new)
        applied += 1
    open(p, 'wb').write(s.encode('utf-8'))
    print('%-32s applied=%d/%d  utf8=OK' % (name, applied, len(RULES)))

if not ok:
    print('\n有规则未命中，请检查（文件已按命中部分写入）')
    sys.exit(1)
print('\nALL RULES APPLIED')

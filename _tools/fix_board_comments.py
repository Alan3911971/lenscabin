# -*- coding: utf-8 -*-
"""大屏第三步：更新过时注释与残留死代码，使说明与实现一致。"""
FILES = [
    'mod-merchant/src/main/resources/templates/merchant/merchant-board-fullscreen.html',
    'mod-merchant/src/main/resources/templates/merchant/store-board-fullscreen.html',
]

HEAD_OLD_START = '     演示 / 真实 数据切换层'
HEAD_NEW = """     真实数据层（2026-10-11 新增；2026-11-02 移除演示开并与演示回落）
     真实模式 = 后端 /merchant/api/board/stats 实时取数
     维度 = 单门店大屏(/merchant/stores/{id}/fullscreen)自动只取该门店；商家大屏取全厂汇总
     无真实数据来源的模块 = 明确显示「\u2014 / 暂无数据」，绝不保留演示数字
        · 右下角角标如实显示「真实数据 \u00b7 N 项暂无数据源」，保证知情
     取数失败 = 角标红字告警 + 图表清空 + KPI 保持「\u2014」，不回落到演示数字
"""

RULES = [
    # 文件头注释块：从「演示 / 真实 数据切换层」到「取数失败 = ...」整段替换
    (
        """     演示 / 真实 数据切换层（2026-10-11 新增，原版 DOM 与脚本未改动）
     演示模式 = 原版渲染结果（写死的示例数据，仅用于给客户演示）
     真实模式 = 后端 /merchant/api/board/stats 实时取数
     维度 = 单门店大屏(/merchant/stores/{id}/fullscreen)自动只取该门店；商家大屏取全厂汇总
     无真实数据来源的模块 = 原样保留原版演示数据（用户定版 2026-10-11）
        · 并在切换按钮角标显示回落数量「真实数据 · N 项为示例」，保证知情、不误判
     取数失败 = 角标红字告警 + 打开演示水印（防止把演示数据误当真数据）""",
        """     真实数据层（2026-10-11 新增；2026-11-02 移除演示开关与演示回落）
     真实模式 = 后端 /merchant/api/board/stats 实时取数
     维度 = 单门店大屏(/merchant/stores/{id}/fullscreen)自动只取该门店；商家大屏取全厂汇总
     无真实数据来源的模块 = 明确显示「\u2014 / 暂无数据」，绝不保留演示数字
        · 右下角角标如实显示「真实数据 \u00b7 N 项暂无数据源」，保证知情
     取数失败 = 角标红字告警 + 图表清空 + KPI 保持「\u2014」，不回落到演示数字""",
    ),
    # 各处内联注释
    ("      /* 用户定版：没有真实数据来源 → 原样保留原版演示数据（不清空、不遮罩） */",
     "      /* 没有真实数据来源 → 明确显示暂无，不保留演示条目 */"),
    ("      /* 用户定版：没有真实数据来源 → 原样保留原版演示数据行（不清空、不遮罩） */",
     "      /* 没有真实数据来源 → 空表 + 一行说明，不保留演示行 */"),
    ("    /* KPI 卡：有真实值的填真值；没有真实值的保留原版演示数据（用户定版） */",
     "    /* KPI 卡：有真实值的填真值；没有真值的保持「\u2014 / 暂无数据来源」 */"),
    ("          /* 无真实数据 / 替换失败 → 保留原版演示图形（用户定版），只记数 */",
     "          /* 无真实数据 / 替换失败 → 清空图形并显示暂无，只记数 */"),
    ("    /* 页面上存在、但后端确实没有数据来源的图表 → 原样保留原版演示数据（用户定版） */",
     "    /* 页面上存在、但后端确实没有数据来源的图表 → 清空并显示暂无 */"),
    # syncUI 死代码（按钮已删、mode 恒 real）
    ("""  function syncUI() {
    var btn = document.getElementById('boardModeBtn');
    if (btn) btn.textContent = (mode === 'real') ? '\u5207\u5230\u6f14\u793a\u6570\u636e' : '\u5207\u56de\u771f\u5b9e\u6570\u636e';
    if (mode === 'demo') { setFlag('demo', '\u6f14\u793a\u6570\u636e\uff08\u975e\u771f\u5b9e\uff09'); setWatermark(true); }
    else { flagReal(); setWatermark(false); }
  }""",
     """  function syncUI() {
    /* 2026-11-02：演示模式已移除，本页只有真实数据一种状态 */
    flagReal();
  }"""),
]

for p in FILES:
    s = open(p, 'rb').read().decode('utf-8')
    name = p.split('/')[-1]
    n = 0
    for old, new in RULES:
        c = s.count(old)
        if c == 0:
            print('  [skip] %s: %s...' % (name, old.strip()[:30].replace('\n', ' ')))
            continue
        s = s.replace(old, new)
        n += c
    open(p, 'wb').write(s.encode('utf-8'))
    print('%-32s replaced=%d' % (name, n))

print()
for p in FILES:
    s = open(p, 'rb').read().decode('utf-8')
    print('%-32s 演示数据=%d  boardModeBtn=%d' % (p.split('/')[-1], s.count('演示数据'), s.count('boardModeBtn')))

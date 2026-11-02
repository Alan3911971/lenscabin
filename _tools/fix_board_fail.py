# -*- coding: utf-8 -*-
"""大屏第二步：接口失败时不再回落到演示数字，改为清空 + 明示失败；并更新过时注释。"""
FILES = [
    'mod-merchant/src/main/resources/templates/merchant/merchant-board-fullscreen.html',
    'mod-merchant/src/main/resources/templates/merchant/store-board-fullscreen.html',
]

FAIL_FN = """  function failAll(msg) {
    /* 2026-11-02：接口失败时不再回落演示数字，KPI 保持「—」、图表清空并明示失败 */
    setFlag('demo', msg);
    Array.prototype.forEach.call(document.querySelectorAll('[id^="chart"]'), function (el) {
      try {
        var ins = (typeof echarts !== 'undefined') ? echarts.getInstanceByDom(el) : null;
        if (ins) {
          ins.clear();
          ins.setOption({ title: { text: '\u6570\u636e\u52a0\u8f7d\u5931\u8d25', left: 'center', top: 'middle',
            textStyle: { fontSize: 12, color: '#8a94a6', fontWeight: 'normal' } } }, true);
        }
      } catch (e) {}
      maskChart(el.id);
    });
    Array.prototype.forEach.call(document.querySelectorAll('.kpi-sub'), function (s) {
      s.textContent = '\u6570\u636e\u52a0\u8f7d\u5931\u8d25';
    });
  }
  function flash("""

RULES = [
    # 注入 failAll（挂在 flash 之前）
    ("  function flash(", FAIL_FN),
    # 两处失败分支
    ("          setFlag('demo', '\u771f\u5b9e\u6570\u636e\u52a0\u8f7d\u5931\u8d25\uff08\u5f53\u524d\u663e\u793a\u6f14\u793a\u6570\u636e\uff09');\n          setWatermark(true);",
     "          failAll('\u771f\u5b9e\u6570\u636e\u52a0\u8f7d\u5931\u8d25\uff08\u65e0\u6cd5\u8bfb\u53d6\u63a5\u53e3\uff09');"),
    ("        setFlag('demo', '\u771f\u5b9e\u6570\u636e\u52a0\u8f7d\u5931\u8d25\uff08\u5f53\u524d\u663e\u793a\u6f14\u793a\u6570\u636e\uff09');\n        setWatermark(true);",
     "        failAll('\u771f\u5b9e\u6570\u636e\u52a0\u8f7d\u5931\u8d25\uff08\u65e0\u6cd5\u8bfb\u53d6\u63a5\u53e3\uff09');"),
    # 过时注释
    ("\u300c\u6ca1\u6709\u771f\u5b9e\u6570\u636e\u6765\u6e90\u300d\u7684\u6a21\u5757\u6570\u91cf\uff08\u8fd9\u4e9b\u6a21\u5757\u6cbf\u7528\u539f\u7248\u6f14\u793a\u6570\u636e\uff09",
     "\u300c\u6ca1\u6709\u771f\u5b9e\u6570\u636e\u6765\u6e90\u300d\u7684\u6a21\u5757\u6570\u91cf\uff08\u8fd9\u4e9b\u6a21\u5757\u663e\u793a\u4e3a\u300c\u2014 / \u6682\u65e0\u6570\u636e\u300d\uff09"),
    ("\u8fd9\u4e9b\u56fe\u6cbf\u7528\u539f\u7248\u6f14\u793a\u6570\u636e\uff08\u7528\u6237\u5b9a\u7248\uff09\uff0c\u660e\u793a\u8ba1\u6570",
     "\u8fd9\u4e9b\u56fe\u6309\u65e0\u6570\u636e\u5904\u7406\uff08\u6e05\u7a7a\u5e76\u663e\u793a\u6682\u65e0\uff09\uff0c\u660e\u793a\u8ba1\u6570"),
]

for p in FILES:
    s = open(p, 'rb').read().decode('utf-8')
    name = p.split('/')[-1]
    rep = 0
    for old, new in RULES:
        c = s.count(old)
        if c == 0:
            print('  [skip] %s：%s...' % (name, old[:28].replace('\n', ' ')))
            continue
        s = s.replace(old, new)
        rep += c
    open(p, 'wb').write(s.encode('utf-8'))
    print('%-32s replacements=%d' % (name, rep))

for p in FILES:
    s = open(p, 'rb').read().decode('utf-8')
    print('%-32s failAll=%d  演示数据残留=%d  原版演示=%d'
          % (p.split('/')[-1], s.count('failAll('), s.count('演示数据'), s.count('原版演示')))

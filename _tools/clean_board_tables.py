# -*- coding: utf-8 -*-
"""大屏第五步：静态表格行清空为「正在加载」，并在 failAll 里清表。

之前只清了 KPI/图表，7 张表的静态假行在「接口失败」时不会被清掉。
"""
import re

FILES = [
    'mod-merchant/src/main/resources/templates/merchant/merchant-board-fullscreen.html',
    'mod-merchant/src/main/resources/templates/merchant/store-board-fullscreen.html',
]

RE_TBODY = re.compile(r'(<tbody id="([a-zA-Z]+)">)(.*?)(</tbody>)', re.S)

# failAll 里追加清表逻辑
FAIL_OLD = """    Array.prototype.forEach.call(document.querySelectorAll('.kpi-sub'), function (s) {
      s.textContent = '\u6570\u636e\u52a0\u8f7d\u5931\u8d25';
    });"""
FAIL_NEW = """    Array.prototype.forEach.call(document.querySelectorAll('.kpi-sub'), function (s) {
      s.textContent = '\u6570\u636e\u52a0\u8f7d\u5931\u8d25';
    });
    Array.prototype.forEach.call(document.querySelectorAll('tbody[id]'), function (tb) {
      var tbl = tb.closest('table');
      var n = tbl ? tbl.querySelectorAll('thead th').length || 1 : 1;
      tb.innerHTML = '<tr><td colspan="' + n + '" style="text-align:center;padding:14px 0;'
        + 'color:var(--text-dim);">\u6570\u636e\u52a0\u8f7d\u5931\u8d25</td></tr>';
    });"""

for p in FILES:
    s = open(p, 'rb').read().decode('utf-8')
    name = p.split('/')[-1]

    # 1) 清静态 tbody
    def repl(m):
        tid = m.group(2)
        # 找该表 thead 的 th 数
        before = s[:m.start()]
        last_tbl = before.rfind('<table')
        seg = s[last_tbl:m.start()] if last_tbl >= 0 else ''
        n = len(re.findall(r'<th[\s>]', seg)) or 6
        return (m.group(1)
                + '<tr><td colspan="%d" style="text-align:center;padding:14px 0;color:var(--text-dim);">'
                  '\u6b63\u5728\u52a0\u8f7d\u771f\u5b9e\u6570\u636e\u2026</td></tr>' % n
                + m.group(4))

    s2, cnt = RE_TBODY.subn(repl, s)
    if cnt != 7:
        print('  [warn] %s tbody replaced=%d（预期 7）' % (name, cnt))

    # 2) failAll 清表
    if FAIL_OLD in s2:
        s2 = s2.replace(FAIL_OLD, FAIL_NEW, 1)
        fail_ok = True
    else:
        fail_ok = False

    open(p, 'wb').write(s2.encode('utf-8'))
    print('%-32s tbody=%d  failAll清表=%s' % (name, cnt, fail_ok))

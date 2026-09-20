# -*- coding: utf-8 -*-
import io

def patch(path, anchor, button):
    with io.open(path, encoding='utf-8') as f:
        t = f.read()
    assert t.count(anchor) == 1, (path, t.count(anchor))
    t = t.replace(anchor, button + anchor)
    with io.open(path, 'w', encoding='utf-8') as f:
        f.write(t)
    print('patched', path)

patch(
    r'mod-merchant/src/main/resources/templates/merchant/marketing/flash-sales.html',
    '<a th:href="@{/merchant/marketing/flash-sales}" class="btn btn-outline-secondary btn-sm me-2">重置</a>',
    '<a th:href="@{/merchant/marketing/flash-sales/export(seckillType=${seckillType},channel=${channel},status=${status},keyword=${keyword})}" class="btn btn-outline-success btn-sm me-2"><i class="fas fa-file-csv me-1"></i>导出CSV</a>\n            '
)
patch(
    r'mod-merchant/src/main/resources/templates/merchant/marketing/group-buys.html',
    '<a th:href="@{/merchant/marketing/group-buys}" class="btn btn-outline-secondary btn-sm me-2">重置</a>',
    '<a th:href="@{/merchant/marketing/group-buys/export(groupType=${groupType},channel=${channel},status=${status},keyword=${keyword})}" class="btn btn-outline-success btn-sm me-2"><i class="fas fa-file-csv me-1"></i>导出CSV</a>\n            '
)
patch(
    r'mod-merchant/src/main/resources/templates/merchant/marketing/coupons.html',
    '<a th:href="@{/merchant/marketing/coupons}" class="btn btn-outline-secondary btn-sm me-2">重置</a>',
    '<a th:href="@{/merchant/marketing/coupons/export(type=${type},channel=${channel},status=${status},keyword=${keyword})}" class="btn btn-outline-success btn-sm me-2"><i class="fas fa-file-csv me-1"></i>导出CSV</a>\n            '
)
print('ALL DONE')

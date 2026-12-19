# -*- coding: utf-8 -*-
p = r'mod-merchant/src/main/resources/templates/merchant/layout.html'
with open(p, encoding='utf-8') as f:
    t = f.read()
old = '<div class="menu-sub">\n                        <a class="nav-link" th:href="@{/merchant/marketing/coupons}">'
new = ('<div class="menu-sub">\n'
       '                        <a class="nav-link" th:href="@{/merchant/marketing}"><i class="fas fa-chart-pie me-2"></i><span>营销概览</span></a>\n'
       '                        <a class="nav-link" th:href="@{/merchant/marketing/coupons}">')
n = t.count(old)
print('occurrences:', n)
if n >= 1:
    t = t.replace(old, new)
    with open(p, 'w', encoding='utf-8') as f:
        f.write(t)
    print('sidebar updated')

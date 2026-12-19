# -*- coding: utf-8 -*-
import io, re
files = ['guide-orders.html', 'products.html', 'inventory-overview.html', 'comments.html']
base = r'D:\workspace-java\lenscabin-platform\mod-merchant\src\main\resources\templates\merchant'
for f in files:
    s = io.open(base + '\\' + f, encoding='utf-8').read()
    bad = s.count('{{') + s.count('}}')
    # JS 函数存在性
    checks = {
        'guide-orders.html': ['aiAssistSend', 'aiAssistFill', 'ORDER_ASSIST'],
        'products.html': ['aibSend', 'PRODUCT_IMPORT'],
        'inventory-overview.html': ['aibSend', 'WAREHOUSE'],
        'comments.html': ['aibSend', 'CUSTOMER_SERVICE'],
    }
    ok = all(c in s for c in checks[f])
    print(f, '| bad_braces:', bad, '| checks_ok:', ok)

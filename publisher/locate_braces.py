# -*- coding: utf-8 -*-
import io
for f in ['guide-orders.html', 'products.html', 'inventory-overview.html', 'comments.html']:
    base = r'D:\workspace-java\lenscabin-platform\mod-merchant\src\main\resources\templates\merchant'
    s = io.open(base + '\\' + f, encoding='utf-8').read()
    for pat in ['{{', '}}']:
        i = s.find(pat)
        if i >= 0:
            print(f, '|', pat, 'at', i, ':', repr(s[max(0,i-120):i+120]))

# -*- coding: utf-8 -*-
import io, re
s = io.open(r'D:\workspace-java\lenscabin-platform\mod-merchant\src\main\resources\templates\merchant\guide-orders.html', encoding='utf-8').read()
seen = []
for m in re.finditer(r'name="([a-zA-Z0-9_]+)"', s):
    if m.group(1) not in seen:
        seen.append(m.group(1))
print('\n'.join(seen))

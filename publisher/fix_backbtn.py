# -*- coding: utf-8 -*-
import io
for p in [r'D:\workspace-java\lenscabin-platform\mod-ai-agent\src\main\resources\templates\merchant\ai\workbench.html',
          r'D:\workspace-java\lenscabin-platform\mod-merchant\src\main\resources\templates\merchant\ai\workbench.html']:
    s = io.open(p, encoding='utf-8').read()
    old = '@{/merchant/stores/{id}/board(id=${session.storeId})}'
    new = '@{/merchant/board/fullscreen}'
    if old in s:
        s = s.replace(old, new)
        io.open(p, 'w', encoding='utf-8', newline='').write(s)
        print('FIXED', p)
    else:
        print('NOT_FOUND_IN', p)

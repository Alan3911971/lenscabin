# -*- coding: utf-8 -*-
import io, re
s = io.open(r'D:\workspace-java\lenscabin-platform\mod-merchant\src\main\resources\templates\merchant\layout.html', encoding='utf-8').read()
for m in re.finditer(r'<a class="nav-link[^"]*"[^>]*>(.*?)</a>|<button type="button" class="menu-toggle">(.*?)</button>', s, re.S):
    t = (m.group(1) or m.group(2) or '')
    t = re.sub(r'<[^>]+>', '', t).strip()
    href = re.search(r'th:href="@\{([^}]+)\}"', m.group(0))
    print(repr(t[:40]), '->', href.group(1) if href else '')

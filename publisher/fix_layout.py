# -*- coding: utf-8 -*-
import io, re
p = r'D:\workspace-java\lenscabin-platform\mod-merchant\src\main\resources\templates\merchant\layout.html'
s = io.open(p, encoding='utf-8').read()
# 删除"控制数据大屏"整个 menu-group（含前后空白）
pat = re.compile(
    r'<div class="menu-group">\s*<a class="nav-link" th:href="@\{/merchant/stores/\{id\}/board\(id=\$\{session\.storeId\}\)\}"><i class="fas fa-tachometer-alt me-2"></i><span>控制数据大屏</span></a>\s*</div>',
    re.S)
s2, n = pat.subn('', s)
io.open(p, 'w', encoding='utf-8', newline='').write(s2)
print('REPLACED:', n)

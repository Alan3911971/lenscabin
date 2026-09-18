# -*- coding: utf-8 -*-
"""批量重命名：马维斯 → 数字员工中心（仅用户可见 UI，不碰数据库表名/agent_type）"""
import io, os

BASE = r'D:\workspace-java\lenscabin-platform'
# (相对路径, 替换对列表)
TARGETS = [
    # mod-admin SaaS 后台
    (r'mod-admin\src\main\resources\templates\admin\layout.html',
     [('马维斯虚拟办公室', '数字员工中心')]),
    (r'mod-admin\src\main\java\com\lenscabin\admin\controller\MavisOfficeController.java',
     [('马维斯办公室', '数字员工中心')]),
    (r'mod-admin\src\main\resources\templates\admin\store\mavis-office.html',
     [('马维斯助手', '数字员工助手'), ('马维斯办公室', '数字员工中心')]),
    (r'mod-admin\src\main\resources\templates\admin\store\mavis-agent.html',
     [('返回马维斯办公室', '返回数字员工中心')]),
    (r'mod-admin\src\main\resources\templates\admin\store\mavis\dashboard.html',
     [('虚拟办公室', '数字员工中心')]),
    (r'mod-admin\src\main\resources\templates\admin\quota-consumption.html',
     [('马维斯办公', '数字员工办公')]),
    (r'mod-admin\src\main\resources\templates\admin\store\agent-tasks.html',
     [('马维斯助手', '数字员工助手'), ('>马维斯<', '>数字员工<')]),
    # mod-saas-core 权限名
    (r'mod-saas-core\src\main\java\com\lenscabin\saas\service\StorePermissionService.java',
     [('"mavis", "马维斯AI"', '"mavis", "数字员工AI"')]),
    # mod-merchant 商家后台
    (r'mod-merchant\src\main\resources\templates\merchant\agent-workbench.html',
     [('马维斯虚拟导购', '数字员工助手')]),
    (r'mod-merchant\src\main\resources\templates\merchant\merchant-board-fullscreen.html',
     [('马维斯虚拟办公室', '数字员工中心'), ('马维斯Agent', '数字员工')]),
    (r'mod-merchant\src\main\resources\templates\merchant\store-board-fullscreen.html',
     [('马维斯虚拟办公室', '数字员工中心'), ('马维斯Agent', '数字员工')]),
    (r'mod-merchant\src\main\resources\templates\merchant\store-board-preview.html',
     [('马维斯Agent', '数字员工')]),
    (r'mod-merchant\src\main\resources\templates\merchant\dashboard.html',
     [('马维斯Agent', '数字员工')]),
    (r'mod-merchant\src\main\resources\templates\merchant\store-board.html',
     [('马维斯Agent', '数字员工'), ('马维斯虚拟办公室', '数字员工中心')]),
]

total = 0
for rel, pairs in TARGETS:
    p = os.path.join(BASE, rel)
    if not os.path.exists(p):
        print(f'[SKIP] {rel}')
        continue
    s = io.open(p, encoding='utf-8').read()
    orig = s
    for a, b in pairs:
        s = s.replace(a, b)
    if s != orig:
        io.open(p, 'w', encoding='utf-8', newline='').write(s)
        n = sum(orig.count(a) for a, _ in pairs)
        total += n
        print(f'[OK] {rel} ({n}处)')
    else:
        print(f'[-] {rel} 无变化')
print('TOTAL:', total)

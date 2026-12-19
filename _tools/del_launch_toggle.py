# -*- coding: utf-8 -*-
"""删除 launch.html 尾部的 AI_CENTER_TOGGLE 演示模式开关区块。

该区块会往页面注入 "切换到演示数据" 按钮 + localStorage 分支，
是四页去演示数据时漏掉的一处。纯删除，不新增。
"""
p = 'mod-merchant/src/main/resources/templates/merchant/ai/launch.html'
s = open(p, 'rb').read().decode('utf-8')

START = '<!-- AI_CENTER_TOGGLE_START -->'
END = '<!-- AI_CENTER_TOGGLE_END -->'
i = s.index(START)
j = s.index(END, i) + len(END)
block = s[i:j]
print('block chars =', len(block))
print('block lines =', block.count('\n') + 1)
print('has aiModeBtn =', 'aiModeBtn' in block)

s = s[:i] + s[j:]
open(p, 'wb').write(s.encode('utf-8'))

chk = open(p, 'rb').read().decode('utf-8')
for kw in ('aiModeBtn', 'aiModeFlag', 'aiDemoWatermark', 'AI_CENTER_TOGGLE', 'lenscabinAiMode'):
    print('%-22s remaining=%d' % (kw, chk.count(kw)))
print('total chars =', len(chk))

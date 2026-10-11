# -*- coding: utf-8 -*-
"""服务器端：从当前生产 jar 内模板剥离「切换层」，输出基座文件 + md5，用于确认能否安全替换。"""
import hashlib
import zipfile

JAR = '/opt/lenscabin/mod-merchant.jar'
TPL = 'BOOT-INF/classes/templates/merchant/merchant-board-fullscreen.html'
OUT = '/tmp/_prod_board_base.html'

t = zipfile.ZipFile(JAR).read(TPL).decode('utf-8')
print('jar 内模板字符数 =', len(t))
S = '<!-- BOARD_TOGGLE_START -->'
E = '<!-- BOARD_TOGGLE_END -->'
if S in t and E in t:
    t = t[:t.index(S)] + t[t.index(E) + len(E):]
    print('已剥离带哨兵的切换层')
else:
    i = t.find('演示 / 真实 数据切换层')
    if i < 0:
        print('未见切换层，模板未被我改过')
    else:
        a = t.rfind('<!--', 0, i)
        b = t.index('</script>', i) + len('</script>')
        t = t[:a] + t[b:]
        print('已剥离旧版（无哨兵）切换层: %d..%d' % (a, b))

# 收尾：把剥离处可能残留的空行规整回原样（仅去掉紧随其后的单个换行）
data = t.encode('utf-8')
open(OUT, 'wb').write(data)
print('基座字节数 =', len(data))
print('基座 md5 =', hashlib.md5(data).hexdigest())

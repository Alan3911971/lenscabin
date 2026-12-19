# -*- coding: utf-8 -*-
"""jar 热补丁（第二批）：只换 3 个模板
  templates/merchant/ai/automation.html（与脚本块同步后的版本）
  templates/merchant/ai/launch.html   （首次注入演示页标注）
  templates/merchant/ai/monitor.html  （首次注入演示页标注）
"""
import os
import sys
import zipfile

sys.stdout.reconfigure(encoding='utf-8')

SRC = '/opt/lenscabin/mod-merchant.jar'
DST = '/opt/lenscabin/mod-merchant.tpl2.jar'
TMP = '/tmp'
P = 'BOOT-INF/classes/templates/merchant/ai/'

REPLACE = {
    P + 'automation.html': TMP + '/_tpl_automation.html',
    P + 'launch.html': TMP + '/_tpl_launch.html',
    P + 'monitor.html': TMP + '/_tpl_monitor.html',
}

START = '<!-- AI_CENTER_TOGGLE_START -->'
END = '<!-- AI_CENTER_TOGGLE_END -->'


def strip_block(s):
    i, j = s.find(START), s.find(END)
    return s if i < 0 or j < 0 else (s[:i] + s[j + len(END):])


def norm(s):
    return '\n'.join(x.strip() for x in s.splitlines() if x.strip())


for n, p in REPLACE.items():
    assert os.path.exists(p), '缺材料: ' + p

zin = zipfile.ZipFile(SRC, 'r')
old_names = zin.namelist()

# 基座校验
for n, p in REPLACE.items():
    old = zin.read(n).decode('utf-8', 'ignore')
    new = open(p, encoding='utf-8').read()
    if START in old:
        a, b = norm(strip_block(old)), norm(strip_block(new))
        assert a == b, '骨架被改动，中止: ' + n
        print('基座一致（已有注入层，剥离后骨架相同）:', n.split('/')[-1])
    else:
        assert START in new, '新版没有注入层: ' + n
        print('首次注入（jar 内无注入层）:', n.split('/')[-1])

n_rep = 0
if os.path.exists(DST):
    os.remove(DST)
zout = zipfile.ZipFile(DST, 'w', allowZip64=True)
for item in zin.infolist():
    data = zin.read(item.filename)
    if item.filename in REPLACE:
        data = open(REPLACE[item.filename], 'rb').read()
        n_rep += 1
    zi = zipfile.ZipInfo(item.filename, date_time=item.date_time)
    zi.compress_type = item.compress_type
    zi.external_attr = item.external_attr
    zi.internal_attr = item.internal_attr
    zi.create_system = item.create_system
    zout.writestr(zi, data)
zout.close()
zin.close()

z = zipfile.ZipFile(DST, 'r')
print('条目数 %d -> %d（替换 %d）' % (len(old_names), len(z.namelist()), n_rep))
print('丢失条目 =', len(set(old_names) - set(z.namelist())))
print('testzip =', z.testzip())
for n in REPLACE:
    t = z.read(n).decode('utf-8', 'ignore')
    print('  %-16s 含注入层=%s 含 aiModeFlag=%s' % (n.split('/')[-1], START in t, 'aiModeFlag' in t))
a = z.read(P + 'automation.html').decode('utf-8', 'ignore')
print('  automation 含 renderSched =', 'renderSched' in a, '| aiTaskRun =', a.count('aiTaskRun'))
z.close()
print('PATCH_DONE')

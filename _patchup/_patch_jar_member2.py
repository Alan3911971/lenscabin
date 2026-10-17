# -*- coding: utf-8 -*-
"""jar 热补丁（第二次部署）：只替换 member.html 模板，修 Thymeleaf 裸 [[ 吞噬脚本。
class 上一轮已打过且未变，本次不动（最小改动原则）。
"""
import os
import sys
import zipfile

sys.stdout.reconfigure(encoding='utf-8')

SRC = '/opt/lenscabin/mod-merchant.jar'
DST = '/opt/lenscabin/mod-merchant.member2.jar'
TMP = '/tmp/patchup2'
TPL = 'BOOT-INF/classes/templates/merchant/ai/member.html'

REPLACE = {TPL: TMP + '/_mem_new.html'}

START = '<!-- AI_CENTER_TOGGLE_START -->'
END = '<!-- AI_CENTER_TOGGLE_END -->'


def strip_block(s):
    i, j = s.find(START), s.find(END)
    if i < 0 or j < 0:
        return s
    return s[:i] + s[j + len(END):]


def norm(s):
    return '\n'.join(x.strip() for x in s.splitlines() if x.strip())


for name, path in REPLACE.items():
    assert os.path.exists(path), '缺少补丁材料: ' + path

zin = zipfile.ZipFile(SRC, 'r')
old_names = zin.namelist()

old_tpl = zin.read(TPL).decode('utf-8', 'ignore')
new_tpl = open(REPLACE[TPL], encoding='utf-8').read()
print('jar 内模板字符 =', len(old_tpl), '| 新版字符 =', len(new_tpl))
print('jar 内旧版是否含裸双左中括号 =', '[[' in old_tpl)
print('新版是否含裸双左中括号 =', '[[' in new_tpl)

if '[[' in new_tpl:
    print('!! 新版仍含 [[ ，中止（Thymeleaf 会吞脚本）')
    zin.close()
    sys.exit(2)

a, b = norm(strip_block(old_tpl)), norm(strip_block(new_tpl))
if a != b:
    k = 0
    while k < min(len(a), len(b)) and a[k] == b[k]:
        k += 1
    print('!! 基座骨架不一致，中止！差异位置 %d' % k)
    print('   jar内:', repr(a[k:k + 150]))
    print('   新版 :', repr(b[k:k + 150]))
    zin.close()
    sys.exit(2)
print('基座校验通过（剥离注入层的原版骨架一致）')

done = 0
if os.path.exists(DST):
    os.remove(DST)
zout = zipfile.ZipFile(DST, 'w', allowZip64=True)
for item in zin.infolist():
    data = zin.read(item.filename)
    if item.filename in REPLACE:
        data = open(REPLACE[item.filename], 'rb').read()
        done += 1
    zi = zipfile.ZipInfo(item.filename, date_time=item.date_time)
    zi.compress_type = item.compress_type
    zi.external_attr = item.external_attr
    zi.internal_attr = item.internal_attr
    zi.create_system = item.create_system
    zout.writestr(zi, data)
zout.close()
zin.close()

z = zipfile.ZipFile(DST, 'r')
new_names = z.namelist()
print('条目数 %d -> %d（替换 %d）' % (len(old_names), len(new_names), done))
lost = set(old_names) - set(new_names)
print('丢失条目 =', len(lost), list(lost)[:5])
print('testzip =', z.testzip())
t = z.read(TPL).decode('utf-8', 'ignore')
print('模板含 map.push =', 'map.push' in t, '| 含 renderMembers =', 'renderMembers' in t)
print('模板含「名成员」计数修正 =', '名成员' in t)
z.close()
print('PATCH2_DONE')

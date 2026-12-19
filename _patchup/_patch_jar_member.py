# -*- coding: utf-8 -*-
"""jar 热补丁：成员管理页接真实数据（规矩 47：不整包替换，避免带上别人未提交的改动）。

只替换两个条目，其余条目原样保留（顺序、压缩方式、时间戳都保持）：
  BOOT-INF/classes/com/lenscabin/merchant/controller/MerchantAiCenterController.class  (替换)
  BOOT-INF/classes/templates/merchant/ai/member.html                                    (替换)
"""
import os
import sys
import zipfile

sys.stdout.reconfigure(encoding='utf-8')

SRC = '/opt/lenscabin/mod-merchant.jar'
DST = '/opt/lenscabin/mod-merchant.member.jar'
TMP = '/tmp/patchup'

REPLACE = {
    'BOOT-INF/classes/com/lenscabin/merchant/controller/MerchantAiCenterController.class':
        TMP + '/MerchantAiCenterController.class',
    'BOOT-INF/classes/templates/merchant/ai/member.html':
        TMP + '/_mem_new.html',
}

START = '<!-- AI_CENTER_TOGGLE_START -->'
END = '<!-- AI_CENTER_TOGGLE_END -->'


def strip_block(s):
    i = s.find(START)
    j = s.find(END)
    if i < 0 or j < 0:
        return s
    return s[:i] + s[j + len(END):]


def norm(s):
    return '\n'.join(x.strip() for x in s.splitlines() if x.strip())


for name, path in REPLACE.items():
    assert os.path.exists(path), '缺少补丁材料: ' + path

zin = zipfile.ZipFile(SRC, 'r')
old_names = zin.namelist()
old_count = len(old_names)

# ---- 基座校验：jar 内模板 vs 新模板，剥离注入层后必须一致 ----
TPL = 'BOOT-INF/classes/templates/merchant/ai/member.html'
old_tpl = zin.read(TPL).decode('utf-8', 'ignore')
new_tpl = open(REPLACE[TPL], encoding='utf-8').read()
print('jar 内模板长度 =', len(old_tpl), '| 新版长度 =', len(new_tpl))
print('jar 内是否已有注入层 =', START in old_tpl)
print('新版是否含注入层 =', START in new_tpl and END in new_tpl)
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
print('基座校验通过（剥离注入层的原版骨架完全一致，没冲掉任何人的改动）')
print('新模板含 renderMembers =', 'renderMembers' in new_tpl)

# ---- 写新 jar ----
done = 0
if os.path.exists(DST):
    os.remove(DST)
zout = zipfile.ZipFile(DST, 'w', allowZip64=True)
for item in zin.infolist():
    name = item.filename
    data = zin.read(name)
    if name in REPLACE:
        data = open(REPLACE[name], 'rb').read()
        done += 1
    zi = zipfile.ZipInfo(name, date_time=item.date_time)
    zi.compress_type = item.compress_type
    zi.external_attr = item.external_attr
    zi.internal_attr = item.internal_attr
    zi.create_system = item.create_system
    zout.writestr(zi, data)
zout.close()
zin.close()

# ---- 校验 ----
z = zipfile.ZipFile(DST, 'r')
new_names = z.namelist()
print('条目数 %d -> %d（替换 %d）' % (old_count, len(new_names), done))
lost = set(old_names) - set(new_names)
print('丢失条目 =', len(lost), list(lost)[:5])
print('testzip =', z.testzip())
c = z.read('BOOT-INF/classes/com/lenscabin/merchant/controller/MerchantAiCenterController.class')
for k in [b'member/save', b'member/status', b'member/wx/unbind', b'sched/toggle', b'automation/run']:
    print('  class 含 %s = %s' % (k.decode(), k in c))
t = z.read(TPL).decode('utf-8', 'ignore')
print('模板含 renderMembers =', 'renderMembers' in t, '| 张运营还在吗 =', '张运营' in t)
z.close()
print('PATCH_DONE')

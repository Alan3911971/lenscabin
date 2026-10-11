# -*- coding: utf-8 -*-
"""jar 热补丁：定时调度引擎 + 「0 tokens」改显示耗时（规矩 47：不整包替换，避免带上别人未提交的改动）。

替换/新增条目（其余条目原样保留，顺序、压缩方式、时间戳都保持）：
  BOOT-INF/classes/com/lenscabin/merchant/controller/MerchantAiCenterController.class   (替换)
  BOOT-INF/classes/com/lenscabin/merchant/service/AgentTaskRunService.class            (新增)
  BOOT-INF/classes/com/lenscabin/merchant/service/AgentTaskScheduler.class             (新增)
  BOOT-INF/classes/com/lenscabin/merchant/config/AgentScheduleConfig.class             (新增)
  BOOT-INF/classes/templates/merchant/ai/automation.html                               (替换)
"""
import os
import shutil
import sys
import zipfile

sys.stdout.reconfigure(encoding='utf-8')

SRC = '/opt/lenscabin/mod-merchant.jar'
DST = '/opt/lenscabin/mod-merchant.sched.jar'
TMP = '/tmp'

REPLACE = {
    'BOOT-INF/classes/com/lenscabin/merchant/controller/MerchantAiCenterController.class':
        TMP + '/MerchantAiCenterController.class',
    'BOOT-INF/classes/templates/merchant/ai/automation.html':
        TMP + '/_sched_auto.html',
}
ADD = {
    'BOOT-INF/classes/com/lenscabin/merchant/service/AgentTaskRunService.class':
        TMP + '/AgentTaskRunService.class',
    'BOOT-INF/classes/com/lenscabin/merchant/service/AgentTaskScheduler.class':
        TMP + '/AgentTaskScheduler.class',
    'BOOT-INF/classes/com/lenscabin/merchant/config/AgentScheduleConfig.class':
        TMP + '/AgentScheduleConfig.class',
}

START = '<!-- AI_CENTER_TOGGLE_START -->'
END = '<!-- AI_CENTER_TOGGLE_END -->'


def strip_block(s):
    """剥离注入层，只留原版骨架（用来校验有没有把别人的改动冲掉）"""
    i = s.find(START)
    j = s.find(END)
    if i < 0 or j < 0:
        return s
    return (s[:i] + s[j + len(END):])


def norm(s):
    return '\n'.join(x.strip() for x in s.splitlines() if x.strip())


for name, path in list(REPLACE.items()) + list(ADD.items()):
    assert os.path.exists(path), '缺少补丁材料: ' + path

zin = zipfile.ZipFile(SRC, 'r')
old_names = zin.namelist()
old_count = len(old_names)

# ---- 基座校验：jar 内模板 vs 新模板，剥离注入层后必须一致 ----
old_tpl = zin.read('BOOT-INF/classes/templates/merchant/ai/automation.html').decode('utf-8', 'ignore')
new_tpl = open(REPLACE['BOOT-INF/classes/templates/merchant/ai/automation.html'], encoding='utf-8').read()
assert START in old_tpl, 'jar 内模板没有 AI_CENTER_TOGGLE 注入层，基座不符，中止'
a, b = norm(strip_block(old_tpl)), norm(strip_block(new_tpl))
if a != b:
    # 输出首个差异位置，方便排查是谁改了骨架
    k = 0
    while k < min(len(a), len(b)) and a[k] == b[k]:
        k += 1
    print('!! 基座骨架不一致，中止！差异位置 %d' % k)
    print('   jar内:', repr(a[k:k + 120]))
    print('   新版 :', repr(b[k:k + 120]))
    zin.close()
    sys.exit(2)
print('基座校验通过（剥离注入层的原版骨架完全一致，没冲掉任何人的改动）')
print('新模板注入层含 renderSched =', 'renderSched' in new_tpl, '| h.duration =', 'h.duration' in new_tpl)

# ---- 写新 jar ----
bak_done = 0
add_done = 0
if os.path.exists(DST):
    os.remove(DST)
zout = zipfile.ZipFile(DST, 'w', allowZip64=True)
for item in zin.infolist():
    name = item.filename
    data = zin.read(name)
    if name in REPLACE:
        data = open(REPLACE[name], 'rb').read()
        bak_done += 1
    zi = zipfile.ZipInfo(name, date_time=item.date_time)
    zi.compress_type = item.compress_type
    zi.external_attr = item.external_attr
    zi.internal_attr = item.internal_attr
    zi.create_system = item.create_system
    zout.writestr(zi, data)
for name, path in ADD.items():
    if name in old_names:
        print('!! %s 已存在于 jar（不应出现）' % name)
        continue
    zi = zipfile.ZipInfo(name, date_time=(2026, 10, 11, 20, 45, 0))
    zi.compress_type = zipfile.ZIP_DEFLATED
    zi.external_attr = 0o644 << 16
    zi.create_system = 0
    zout.writestr(zi, open(path, 'rb').read())
    add_done += 1
zout.close()
zin.close()

# ---- 校验 ----
z = zipfile.ZipFile(DST, 'r')
new_names = z.namelist()
print('条目数 %d -> %d（替换 %d，新增 %d）' % (old_count, len(new_names), bak_done, add_done))
lost = set(old_names) - set(new_names)
print('丢失条目 =', len(lost), list(lost)[:5])
print('testzip =', z.testzip())
for n in ADD:
    print('新增存在 %s = %s' % (n.split('/')[-1], n in new_names))
c = z.read('BOOT-INF/classes/com/lenscabin/merchant/service/AgentTaskScheduler.class')
print('Scheduler class 含 @Scheduled 标记 =', b'Scheduled' in c or b'tick' in c)
c2 = z.read('BOOT-INF/classes/com/lenscabin/merchant/controller/MerchantAiCenterController.class')
print('Controller 含 sched/toggle =', b'sched/toggle' in c2)
t = z.read('BOOT-INF/classes/templates/merchant/ai/automation.html').decode('utf-8', 'ignore')
print('模板含 renderSched =', 'renderSched' in t, '| 含 aiTaskRun =', t.count('aiTaskRun'))
z.close()
print('PATCH_DONE')

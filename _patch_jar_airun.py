# -*- coding: utf-8 -*-
"""服务器端执行：把「ai/automation.html + MerchantAiCenterController.class」打进当前生产 jar。

场景：给自动化页加「立即执行一次」。只改这 2 个条目，其余条目原样保留（规矩 47），
      避免整包编译把其他会话未提交的 MerchantWxAgentController.java / pipeline.html 带上线。

安全校验（★ 两边都剥离注入层后再比对）：
      本地 HEAD 版（acb04d9）里 automation.html **已经含** AI_CENTER_TOGGLE 注入层，
      所以不能拿"剥离后的 jar 内模板"直接比"未剥离的 HEAD"——那样必然不一致、误报中止。
      正确做法：jar 内模板与 HEAD 版都先 strip_toggle 去掉注入层，再忽略空白比对。
      不一致 = 有其他会话改过这个模板 → 中止，不许替换。
"""
import hashlib
import os
import sys
import zipfile

JAR = '/opt/lenscabin/mod-merchant.jar'
OUT = '/opt/lenscabin/mod-merchant.airun.jar'

TPL = 'BOOT-INF/classes/templates/merchant/ai/automation.html'
NEW_TPL = '/tmp/_airun_auto.html'
HEAD_TPL = '/tmp/_head_ai_auto.html'

CLS = 'BOOT-INF/classes/com/lenscabin/merchant/controller/MerchantAiCenterController.class'
NEW_CLS = '/tmp/MerchantAiCenterController.class'

S = '<!-- AI_CENTER_TOGGLE_START -->'
E = '<!-- AI_CENTER_TOGGLE_END -->'


def strip_toggle(t):
    if S in t and E in t:
        return t[:t.index(S)] + t[t.index(E) + len(E):]
    return t


new_tpl = open(NEW_TPL, encoding='utf-8').read()
new_cls = open(NEW_CLS, 'rb').read()
print('新模板 %d 字符 | 新 class %d 字节' % (len(new_tpl), len(new_cls)))
print('新模板含 aiTaskRun: %s' % ('aiTaskRun' in new_tpl))

zin = zipfile.ZipFile(JAR)
names = set(zin.namelist())
old_tpl = zin.read(TPL).decode('utf-8')
print('jar 条目 %d | 模板含哨兵 %s | 目标 class 已存在 %s'
      % (len(names), S in old_tpl, CLS in names))

base = ''.join(strip_toggle(old_tpl).split())
head = ''.join(strip_toggle(open(HEAD_TPL, encoding='utf-8').read()).split())
if base != head:
    print('!! ABORT：基座不一致（jar %d / HEAD %d 非空白字符）——可能有其他会话改过该模板'
          % (len(base), len(head)))
    sys.exit(2)
print('基座校验通过（两边剥离注入层后忽略空白一致，%d 非空白字符）' % len(base))

zin = zipfile.ZipFile(JAR)
zout = zipfile.ZipFile(OUT, 'w')
n = 0
for it in zin.infolist():
    data = zin.read(it.filename)
    if it.filename == TPL:
        data = new_tpl.encode('utf-8')
    elif it.filename == CLS:
        data = new_cls
    zi = zipfile.ZipInfo(it.filename, date_time=it.date_time)
    zi.compress_type = it.compress_type
    zi.external_attr = it.external_attr
    zi.internal_attr = it.internal_attr
    zi.create_system = it.create_system
    zout.writestr(zi, data)
    n += 1
zin.close()
zout.close()
print('写入条目数 =', n)

zo = zipfile.ZipFile(JAR)
zn = zipfile.ZipFile(OUT)
so, sn = set(zo.namelist()), set(zn.namelist())
print('旧 %d / 新 %d | 丢失 %s | 新增 %s' % (len(so), len(sn), sorted(so - sn)[:5], sorted(sn - so)[:5]))
print('testzip =', zn.testzip())
t2 = zn.read(TPL).decode('utf-8')
print('  模板含哨兵 %s | 含 aiTaskRun %s | 与源一致 %s'
      % (S in t2, 'aiTaskRun' in t2, t2 == new_tpl))
c2 = zn.read(CLS)
print('  class %d 字节 | 与源一致 %s' % (len(c2), c2 == new_cls))
zo.close()
zn.close()
print('新 jar md5 =', hashlib.md5(open(OUT, 'rb').read()).hexdigest())
print('DONE')

# -*- coding: utf-8 -*-
"""在服务器上执行：把「AI 中心数据层模板 + MerchantAiCenterController.class」打进当前生产 jar。

规矩 47（单文件修复优先 jar 热补丁）+ 规矩 8/13（不替其他会话发版）：
  读「当前生产 jar」→ 只替换这几个条目 → 输出 patch jar，其余条目原样保留。
安全校验：模板先把数据层剥掉，与本地 HEAD 版比对（忽略空白）；
          只有确认「jar 内模板 = 本地原版 + 我的数据层」才允许替换。
"""
import hashlib
import os
import sys
import zipfile

JAR = '/opt/lenscabin/mod-merchant.jar'
OUT = '/opt/lenscabin/mod-merchant.patch.jar'
T = 'BOOT-INF/classes/templates/merchant/ai/'
# (jar 内路径, 新模板文件, 本地HEAD版文件)
TPLS = [
    (T + 'config.html', '/tmp/_ai_tpl_config.html', '/tmp/_head_ai_config.html'),
    (T + 'automation.html', '/tmp/_ai_tpl_auto.html', '/tmp/_head_ai_auto.html'),
]
# (jar 内路径, class 文件)
CLSS = [
    ('BOOT-INF/classes/com/lenscabin/merchant/controller/MerchantAiCenterController.class',
     '/tmp/MerchantAiCenterController.class'),
]
S = '<!-- AI_CENTER_TOGGLE_START -->'
E = '<!-- AI_CENTER_TOGGLE_END -->'


def strip_toggle(t):
    if S in t and E in t:
        return t[:t.index(S)] + t[t.index(E) + len(E):]
    return t


cls_data = {}
for jar_path, f in CLSS:
    cls_data[jar_path] = open(f, 'rb').read()
    print('class %s = %d 字节' % (os.path.basename(f), len(cls_data[jar_path])))

new_tpl = {}
for jar_path, new_file, head_file in TPLS:
    new_tpl[jar_path] = open(new_file, 'r', encoding='utf-8').read()
    print('新模板 %s -> %d 字符' % (os.path.basename(new_file), len(new_tpl[jar_path])))

zin = zipfile.ZipFile(JAR)
names = set(zin.namelist())
old = {p: zin.read(p).decode('utf-8') for p, _, _ in TPLS}

for jar_path, new_file, head_file in TPLS:
    base = ''.join(strip_toggle(old[jar_path]).split())
    if os.path.exists(head_file):
        head = ''.join(open(head_file, 'r', encoding='utf-8').read().split())
        if base != head:
            print('!! ABORT: %s 基座与本地 HEAD 不一致（可能有其他会话的改动）' % os.path.basename(jar_path))
            print('   jar %d 非空白 / HEAD %d 非空白' % (len(base), len(head)))
            sys.exit(2)
        print('   校验通过（忽略空白）: %s' % os.path.basename(jar_path))
    else:
        print('   WARN: 缺 %s，跳过基座校验' % head_file)

last_cls_name = None
for it in zin.infolist():
    if it.filename.startswith('BOOT-INF/classes/'):
        last_cls_name = it.filename
zin.close()

zin = zipfile.ZipFile(JAR)
zout = zipfile.ZipFile(OUT, 'w')
n = 0
added = []
for it in zin.infolist():
    data = zin.read(it.filename)
    if it.filename in new_tpl:
        data = new_tpl[it.filename].encode('utf-8')
    if it.filename in cls_data:
        data = cls_data[it.filename]
    zi = zipfile.ZipInfo(it.filename, date_time=it.date_time)
    zi.compress_type = it.compress_type
    zi.external_attr = it.external_attr
    zi.internal_attr = it.internal_attr
    zi.create_system = it.create_system
    zout.writestr(zi, data)
    n += 1
    if it.filename == last_cls_name:
        for cp, cd in cls_data.items():
            if cp not in names:
                zi2 = zipfile.ZipInfo(cp, date_time=it.date_time)
                zi2.compress_type = it.compress_type
                zi2.external_attr = it.external_attr
                zi2.create_system = it.create_system
                zout.writestr(zi2, cd)
                n += 1
                added.append(cp)
zin.close()
zout.close()
print('写入条目数 =', n, '| 新增 class:', added)

zold = zipfile.ZipFile(JAR)
znew = zipfile.ZipFile(OUT)
so, sn = set(zold.namelist()), set(znew.namelist())
print('旧 %d / 新 %d | 丢失 %s | 新增 %s' % (len(so), len(sn), sorted(so - sn)[:3], sorted(sn - so)))
print('testzip =', znew.testzip())
for p, _, _ in TPLS:
    t2 = znew.read(p).decode('utf-8')
    print('  %s 含哨兵:%s' % (os.path.basename(p), S in t2))
for cp, cd in cls_data.items():
    c2 = znew.read(cp)
    print('  %s %d 字节 | 与源一致: %s' % (os.path.basename(cp), len(c2), c2 == cd))
zold.close()
znew.close()
print('新 jar md5 =', hashlib.md5(open(OUT, 'rb').read()).hexdigest())
print('DONE')

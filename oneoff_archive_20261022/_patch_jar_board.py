# -*- coding: utf-8 -*-
"""在服务器上执行：把「大屏切换层模板 + MerchantBoardStatsController.class」打进当前生产 jar。

规矩 47（单文件修复优先 jar 热补丁）+ 规矩 8/13（不替其他会话发版）：
  读「当前生产 jar」→ 只替换这几个条目 → 输出 patch jar，其余条目原样保留。
安全校验：每个模板先把切换层剥掉，与本地 HEAD 版比对（忽略空白）；
          只有确认「jar 内模板 = 本地原版 + 我的切换层」才允许替换。
"""
import hashlib
import os
import sys
import zipfile

JAR = '/opt/lenscabin/mod-merchant.jar'
OUT = '/opt/lenscabin/mod-merchant.patch.jar'
CLS = 'BOOT-INF/classes/com/lenscabin/merchant/controller/MerchantBoardStatsController.class'
CLS_FILE = '/tmp/MerchantBoardStatsController.class'
T = 'BOOT-INF/classes/templates/merchant/'
# (jar 内路径, 新模板文件, 本地HEAD版文件)
TPLS = [
    (T + 'merchant-board-fullscreen.html', '/tmp/_board_tpl_m.html', '/tmp/_head_board_m.html'),
    (T + 'store-board-fullscreen.html', '/tmp/_board_tpl_s.html', '/tmp/_head_board_s.html'),
]
S = '<!-- BOARD_TOGGLE_START -->'
E = '<!-- BOARD_TOGGLE_END -->'


def strip_toggle(t):
    if S in t and E in t:
        return t[:t.index(S)] + t[t.index(E) + len(E):]
    i = t.find('演示 / 真实 数据切换层')
    if i < 0:
        return t
    a = t.rfind('<!--', 0, i)
    b = t.index('</script>', i) + len('</script>')
    return t[:a] + t[b:]


cls_data = open(CLS_FILE, 'rb').read()
print('class %d 字节' % len(cls_data))

new_tpl = {}
for jar_path, new_file, head_file in TPLS:
    new_tpl[jar_path] = open(new_file, 'r', encoding='utf-8').read()
    print('新模板 %s -> %d 字符' % (os.path.basename(new_file), len(new_tpl[jar_path])))

zin = zipfile.ZipFile(JAR)
names = set(zin.namelist())
entries = zin.infolist()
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
for it in entries:
    if it.filename.startswith('BOOT-INF/classes/'):
        last_cls_name = it.filename
zin.close()

zin = zipfile.ZipFile(JAR)
zout = zipfile.ZipFile(OUT, 'w')
n = 0
added = False
for it in zin.infolist():
    data = zin.read(it.filename)
    if it.filename in new_tpl:
        data = new_tpl[it.filename].encode('utf-8')
    if it.filename == CLS:
        data = cls_data
    zi = zipfile.ZipInfo(it.filename, date_time=it.date_time)
    zi.compress_type = it.compress_type
    zi.external_attr = it.external_attr
    zi.internal_attr = it.internal_attr
    zi.create_system = it.create_system
    zout.writestr(zi, data)
    n += 1
    if it.filename == last_cls_name and CLS not in names:
        zi2 = zipfile.ZipInfo(CLS, date_time=it.date_time)
        zi2.compress_type = it.compress_type
        zi2.external_attr = it.external_attr
        zi2.create_system = it.create_system
        zout.writestr(zi2, cls_data)
        n += 1
        added = True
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
    print('  %s 含哨兵:%s maskChart:%s' % (os.path.basename(p), S in t2, 'function maskChart' in t2))
c2 = znew.read(CLS)
print('class %d 字节 | 与源一致: %s' % (len(c2), c2 == cls_data))
zold.close()
znew.close()
print('新 jar md5 =', hashlib.md5(open(OUT, 'rb').read()).hexdigest())
print('DONE')

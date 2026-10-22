# -*- coding: utf-8 -*-
"""给生产 fat jar 内的 platform-accounts.html 热补 1 行 DS_PA_API 定义。

不动任何 Java/其它文件，只替换这一个模板资源；保留 zip 条目顺序与压缩方式。
用法: python3 _fix_jar_tpl.py dry|apply
"""
import io
import os
import sys
import zipfile

JAR = '/opt/lenscabin/mod-merchant.jar'
TPL = 'BOOT-INF/classes/templates/merchant/platform-accounts.html'
NEW_JAR = '/opt/lenscabin/mod-merchant.patch.jar'

ANCHOR = 'var DS_PA_BYPLAT = {};'
ADD = ("/* 2026-10-11 补：本页账号模块从 ai/distribute.html 整块抄来时漏了这行，"
       "导致 loadAccounts() 抛 DS_PA_API is not defined、卡片列表一直渲染不出来 */\n"
       "var DS_PA_API = '/merchant/api/platform-accounts';\n")


def main():
    mode = sys.argv[1] if len(sys.argv) > 1 else 'dry'
    with zipfile.ZipFile(JAR) as z:
        cur = z.read(TPL).decode('utf-8')
    print('当前模板 %d 字节, DS_PA_API=%s, dsIsBlocked=%d'
          % (len(cur), 'var DS_PA_API' in cur, cur.count('dsIsBlocked')))
    print('锚点 %r count=%d' % (ANCHOR, cur.count(ANCHOR)))
    if cur.count(ANCHOR) != 1:
        print('!! 锚点不唯一，中止')
        return 1
    if 'var DS_PA_API' in cur:
        print('已含修复，无需处理')
        return 0
    new = cur.replace(ANCHOR, ADD + ANCHOR, 1)
    if mode != 'apply':
        print('DRY OK（将插入 %d 字节）' % (len(new) - len(cur)))
        return 0
    with zipfile.ZipFile(JAR) as zin, zipfile.ZipFile(NEW_JAR, 'w') as zout:
        for item in zin.infolist():
            data = zin.read(item.filename)
            if item.filename == TPL:
                data = new.encode('utf-8')
            zi = zipfile.ZipInfo(item.filename, date_time=item.date_time)
            zi.compress_type = item.compress_type
            zi.external_attr = item.external_attr
            zi.internal_attr = item.internal_attr
            zi.create_system = item.create_system
            zout.writestr(zi, data)
    # 校验新 jar
    with zipfile.ZipFile(NEW_JAR) as z:
        t = z.read(TPL).decode('utf-8')
        print('新 jar: entries=%d testzip=%s DS_PA_API=%s dsIsBlocked=%d'
              % (len(z.namelist()), z.testzip(), 'var DS_PA_API' in t, t.count('dsIsBlocked')))
        # 目录清单与旧 jar 一致性
        with zipfile.ZipFile(JAR) as z0:
            a, b = set(z0.namelist()), set(z.namelist())
            print('条目一致:', a == b, '| 差异:', len(a ^ b))
    print('新 jar 大小 %d (旧 %d)' % (os.path.getsize(NEW_JAR), os.path.getsize(JAR)))
    print('APPLIED')
    return 0


if __name__ == '__main__':
    sys.exit(main())

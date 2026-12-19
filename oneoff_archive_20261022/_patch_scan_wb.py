# -*- coding: utf-8 -*-
"""微博扫码修复：入口改 passport 登录页（首屏即有真码），并重算裁剪区。

问题：原入口 weibo.com/newlogin 会被 302 到访客页（只有"登录/注册"按钮，
点开后浮层里的二维码时有时无）；PLATFORM_CROP 也是占位默认值。
实测：https://passport.weibo.com/sso/signin?entry=miniblog&source=miniblog
      首屏就是"扫描二维码登录"，img[370,367,140,140] 解码得
      https://passport.weibo.cn/signin/qrcode/scan?qr=... （真登录码）

用法: python3 _patch_scan_wb.py dry|apply
"""
import io
import sys

P = '/opt/lenscabin-ai-publisher/scan_bind.py'

OLD_URL = "    '微博': 'https://weibo.com/newlogin?url=',"
NEW_URL = "    '微博': 'https://passport.weibo.com/sso/signin?entry=miniblog&source=miniblog',"

OLD_CROP = "    '微博': (0.42, 0.30, 0.62, 0.60),"
NEW_CROP = "    '微博': (0.28, 0.39, 0.41, 0.58),"

OLD_PRE = "    '豆瓣': ['@wx'],\n    '微博': ['@0.807,0.032'],\n}"
NEW_PRE = "    '豆瓣': ['@wx'],\n}"


def main():
    mode = sys.argv[1] if len(sys.argv) > 1 else 'dry'
    s = io.open(P, encoding='utf-8').read()
    edits = []
    for name, old, new in (('URL', OLD_URL, NEW_URL), ('CROP', OLD_CROP, NEW_CROP), ('PRE', OLD_PRE, NEW_PRE)):
        c = s.count(old)
        print('%-5s count=%d' % (name, c))
        if c != 1:
            print('  !! 锚点不唯一，中止')
            return 1
        edits.append((old, new))
    if mode != 'apply':
        print('DRY OK (未写入)')
        return 0
    io.open(P + '.bak-wb', 'w', encoding='utf-8').write(s)
    for old, new in edits:
        s = s.replace(old, new)
    io.open(P, 'w', encoding='utf-8').write(s)
    import ast
    ast.parse(io.open(P, encoding='utf-8').read())
    print('APPLIED + SYNTAX OK')
    return 0


if __name__ == '__main__':
    sys.exit(main())

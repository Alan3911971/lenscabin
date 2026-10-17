# -*- coding: utf-8 -*-
"""飞书入口修正（2026-10-11）

实测：PLATFORM_PAGES['飞书']='https://www.feishu.cn/' 是**官网首页**（无码）；
正确登录域是 https://accounts.feishu.cn/ → 落到
accounts.feishu.cn/accounts/page/login?app_id=100...，canvas 184x184 里的码
解码 = {"qrlogin":{"token":"..."}}（飞书私有格式，非 URL）。

用法: python3 _patch_scan_feishu.py apply | dry
"""
import shutil
import sys
import time

SRC = '/opt/lenscabin-ai-publisher/scan_bind.py'

FIX = [
    ("    '飞书': 'https://www.feishu.cn/',\n",
     "    '飞书': 'https://accounts.feishu.cn/',\n"),
    ("    '飞书': (0.40, 0.28, 0.60, 0.62),\n",
     "    '飞书': (0.19, 0.39, 0.41, 0.66),\n"),
]


def main():
    dry = len(sys.argv) > 1 and sys.argv[1] == 'dry'
    txt = open(SRC, encoding='utf-8').read()
    for old, new in FIX:
        c = txt.count(old)
        assert c == 1, '[%s] 期望 1 处，实际 %d 处' % (old.strip(), c)
        txt = txt.replace(old, new)
        print('  ok  %s' % new.strip())
    if dry:
        print('DRY：2 处替换，未写盘')
        return
    bak = SRC + '.bak-feishu-' + time.strftime('%Y%m%d-%H%M%S')
    shutil.copy2(SRC, bak)
    open(SRC, 'w', encoding='utf-8').write(txt)
    print('已写入（备份 %s）' % bak)


if __name__ == '__main__':
    main()

# -*- coding: utf-8 -*-
"""服务端 scan_bind.py：同步删除 19 个平台（与前端/Java/总表保持一致）。

删三处字典条目（PLATFORM_PAGES / PLATFORM_CROP / userdata_dir_map）
+ 多多视频号专属前置块（平台都删了，留着是死代码）
+ 通用「扫码登录」tab 排除列表里的 '多多视频号'
"""
import io
import py_compile
import re
import sys

SRC = '_scan_bind_cur.py'
DST = '_scan_bind_del19.py'

NAMES = ['多多视频号', '火山引擎', '抖音火山版', '秒拍', '美拍', 'InfoQ', '天涯社区',
         '绿洲', '抖音小店', '快手小店', '小红书商家', '虎牙直播', '斗鱼直播',
         '企鹅直播', 'YY直播', '花椒直播', '探探', 'QQ看点', '喜马拉雅']


def main():
    s = io.open(SRC, encoding='utf-8').read()
    removed = []
    for n in NAMES:
        pat = re.compile(r"^[ \t]*'%s':[^\n]*\n" % re.escape(n), re.M)
        s, k = pat.subn('', s)
        if k:
            removed.append((n, k))
        else:
            print('   （未找到，跳过）%s' % n)
    print('删字典条目：%s' % ', '.join('%s×%d' % (n, k) for n, k in removed))

    # 多多视频号专属前置块（整块，含注释）
    pat = re.compile(
        r"[ \t]*# 多多视频号（拼多多.*?"
        r"log\.warning\('多多视频号：没点到「我是达人」，二维码可能抓不到'\)\n",
        re.S)
    s, k = pat.subn('', s)
    assert k == 1, '多多视频号专属块命中 %d 次（应为 1）' % k
    print('删多多视频号专属前置块 ✓')

    # 通用 tab 排除列表去掉 '多多视频号'
    old = "        if platform not in ('抖音', '微博', '多多视频号', '梨视频'):"
    new = "        if platform not in ('抖音', '微博', '梨视频'):"
    assert s.count(old) == 1, 'tab 排除行命中 %d 次' % s.count(old)
    s = s.replace(old, new, 1)
    print('tab 排除列表去掉「多多视频号」 ✓')

    # 残留检查
    for n in NAMES:
        left = len(re.findall(r"'%s'" % re.escape(n), s))
        if left:
            print('   ⚠ 仍残留 %d 处引用：%s' % (left, n))
    io.open(DST, 'w', encoding='utf-8').write(s)
    py_compile.compile(DST, doraise=True)
    print('written + compiled ->', DST)
    return 0


if __name__ == '__main__':
    sys.exit(main())

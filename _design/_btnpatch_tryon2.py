# -*- coding: utf-8 -*-
"""tryon.html 第二轮补丁：修 JS 动态重建的 option-btn（性别/年龄段/眼镜类型）。

背景：_btnpatch_tryon.py 改的是静态 HTML 里那 9 个 <button class="option-btn">，
但生产上 /api/v1/store/tryon-options?storeId=1 常年返回 200 + 完整数据，
renderOptionGroup() 一进来就 parent.innerHTML='' 把静态那批清空，
再用 b.style.cssText 重建 —— 写死 border-radius:4px 且不带 font-weight。
所以只改静态 HTML 线上根本看不到效果（首轮就是这个坑）。

因此本轮改 JS 本身：让动态生成的按钮与静态 HTML、与其它页面的规格一致。
静态 HTML 那份补丁保留：接口失败降级时（离线/门店断网）也是 12px/650，两条路径对齐。

规格沿用首轮：38px 高 -> 圆角 12px，字重 650。只动圆角与字重，
不碰 padding / font-size / min-width / flex / 配色 —— 遵守「只统一按钮细节」的边界。
"""
import os, shutil, sys

ROOT = r"D:\workspace-java\lenscabin-platform\_design"
P = os.path.join(ROOT, 'tryon.html')

OLD = (b"b.style.cssText='flex:1;min-width:70px;padding:8px 12px;"
       b"border-radius:4px;font-size:14px;cursor:pointer;'")
NEW = (b"b.style.cssText='flex:1;min-width:70px;padding:8px 12px;"
       b"border-radius:12px;font-size:14px;cursor:pointer;font-weight:650;'")

FROZEN = [b'padding:8px 12px', b'font-size:14px', b'flex:1', b'min-width:70px']


def main():
    apply = '--apply' in sys.argv
    print('MODE:', 'APPLY' if apply else 'DRY-RUN')
    orig = open(P, 'rb').read()
    n = orig.count(OLD)
    print('锚点命中次数:', n)
    if n != 1:
        print('!! 期望恰好 1 处，实际 %d 处，终止' % n)
        return
    html = orig.replace(OLD, NEW)
    assert html.count(NEW) == 1

    # 冻结项自检：除了圆角变值 + 新增 font-weight，其余声明逐条必须原样存在
    print('--- 冻结项自检（必须全部 OK）---')
    bad = 0
    for i, line in enumerate(html.split(b'\n')):
        if b'b.style.cssText=' in line:
            for f in FROZEN:
                tag = 'OK ' if f in line else 'BAD'
                if f not in line:
                    bad += 1
                print('  %s %-20s' % (tag, f.decode()))
            print('  该行: %s' % line.strip().decode('ascii', 'replace')[:170])
    print('冻结项越界:', bad, '(必须为 0)')
    if bad:
        return
    print('%d 处改动  (%d -> %d 字节)' % (n, len(orig), len(html)))
    if apply and html != orig:
        bak = P + '.bak-js'
        if not os.path.exists(bak):
            shutil.copyfile(P, bak)
            print('备份 ->', bak)
        open(P, 'wb').write(html)
        print('written')


if __name__ == '__main__':
    main()

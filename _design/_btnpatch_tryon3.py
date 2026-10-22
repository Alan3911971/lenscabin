# -*- coding: utf-8 -*-
"""tryon.html 第三轮修正：confirmTryonOptions 圆角 14px -> 12px。

原因：第二轮用「未渲染探针」估算其高度约 44px 给了 14px；本次浏览器实测真实高度 40px，
按预览版既定映射「48/14 · 44/14 · 40/12 · 36/11 · 32/10 · 28/9 · 24/7」，40px 应为 12px。
（tryon 此前被排除在全站校验之外，未被 _btnverify.py 覆盖到，故此处由实测量兜住。）
"""
import os, shutil, sys

ROOT = r"D:\workspace-java\lenscabin-platform\_design"
P = os.path.join(ROOT, 'tryon.html')

OLD = (b'style="flex:1;padding:10px 16px;border:none;border-radius:14px;'
       b'background:var(--ink);color:#fff;font-size:14px;cursor:pointer;font-weight:650"')
NEW = (b'style="flex:1;padding:10px 16px;border:none;border-radius:12px;'
       b'background:var(--ink);color:#fff;font-size:14px;cursor:pointer;font-weight:650"')

FROZEN = [b'flex:1', b'padding:10px 16px', b'border:none',
          b'background:var(--ink)', b'color:#fff', b'font-size:14px',
          b'cursor:pointer', b'font-weight:650']


def main():
    apply = '--apply' in sys.argv
    print('MODE:', 'APPLY' if apply else 'DRY-RUN')
    orig = open(P, 'rb').read()
    n = orig.count(OLD)
    if n != 1:
        print('!! 锚点命中 %d 次（期望 1），终止' % n)
        return
    html = orig.replace(OLD, NEW)
    bad = 0
    for line in html.split(b'\n'):
        if b'id="confirmTryonOptions"' in line:
            print('  该行:', line.strip().decode('ascii', 'replace')[:190])
            for f in FROZEN:
                if f not in line:
                    bad += 1
                    print('  BAD 缺失冻结项', f.decode())
    print('冻结项越界:', bad, '(必须为 0)')
    if bad:
        return
    print('1 处改动  (%d -> %d 字节)' % (len(orig), len(html)))
    if apply:
        bak = P + '.bak-js2'
        if not os.path.exists(bak):
            shutil.copyfile(P, bak)
            print('备份 ->', bak)
        open(P, 'wb').write(html)
        print('written')


if __name__ == '__main__':
    main()

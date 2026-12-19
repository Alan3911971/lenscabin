# -*- coding: utf-8 -*-
"""登录判定补丁 2：页面上还有二维码 → 一定未登录（2026-10-11）

现象：企鹅号点「微信登录」+「同意」后抓到微信二维码，随后轮询 is_logged_in(page) 返回 True
→ notify_java("企鹅号账号扫码绑定成功")，用户根本没扫码。

根因：企鹅号落地页（腾讯内容开放平台介绍页）含「内容管理」「数据分析」等文案，而
LOGIN_EVIDENCE_TEXTS 里恰好有 '内容管理' / '数据中心' → 被当成登录态正向证据。

修法：在正向证据判定之前插一条硬规则 —— 页面上仍存在**可见且够大的二维码**
（含微信/QQ 扫码授权 iframe），一律返回未登录。
这是「有码即未登录」，比任何文案证据都硬。

用法: python3 _patch_scan_loginmark2.py apply | dry
"""
import shutil
import sys
import time

SRC = '/opt/lenscabin-ai-publisher/scan_bind.py'

ANCHOR = "    for t in LOGIN_TEXTS:\n        if t in body:\n            return False\n"
INSERT = """    for t in LOGIN_TEXTS:
        if t in body:
            return False
    # 2026-10-11：页面上还能看到二维码（含微信/QQ 扫码授权 iframe）→ 一定未登录。
    # 硬证据优先于文案证据：企鹅号介绍页含「内容管理」「数据分析」等词，
    # 会撞上 LOGIN_EVIDENCE_TEXTS 被判已登录 + 假绑定（体检实测 state=done）。
    try:
        _qrloc = page.locator('img[src*="qrcode" i], img[src*="qr" i], '
                              'iframe[src*="open.weixin" i], iframe[src*="qrcode" i], '
                              'iframe[src*="ptlogin2" i]')
        for _i in range(min(_qrloc.count(), 5)):
            _el = _qrloc.nth(_i)
            try:
                if not _el.is_visible():
                    continue
                _bb = _el.bounding_box()
                if _bb and _bb['width'] >= 100 and _bb['height'] >= 60:
                    return False
            except Exception:
                continue
    except Exception:
        pass
"""


def main():
    dry = len(sys.argv) > 1 and sys.argv[1] == 'dry'
    txt = open(SRC, encoding='utf-8').read()
    c = txt.count(ANCHOR)
    assert c == 1, '期望匹配 1 处，实际 %d 处' % c
    txt = txt.replace(ANCHOR, INSERT)
    if dry:
        print('DRY：1 处替换，未写盘')
        return
    bak = SRC + '.bak-loginmark2-' + time.strftime('%Y%m%d-%H%M%S')
    shutil.copy2(SRC, bak)
    open(SRC, 'w', encoding='utf-8').write(txt)
    print('已写入（备份 %s）' % bak)


if __name__ == '__main__':
    main()

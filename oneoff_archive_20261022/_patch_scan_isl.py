# -*- coding: utf-8 -*-
"""企鹅号「假登录」根因修复 + 页面截图容错（2026-10-11）

诊断证据（/opt/lenscabin-ai-publisher/_diag/_diag_qh.py 实测）：
  · 点「微信登录」+「同意」后，主 frame URL 仍是 https://om.qq.com/userAuth/index，
    但 body 里含营销文案「支持分平台进行内容管理、评论管理…」→ 撞上
    LOGIN_EVIDENCE_TEXTS 的 '内容管理' → is_logged_in 返回 True → 写 state=done
    + notify_java「企鹅号账号扫码绑定成功」（用户根本没扫码）。
  · 微信二维码在**跨域 iframe** 里（frame 列表里能看到
    open.weixin.qq.com/connect/qrconnect?...），主 frame 的 locator 抓不到 → 此前
    「有码即未登录」补丁拦不住（元素 is_visible=False）。

修法：
  1) is_logged_in 增加「子 frame 停在第三方扫码授权页 → 一定未登录」（按 frame URL 判）
  2) 新增 _safe_shot：page.screenshot 加 animations='disabled' + clip 重试
     （企鹅号/飞书实测卡在 "waiting for fonts to load" 30s 超时）

用法: python3 _patch_scan_isl.py apply | dry
"""
import shutil
import sys
import time

SRC = '/opt/lenscabin-ai-publisher/scan_bind.py'

A1_OLD = ("    url = page.url.lower()\n"
          "    for m in LOGIN_MARKERS:\n"
          "        if m in url:\n"
          "            return False\n")
A1_NEW = """    url = page.url.lower()
    for m in LOGIN_MARKERS:
        if m in url:
            return False
    # 2026-10-11：任何子 frame 停在第三方扫码授权页 → 一定未登录。
    # 企鹅号点「微信登录」后主 frame URL 不变（微信码在跨域 iframe 里），
    # 而 body 含「内容管理」等营销词会撞上正向证据 → 误判已登录 + 假绑定（实测）。
    try:
        for _f in page.frames:
            _fu = (_f.url or '').lower()
            if any(_k in _fu for _k in ('open.weixin.qq.com', 'qrconnect', 'ptlogin2',
                                        'xlogin', 'qrcodecheck', 'qrlogin', 'qrauth')):
                return False
    except Exception:
        pass
"""

A2_OLD = "def crop_qr(page, path, platform):"
A2_NEW = '''def _safe_shot(page, path, timeout=20000):
    """页面截图（容错）。第三方授权页常有持续动画 / 字体加载不完，普通 screenshot 会
    卡在 \"waiting for fonts to load\" 直到超时（企鹅号、飞书实测 30s Timeout）。
    依次尝试：普通 → animations='disabled' → 限视口 clip。全部失败返回 False。"""
    for _kw in ({}, {'animations': 'disabled'},
                {'animations': 'disabled',
                 'clip': {'x': 0, 'y': 0, 'width': 1280, 'height': 900}}):
        try:
            page.screenshot(path=path, timeout=timeout, **_kw)
            return True
        except Exception as e:
            log.warning('safe_shot fail(%s): %s',
                        _kw.get('animations', 'plain'), str(e)[:70])
    return False


def crop_qr(page, path, platform):'''

A3_OLD = """        tmp = path + '.full.png'
        page.screenshot(path=tmp)
"""
A3_NEW = """        tmp = path + '.full.png'
        _safe_shot(page, tmp)
"""


def main():
    dry = len(sys.argv) > 1 and sys.argv[1] == 'dry'
    txt = open(SRC, encoding='utf-8').read()
    for old, new, label in ((A1_OLD, A1_NEW, 'frame 未登录判定'),
                            (A2_OLD, A2_NEW, '_safe_shot'),
                            (A3_OLD, A3_NEW, 'crop_qr 用安全截图')):
        c = txt.count(old)
        assert c == 1, '[%s] 期望 1 处，实际 %d 处' % (label, c)
        txt = txt.replace(old, new)
        print('  ok  %s' % label)
    if dry:
        print('DRY：3 处替换，未写盘')
        return
    bak = SRC + '.bak-isl-' + time.strftime('%Y%m%d-%H%M%S')
    shutil.copy2(SRC, bak)
    open(SRC, 'w', encoding='utf-8').write(txt)
    print('已写入（备份 %s）' % bak)


if __name__ == '__main__':
    main()

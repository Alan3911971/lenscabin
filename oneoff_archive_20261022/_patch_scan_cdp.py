# -*- coding: utf-8 -*-
"""scan_bind.py 补丁：_safe_shot 增加 CDP Page.captureScreenshot 最后兜底。

背景（2026-10-11 飞书专项实测）：
  - headless 下 accounts.feishu.cn 的 Playwright page.screenshot 两种参数均 Timeout，
    Call log 停在 "waiting for font"；同一时刻 CDP Page.captureScreenshot 0.1~0.2s
    返回且解出 {"qrlogin":{"token":...}}。
  - 有头（生产同款 DISPLAY=:55）下 Playwright 反而正常，说明该故障与渲染路径/字体等待
    相关，属于偶发。CDP 直接向渲染器要帧，不受这条等待约束。
  - 企鹅号此前也踩过同类"等字体"超时，故此兜底是通用增强，不是飞书特例。

改动：仅在 _safe_shot 三次 Playwright 尝试全部失败后追加一次 CDP 捕获；
成功路径完全不变，零回归风险。
"""
import io
import os
import shutil
import sys
import time

SRC = '/opt/lenscabin-ai-publisher/scan_bind.py'
BAK = SRC + '.bak-cdp-' + time.strftime('%Y%m%d-%H%M')

OLD = """            log.warning('safe_shot fail(%s): %s',
                        _kw.get('animations', 'plain'), str(e)[:70])
    return False"""

NEW = """            log.warning('safe_shot fail(%s): %s',
                        _kw.get('animations', 'plain'), str(e)[:70])
    # 2026-10-11 飞书专项：Playwright 三次都失败时的最后兜底 —— 直接走 CDP 向渲染器要帧。
    # 第三方登录页（飞书/企鹅号实测）常卡在 "waiting for font" 直到超时，而 CDP
    # Page.captureScreenshot 不受这条等待约束（0.1~0.2s 返回，且解得出真码）。
    try:
        import base64 as _b64
        _cdp = page.context.new_cdp_session(page)
        _res = _cdp.send('Page.captureScreenshot',
                         {'format': 'png', 'fromSurface': False})
        with open(path, 'wb') as _f:
            _f.write(_b64.b64decode(_res['data']))
        if os.path.exists(path) and os.path.getsize(path) > 1000:
            log.info('safe_shot ok via CDP bytes=%d', os.path.getsize(path))
            return True
    except Exception as _e:
        log.warning('safe_shot cdp fail: %s', str(_e)[:90])
    return False"""


def main():
    if not os.path.exists(SRC):
        print('SRC MISSING', SRC)
        return 1
    raw = open(SRC, 'rb').read()
    txt = raw.decode('utf-8')
    n = txt.count(OLD)
    print('anchor count =', n)
    if n != 1:
        print('ABORT: anchor not unique')
        return 2
    if 'Page.captureScreenshot' in txt:
        print('ALREADY PATCHED, skip')
        return 0
    shutil.copy2(SRC, BAK)
    print('backup ->', BAK)
    out = txt.replace(OLD, NEW)
    open(SRC, 'w', encoding='utf-8', newline='').write(out)
    print('patched. size %d -> %d' % (len(raw), len(out.encode('utf-8'))))
    return 0


if __name__ == '__main__':
    sys.exit(main())

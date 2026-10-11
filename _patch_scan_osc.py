# -*- coding: utf-8 -*-
"""开源中国扫码修复：
1) 给 pre_platform_click 增加幂等的 `@check`（勾选"我已阅读并同意"，已勾选则跳过）
2) PLATFORM_PRE['开源中国'] = ['@check', '@0.316,0.682']（先勾协议，再点微信图标）

实测：https://www.oschina.net/home/login 只有 免密/密码/Gitee/微信/QQ/GitHub，
      无独立二维码；**未勾选协议时点微信无效**（点了 URL 都不变）。
      勾选后点 div.social-btn（#icon-wx, box 390,598,30x32）→ 跳
      https://open.weixin.qq.com/connect/qrconnect?appid=wx00dc77dadaf54f3b
      → 页面出现真微信码（解出 https://open.weixin.qq.com/connect/confirm?uuid=... ）

用法: python3 _patch_scan_osc.py dry|apply
"""
import io
import sys

P = '/opt/lenscabin-ai-publisher/scan_bind.py'

ANCHOR_FUNC = '''def pre_platform_click(page, platform):
    """平台专属前置点击。返回（可能已切换的）page 对象。"""'''

NEW_FUNC = '''_JS_CHECK_AGREE = """
() => { let n = 0; document.querySelectorAll('input[type=checkbox]').forEach(c => { if (!c.checked) { c.click(); n++; } }); return n; }
"""


def pre_platform_click(page, platform):
    """平台专属前置点击。返回（可能已切换的）page 对象。"""'''

ANCHOR_WX = '''            if item == '@wx':
                hit = page.evaluate(_JS_WX)
                log.info('pre wx %s -> %s', platform, hit)'''

NEW_WX = '''            if item == '@wx':
                hit = page.evaluate(_JS_WX)
                log.info('pre wx %s -> %s', platform, hit)
            elif item == '@check':
                _n = page.evaluate(_JS_CHECK_AGREE)
                log.info('pre check %s -> %s', platform, _n)'''

OLD_OSC = "    '开源中国': ['@0.268,0.694'],"
NEW_OSC = "    '开源中国': ['@check', '@0.316,0.682'],"


def main():
    mode = sys.argv[1] if len(sys.argv) > 1 else 'dry'
    s = io.open(P, encoding='utf-8').read()
    edits = []
    for name, old, new in (('FUNC', ANCHOR_FUNC, NEW_FUNC),
                           ('WX', ANCHOR_WX, NEW_WX),
                           ('OSC', OLD_OSC, NEW_OSC)):
        c = s.count(old)
        print('%-5s count=%d' % (name, c))
        if c != 1:
            print('  !! 锚点不唯一，中止')
            return 1
        edits.append((old, new))
    if mode != 'apply':
        print('DRY OK (未写入)')
        return 0
    io.open(P + '.bak-osc', 'w', encoding='utf-8').write(s)
    for old, new in edits:
        s = s.replace(old, new)
    io.open(P, 'w', encoding='utf-8').write(s)
    import ast
    ast.parse(io.open(P, encoding='utf-8').read())
    print('APPLIED + SYNTAX OK')
    return 0


if __name__ == '__main__':
    sys.exit(main())

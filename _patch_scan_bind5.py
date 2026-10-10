# -*- coding: utf-8 -*-
"""
scan_bind.py 补丁 5（2026-10-10 10:2x）
修「扫码登录成功但前端没有提示」的三个缺陷：

缺陷1：真扫码成功 与「本来就登录着」在状态机里完全一样
  —— 两处都写 qrv=no + state=done，后端只能一律判成 alreadyLogged，
     用户真的扫了码却被提示「该账号已登录，无需扫码」，而且看不到「绑定成功」。
  修：开局已登录写 prelog_<slot>=1；轮询后（用户真扫了）写 scanned_<slot>=1。

缺陷2：脚本异常退出时（最常见 = 同一账号的登录环境被另一个扫码进程占用，
  Chromium 报 "Opening in existing browser session"）一个标记都不写，
  后端返回 state=idle → 前端没有任何提示，用户以为在等其实已经死了。
  修：main 外层 try/except，异常即写 err_<slot> + state=error，前端如实提示。

缺陷3：抖音「扫码登录」tab 点击超时后没有兜底，导致抓不到二维码。
  修：tab 点击增加多组备选选择器，全部失败时如实记日志。

所有替换带命中计数校验（不命中即 sys.exit(1)，绝不写半个文件）。
"""
import io
import os
import sys
import ast

P = '/opt/lenscabin-ai-publisher/scan_bind.py'
if not os.path.exists(P):
    print('NOT_FOUND', P)
    sys.exit(1)

src = io.open(P, encoding='utf-8').read()
orig = src
edit_log = []


def rep(old, new, name, expect=1):
    """带计数的精确替换"""
    global src
    n = src.count(old)
    if n != expect:
        print('FAIL[%s] 期望命中 %d 次，实际 %d 次' % (name, expect, n))
        sys.exit(1)
    src = src.replace(old, new)
    edit_log.append('OK   %-28s x%d' % (name, n))


# ---------------------------------------------------------------- 缺陷 1
# 分支 A：一打开登录页就发现已登录（用户没扫码）→ 标记 prelog_
rep(
    "            notify_java(platform, account_key)\n"
    "            ctx.close()\n"
    "            print('ALREADY_LOGGED')",
    "            mark('prelog_%s' % slot, '1')\n"
    "            notify_java(platform, account_key)\n"
    "            ctx.close()\n"
    "            print('ALREADY_LOGGED')",
    'A-开局已登录标记prelog')

# 分支 B：轮询期间检测到登录（用户真的扫了码）→ 标记 scanned_
rep(
    "                    notify_java(platform, account_key)\n"
    "                    print('SCAN_OK')",
    "                    mark('scanned_%s' % slot, '1')\n"
    "                    notify_java(platform, account_key)\n"
    "                    print('SCAN_OK')",
    'B-真扫码成功标记scanned')

# ---------------------------------------------------------------- 缺陷 3
# 抖音「扫码登录」tab：原实现只试 text=扫码登录，超时就没了
OLD_TAB = (
    "        if platform == '抖音':\n"
    "            try:\n"
    "                page.locator('text=扫码登录').first.click(timeout=5000)\n"
    "                time.sleep(3)\n"
    "                log.info('douyin switched to scan tab')\n"
    "            except Exception as e:\n"
    "                log.warning('douyin scan tab click fail: %s', str(e)[:80])\n"
)
NEW_TAB = (
    "        if platform == '抖音':\n"
    "            # 2026-10-10：抖音登录页的切换入口不止一种文案/图标，只试 text=扫码登录\n"
    "            # 一旦超时就彻底放弃，后面 crop_qr 会一直「裁剪区解不出二维码」（实测卡满 10 分钟）。\n"
    "            # 这里改成多组备选选择器依次尝试，全部失败也如实记日志，方便定位。\n"
    "            _tab_tried = False\n"
    "            for _sel in ['text=扫码登录', 'text=二维码登录',\n"
    "                         'div[class*=\"scan\" i]', 'span[class*=\"scan\" i]',\n"
    "                         '[class*=\"qrcode\" i]', '[class*=\"qr-code\" i]',\n"
    "                         'img[src*=\"qr\" i]', 'canvas']:\n"
    "                try:\n"
    "                    _loc = page.locator(_sel).first\n"
    "                    if _loc.count() > 0 and _loc.is_visible():\n"
    "                        _loc.click(timeout=3000)\n"
    "                        time.sleep(3)\n"
    "                        _tab_tried = True\n"
    "                        log.info('douyin switched to scan tab via %s', _sel)\n"
    "                        break\n"
    "                except Exception as _e:\n"
    "                    log.warning('douyin scan tab fail[%s]: %s', _sel, str(_e)[:60])\n"
    "            if not _tab_tried:\n"
    "                log.warning('douyin scan tab: 所有备选选择器都没点到，后续可能抓不到二维码')\n"
)
rep(OLD_TAB, NEW_TAB, 'C-抖音扫码tab多选择器')

# ---------------------------------------------------------------- 缺陷 2
# main 外层异常兜底：任何未捕获异常都要写 err_ 标记，绝不让前端「静默无提示」
OLD_MAIN = "if __name__ == '__main__':\n    sys.exit(main())\n"
NEW_MAIN = '''def _slot_from_argv():
    """从命令行参数反推 slot（异常兜底时用，保证能写到正确的标记文件）"""
    _p = sys.argv[1] if len(sys.argv) > 1 else ''
    _k = sys.argv[2] if len(sys.argv) > 2 and sys.argv[2] else 'default'
    return _p, _k, (_p if _k == 'default' else '%s__%s' % (_p, _k))


if __name__ == '__main__':
    # 2026-10-10：脚本异常退出必须留下可判读的标记。
    # 最典型的场景是「同一账号的登录环境被另一个扫码进程占用」，Chromium 抛
    # "Opening in existing browser session" —— 以前什么都不写，后端只能回 idle，
    # 前端连「失败」两个字都没有，用户就一直干等（本次用户反馈「没有提示成功」的成因之一）。
    try:
        sys.exit(main())
    except SystemExit:
        raise
    except Exception as _exc:
        import traceback
        _msg = str(_exc)[:200]
        if 'existing browser session' in _msg or 'already in use' in _msg:
            _msg = ('该账号的登录环境正被另一个扫码进程占用'
                    '（同一账号不能同时开两个登录页），请先关闭上一个再重试')
        elif 'Executable doesn\\'t exist' in _msg or 'executable_path' in _msg:
            _msg = '服务端浏览器不可用，请联系管理员'
        _p, _k, _s = _slot_from_argv()
        try:
            mark('err_%s' % _s, _msg)
            mark('state_%s' % _s, 'error')
            mark('qrv_%s' % _s, 'no')
        except Exception:
            pass
        traceback.print_exc()
        print('FATAL', _msg)
        sys.exit(2)
'''
rep(OLD_MAIN, NEW_MAIN, 'D-异常兜底写err标记')

# ---------------------------------------------------------------- 校验
if src == orig:
    print('NO_CHANGE')
    sys.exit(1)

try:
    ast.parse(src)
except SyntaxError as e:
    print('SYNTAX_ERROR', e)
    sys.exit(1)

io.open(P, 'w', encoding='utf-8').write(src)
print('---- 替换明细 ----')
for line in edit_log:
    print(' ', line)
print('SYNTAX_OK  bytes=%d' % len(src.encode('utf-8')))

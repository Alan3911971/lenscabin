# -*- coding: utf-8 -*-
"""服务端 scan_bind.py：拼多多 -> 多多视频号。
1) PLATFORM_PAGES / PLATFORM_CROP / userdata 目录名 三处替换
2) 新增「多多视频号」专属前置动作：点「我是达人」（不点就不出二维码）
3) 通用「扫码登录」tab 切换把多多视频号排除（已有专属处理）"""
import io

P = '/opt/lenscabin-ai-publisher/scan_bind.py'
s = io.open(P, encoding='utf-8', newline='').read()
eol = '\r\n' if '\r\n' in s else '\n'


def rep(old, new, tag):
    o = old.replace('\n', eol)
    n = new.replace('\n', eol)
    c = s.count(o)
    assert c == 1, '%s 命中 %d 次(应为1)' % (tag, c)
    return s.replace(o, n)


# 1) 登录页
s = rep("    '拼多多': 'https://www.pinduoduo.com/',",
        "    '多多视频号': 'https://live.pinduoduo.com/creator/index',",
        'PLATFORM_PAGES')

# 2) 裁剪区（1280x900 实测：离线解码通过）
s = rep("    '拼多多': (0.40, 0.28, 0.60, 0.62),",
        "    '多多视频号': (0.52, 0.18, 0.80, 0.56),",
        'PLATFORM_CROP')

# 3) 登录态目录名
s = rep("        '拼多多': 'pdd_userdata',",
        "        '多多视频号': 'duoduo_userdata',",
        'userdata_map')

# 4) 专属身份点击：插在微博块之后
anchor = "                log.warning('weibo scan tab click fail: %s', str(e)[:80])"
dd_block = (
    "\n"
    "        # 多多视频号（拼多多｜多多视频｜多多直播 创作者平台）：\n"
    "        # 登录页一进来是「请选择登录身份」（我是商家/我是达人/我是机构），只有「我是达人」出二维码。\n"
    "        # 2026-10-10 实测：「我是商家」跳 mms.pinduoduo.com 被滑块风控拦住，「我是机构」不出码；\n"
    "        # 点「我是达人」后 URL 变 /login/anchor，二维码可直接解码。\n"
    "        if platform == '多多视频号':\n"
    "            _dd_ok = False\n"
    "            for _sel in ['text=我是达人', 'text=\"我是达人\"']:\n"
    "                try:\n"
    "                    _loc = page.locator(_sel).first\n"
    "                    if _loc.count() > 0 and _loc.is_visible():\n"
    "                        _loc.click(timeout=5000)\n"
    "                        time.sleep(3)\n"
    "                        _dd_ok = True\n"
    "                        log.info('duoduo clicked identity 我是达人 via %s', _sel)\n"
    "                        break\n"
    "                except Exception as _e:\n"
    "                    log.warning('duoduo identity click fail[%s]: %s', _sel, str(_e)[:60])\n"
    "            if not _dd_ok:\n"
    "                log.warning('多多视频号：没点到「我是达人」，二维码可能抓不到')"
)
s = rep(anchor, anchor + dd_block, 'identity_click')

# 5) 通用 tab 切换排除多多视频号
s = rep("        if platform not in ('抖音', '微博'):",
        "        if platform not in ('抖音', '微博', '多多视频号'):",
        'exclude_generic_tab')

io.open(P, 'w', encoding='utf-8', newline='').write(s)
print('scan_bind.py updated, eol=%s' % ('CRLF' if eol == '\r\n' else 'LF'))

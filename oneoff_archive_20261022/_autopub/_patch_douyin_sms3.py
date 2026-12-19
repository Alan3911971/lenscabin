# -*- coding: utf-8 -*-
"""补丁3：① 点对「获取验证码」按钮（原来点了不可点的弹窗标题）；② 屏蔽原生定位权限气泡。
幂等。2026-10-12
"""
import io, sys

DY = '/opt/lenscabin-ai-publisher/agents/douyin_account.py'
BU = '/opt/lenscabin-ai-publisher/agents/browser_utils.py'

# ---------- A. browser_utils: 加 --deny-permission-prompts ----------
s = io.open(BU, encoding='utf-8').read()
if '--deny-permission-prompts' not in s:
    OLD = "            '--no-zygote',  # 2026-10-11 本机 Chromium 渲染进程崩溃（同 scan_bind.py）\n        ],"
    NEW = ("            '--no-zygote',  # 2026-10-11 本机 Chromium 渲染进程崩溃（同 scan_bind.py）\n"
           "            '--deny-permission-prompts',  # 2026-10-12 屏蔽定位/通知等原生权限气泡（会遮挡页面）\n"
           "        ],")
    if s.count(OLD) != 1:
        print('!! browser_utils 锚点异常 %d' % s.count(OLD)); sys.exit(2)
    io.open(BU, 'w', encoding='utf-8').write(s.replace(OLD, NEW))
    print('browser_utils: 已加 --deny-permission-prompts')
else:
    print('browser_utils: 已存在，跳过')

# ---------- B. douyin: 新增 _click_sms_button + 替换两处点击 ----------
s = io.open(DY, encoding='utf-8').read()
if 'def _click_sms_button(' in s:
    print('douyin: 已存在 _click_sms_button，跳过（幂等）')
else:
    FUNC = '''def _click_sms_button(page):
    """点击验证弹窗里的「获取验证码」（2026-10-12）。

    踩坑：弹窗标题「接收短信验证码」是纯文本、不可点，原来点它必然失败，
    导致短信从没发出去、验证码也无从填入。真正可点的是输入框右侧的「获取验证码」。
    """
    selectors = [
        'text=获取验证码',
        'button:has-text("获取验证码")',
        'text=重新获取',
        'text=接收短信验证码',
    ]
    for sel in selectors:
        try:
            loc = page.locator(sel).first
            if loc.count() > 0:
                loc.click(timeout=4000)
                return sel
        except Exception:
            continue
    return None


'''
    ANCHOR = 'def _sms_file():'
    if s.count(ANCHOR) != 1:
        print('!! douyin 锚点异常 %d' % s.count(ANCHOR)); sys.exit(2)
    s = s.replace(ANCHOR, FUNC + ANCHOR)

    OLD1 = """                    page.locator('text=接收短信验证码').first.click(timeout=5000)
                    sms_sent = True
                    log.info("[抖音] 身份验证：已点接收短信验证码")"""
    NEW1 = """                    used = _click_sms_button(page)
                    if not used:
                        log.warning('[抖音] 未找到「获取验证码」按钮')
                    sms_sent = True
                    log.info("[抖音] 身份验证：已请求发送短信验证码 (%s)" % used)"""
    if s.count(OLD1) != 1:
        print('!! OLD1 数量 %d' % s.count(OLD1)); sys.exit(2)
    s = s.replace(OLD1, NEW1)

    OLD2 = """                    page.locator('text=接收短信验证码').first.click(timeout=5000)
                    sent = True
                    log.info('[抖音] 发布验证：已点「接收短信验证码」')"""
    NEW2 = """                    used = _click_sms_button(page)
                    if not used:
                        log.warning('[抖音] 未找到「获取验证码」按钮')
                    sent = True
                    log.info('[抖音] 发布验证：已请求发送短信验证码 (%s)' % used)"""
    if s.count(OLD2) != 1:
        print('!! OLD2 数量 %d' % s.count(OLD2)); sys.exit(2)
    s = s.replace(OLD2, NEW2)

    io.open(DY, 'w', encoding='utf-8').write(s)
    print('douyin: 已新增 _click_sms_button 并替换 2 处点击目标')
print('DONE')

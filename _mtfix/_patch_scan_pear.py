# -*- coding: utf-8 -*-
"""
补丁4：梨视频绑定修复（配合全局 --no-zygote）
实测（服务器 :55，生产同款 Chromium）：
  - 首页 JS 里 societylogin 是存在的，但 goto 完立刻调用 = "not defined"
    → 必须先轮询等它就绪（实测 0~25s 内就绪）。
  - 正确链路：showLoginDiv() 弹层 → societylogin('WEIXIN') → 页面出现
    https://open.weixin.qq.com/connect/qrcode/xxxx  (470x470) +「使用微信扫一扫登录」。
  - 首页自带 App 下载码 qr160_download*.png，会先被 QR_SELECTORS 的 img[src*=qr]
    命中且能解码成功 → 脚本把【下载码】当登录码返回（qrv=ok 但扫不了）。
    → 微信授权码选择器前置 + 过滤 src 含 download 的图。
"""
import io
import os
import py_compile
import shutil
import time

SRC = '/opt/lenscabin-ai-publisher/scan_bind.py'
s = io.open(SRC, encoding='utf-8').read()

if 'pear societylogin ready=' in s:
    print('ALREADY_PATCHED')
    raise SystemExit(0)

# ---------- 1) QR_SELECTORS 前置微信授权码 + 通用 connect/qrcode ----------
A1 = "QR_SELECTORS = [\n    'canvas',\n"
if s.count(A1) != 1:
    print('ANCHOR1=%d' % s.count(A1))
    raise SystemExit(1)
s = s.replace(A1, ("QR_SELECTORS = [\n"
                   "    # 2026-10-11：微信授权登录码（梨视频/企鹅号这类走微信扫码站点的真码），\n"
                   "    #   必须排在 img[src*=qr] 之前 —— 否则会先命中页面自带的 App 下载码。\n"
                   "    'img[src*=\"open.weixin.qq.com/connect/qrcode\"]',\n"
                   "    'img[src*=\"connect/qrcode\"]',\n"
                   "    'canvas',\n"))

# ---------- 2) try_qr_shot 跳过下载码 ----------
A2 = ("                try:\n"
      "                    if not el.is_visible():\n"
      "                        continue\n"
      "                    box = el.bounding_box()\n")
if s.count(A2) != 1:
    print('ANCHOR2=%d' % s.count(A2))
    raise SystemExit(1)
s = s.replace(A2, ("                try:\n"
                   "                    if not el.is_visible():\n"
                   "                        continue\n"
                   "                    _src = (el.get_attribute('src') or '').lower()\n"
                   "                    # 页面自带的 App 下载二维码不是登录码（梨视频实测）\n"
                   "                    if 'download' in _src:\n"
                   "                        continue\n"
                   "                    box = el.bounding_box()\n"))

# ---------- 3) 梨视频分支重写 ----------
OLD3 = """        if platform == '\u68a8\u89c6\u9891':
            _pear_ok = False
            try:
                _r = page.evaluate(
                    "(typeof societylogin === 'function') ? (societylogin('WEIXIN'), 'called') : 'nofunc'")
                if _r == 'called':
                    _pear_ok = True
                    log.info('pear called societylogin(WEIXIN)')
                else:
                    log.warning('pear societylogin not defined, fallback to click')
            except Exception as _e:
                log.warning('pear societylogin fail: %s', str(_e)[:80])
            if _pear_ok:
                time.sleep(10)   # \u5fae\u4fe1\u6388\u6743\u9875\u52a0\u8f7d + \u4e8c\u7ef4\u7801\u6e32\u67d3
            if not _pear_ok:
                for _sel in ['div[class*="wechat" i]', '[onclick*="WEIXIN"]', 'text=\u5fae\u4fe1\u767b\u5f55']:
                    try:
                        _loc = page.locator(_sel).first
                        if _loc.count() > 0 and _loc.is_visible():
                            _loc.click(timeout=4000)
                            time.sleep(10)
                            _pear_ok = True
                            log.info('pear clicked wechat via %s', _sel)
                            break
                    except Exception as _e:
                        log.warning('pear wechat click fail[%s]: %s', _sel, str(_e)[:60])
            if not _pear_ok:
                log.warning('\u68a8\u89c6\u9891\uff1a\u6ca1\u5524\u8d77\u5fae\u4fe1\u767b\u5f55\u4e8c\u7ef4\u7801\uff0c\u540e\u7eed\u53ef\u80fd\u6293\u4e0d\u5230\u7801')
"""
NEW3 = """        if platform == '\u68a8\u89c6\u9891':
            # 2026-10-11 实测修正：登录入口 = 首页 nav-logbt「登录」-> showLoginDiv() 弹层
            #   -> societylogin('WEIXIN') 唤起微信码。两个坑：
            #   ① societylogin 是页面 load 之后才挂上的 JS 函数，goto 完立刻调用必然
            #      "not defined"（所以旧版一直 fallback 点击也点不到）→ 先轮询等就绪；
            #   ② 首页自带 App 下载二维码，会被 img[src*=qr] 先命中并被当成登录码。
            _pear_ready = False
            for _i in range(25):
                try:
                    if page.evaluate("typeof societylogin === 'function'"):
                        _pear_ready = True
                        break
                except Exception:
                    pass
                time.sleep(1)
            log.info('pear societylogin ready=%s', _pear_ready)
            try:
                page.evaluate(
                    "(typeof showLoginDiv === 'function') ? showLoginDiv() : null")
                time.sleep(2)
            except Exception as _e:
                log.warning('pear showLoginDiv fail: %s', str(_e)[:80])
            _pear_ok = False
            if _pear_ready:
                try:
                    _r = page.evaluate("societylogin('WEIXIN')")
                    _pear_ok = True
                    log.info('pear societylogin(WEIXIN) ->%s', _r)
                except Exception as _e:
                    log.warning('pear societylogin fail: %s', str(_e)[:100])
            if not _pear_ok:
                for _sel in ['div[class*="wechat" i]', '[onclick*="WEIXIN"]', 'text=\u5fae\u4fe1\u767b\u5f55']:
                    try:
                        _loc = page.locator(_sel).first
                        if _loc.count() > 0 and _loc.is_visible():
                            _loc.click(timeout=4000)
                            _pear_ok = True
                            log.info('pear clicked wechat via %s', _sel)
                            break
                    except Exception as _e:
                        log.warning('pear wechat click fail[%s]: %s', _sel, str(_e)[:60])
            if _pear_ok:
                time.sleep(10)   # \u5fae\u4fe1\u6388\u6743\u9875\u52a0\u8f7d + \u4e8c\u7ef4\u7801\u6e32\u67d3
            else:
                log.warning('\u68a8\u89c6\u9891\uff1a\u6ca1\u5524\u8d77\u5fae\u4fe1\u767b\u5f55\u4e8c\u7ef4\u7801\uff0c\u540e\u7eed\u53ef\u80fd\u6293\u4e0d\u5230\u7801')
"""
if s.count(OLD3) != 1:
    print('ANCHOR3=%d' % s.count(OLD3))
    raise SystemExit(1)
s = s.replace(OLD3, NEW3)

BAK = SRC + '.bak-pear-' + time.strftime('%Y%m%d-%H%M%S')
shutil.copy2(SRC, BAK)
io.open(SRC, 'w', encoding='utf-8').write(s)
py_compile.compile(SRC, doraise=True)
print('PATCHED backup=%s size %d -> %d' % (BAK, os.path.getsize(BAK), os.path.getsize(SRC)))
print('py_compile OK')

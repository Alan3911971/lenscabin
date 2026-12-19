# -*- coding: utf-8 -*-
"""
补丁5：梨视频抓码前不要再 _dismiss()
_dismiss() = _dismiss_native_dialogs()，它会向本会话 Chrome 窗口发 **Escape**
（用于关「Open xdg-open?」原生模态框）。梨视频的微信登录码就在弹层里，
这一发 Escape 把弹层一起关掉 → try_qr_shot 找不到微信码 → crop_qr 也失败
→ 退化到整页扫描，命中页面自带的 App 下载码（实测抓到
http://www.pearvideo.com/download?id=4，用户扫了当然没用）。
对梨视频跳过 _dismiss，并在抓码前确认微信码还在，不在就重新唤起。
"""
import io
import os
import py_compile
import shutil
import time

SRC = '/opt/lenscabin-ai-publisher/scan_bind.py'
s = io.open(SRC, encoding='utf-8').read()

if 'pear pre-qr recheck fail' in s:
    print('ALREADY_PATCHED')
    raise SystemExit(0)

OLD = ("        # \u8865\u4e0112\uff1a\u5207 tab \u7684\u70b9\u51fb\u53ef\u80fd\u89e6\u53d1\u5524\u8d77 App\uff0c"
       "\u6293\u7801\u524d\u518d\u6e05\u4e00\u6b21\uff0c\u522b\u8ba9\u5f39\u7a97\u6321\u4f4f\u4e8c\u7ef4\u7801\n"
       "        _dismiss()\n")
NEW = ("        # \u8865\u4e0112\uff1a\u5207 tab \u7684\u70b9\u51fb\u53ef\u80fd\u89e6\u53d1\u5524\u8d77 App\uff0c"
       "\u6293\u7801\u524d\u518d\u6e05\u4e00\u6b21\uff0c\u522b\u8ba9\u5f39\u7a97\u6321\u4f4f\u4e8c\u7ef4\u7801\n"
       "        # 2026-10-11 \u68a8\u89c6\u9891\uff1a\u5fae\u4fe1\u767b\u5f55\u7801\u5c31\u5728\u5f39\u5c42\u91cc\uff0c"
       "_dismiss() \u5f80 Chrome \u7a97\u53e3\u53d1 Escape\n"
       "        #   \u4f1a\u628a\u5f39\u5c42\u4e00\u8d77\u5173\u6389 \u2192 \u6293\u5230\u7684\u662f\u9875\u9762\u81ea\u5e26\u7684 App "
       "\u4e0b\u8f7d\u7801\uff08\u5047\u7801\uff09\u3002\n"
       "        #   \u5bf9\u68a8\u89c6\u9891\u8df3\u8fc7 _dismiss\uff0c\u5e76\u5728\u6293\u7801\u524d\u786e\u8ba4\u5fae\u4fe1\u7801\u8fd8\u5728"
       "\uff0c\u4e0d\u5728\u5c31\u91cd\u65b0\u5524\u8d77\u3002\n"
       "        if platform == '\u68a8\u89c6\u9891':\n"
       "            try:\n"
       "                if page.locator('img[src*=\"connect/qrcode\"]').count() == 0:\n"
       "                    page.evaluate(\n"
       "                        \"(typeof societylogin === 'function') ? societylogin('WEIXIN') : null\")\n"
       "                    time.sleep(6)\n"
       "                    log.info('pear re-called societylogin before qr shot')\n"
       "            except Exception as _e:\n"
       "                log.warning('pear pre-qr recheck fail: %s', str(_e)[:80])\n"
       "        else:\n"
       "            _dismiss()\n")

if s.count(OLD) != 1:
    print('ANCHOR=%d' % s.count(OLD))
    raise SystemExit(1)
s = s.replace(OLD, NEW)

BAK = SRC + '.bak-pearqr-' + time.strftime('%Y%m%d-%H%M%S')
shutil.copy2(SRC, BAK)
io.open(SRC, 'w', encoding='utf-8').write(s)
py_compile.compile(SRC, doraise=True)
print('PATCHED backup=%s size %d -> %d' % (BAK, os.path.getsize(BAK), os.path.getsize(SRC)))
print('py_compile OK')

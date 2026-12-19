# -*- coding: utf-8 -*-
"""梨视频扫码绑定修复补丁（服务端 scan_bind.py）。

问题：脚本里梨视频配的是首页 https://www.pearvideo.com/ ，但梨视频**没有独立登录页** ——
      登录入口是首页点「登录」后弹出的浮层，浮层里选「微信登录」才会加载微信授权二维码。
      所以直接开首页抓码必然 no_qr（首页只有 App 下载二维码，cv2 解出的是广告不是登录码）。

修复（2026-10-10 实测，全部经过 cv2 解码验证）：
  1) 专属前置动作：调 societylogin('WEIXIN') 唤起微信登录（实测解出
     https://open.weixin.qq.com/connect/confirm?uuid=... ）
  2) PLATFORM_CROP 配 (0.44, 0.42, 0.56, 0.59)：微信二维码在 1280×900 下像素框 x567~706 y385~524
  3) userdata 补 '梨视频': 'pear_userdata'（原来漏配，会 fallback 到 default_userdata 跟别人共用登录态）
  4) 通用「扫码登录」tab 切换排除梨视频（它没有这种 tab，点了只会把浮层点歪）

用法：python _patch_scan_pear.py   （读 _scan_bind_cur.py，写 _scan_bind_pear.py）
"""
import io
import py_compile
import sys

SRC = '_scan_bind_cur.py'
DST = '_scan_bind_pear.py'

PATCHES = [
    ('C1 PLATFORM_CROP 加梨视频裁剪区',
     "    '美团': (0.40, 0.28, 0.60, 0.62),\n",
     "    '美团': (0.40, 0.28, 0.60, 0.62),\n"
     "    '梨视频': (0.44, 0.42, 0.56, 0.59),\n"),

    ('C2 userdata 补梨视频独立登录态目录',
     "        '喜马拉雅': 'ximalaya_userdata',\n    }",
     "        '喜马拉雅': 'ximalaya_userdata',\n"
     "        '梨视频': 'pear_userdata',\n    }"),

    ('C3 梨视频专属前置：唤起微信登录二维码',
     "            if not _dd_ok:\n"
     "                log.warning('多多视频号：没点到「我是达人」，二维码可能抓不到')\n",
     "            if not _dd_ok:\n"
     "                log.warning('多多视频号：没点到「我是达人」，二维码可能抓不到')\n"
     "\n"
     "        # 梨视频：登录入口不是独立页面，而是首页点「登录」弹的浮层里选「微信登录」才会出码。\n"
     "        # 2026-10-10 实测：首页整页 cv2 解码 = None（只有 App 下载二维码），不点这步必然 no_qr；\n"
     "        #   调 societylogin('WEIXIN') 后整页解码出 open.weixin.qq.com/connect/confirm?uuid=... 。\n"
     "        # 前置动作必须放在 is_logged_in 之前，否则「已登录」判断会在浮层还没弹出来时就跑掉。\n"
     "        if platform == '梨视频':\n"
     "            _pear_ok = False\n"
     "            try:\n"
     "                _r = page.evaluate(\n"
     "                    \"(typeof societylogin === 'function') ? (societylogin('WEIXIN'), 'called') : 'nofunc'\")\n"
     "                if _r == 'called':\n"
     "                    _pear_ok = True\n"
     "                    log.info('pear called societylogin(WEIXIN)')\n"
     "                else:\n"
     "                    log.warning('pear societylogin not defined, fallback to click')\n"
     "            except Exception as _e:\n"
     "                log.warning('pear societylogin fail: %s', str(_e)[:80])\n"
     "            if _pear_ok:\n"
     "                time.sleep(10)   # 微信授权页加载 + 二维码渲染\n"
     "            if not _pear_ok:\n"
     "                for _sel in ['div[class*=\"wechat\" i]', '[onclick*=\"WEIXIN\"]', 'text=微信登录']:\n"
     "                    try:\n"
     "                        _loc = page.locator(_sel).first\n"
     "                        if _loc.count() > 0 and _loc.is_visible():\n"
     "                            _loc.click(timeout=4000)\n"
     "                            time.sleep(10)\n"
     "                            _pear_ok = True\n"
     "                            log.info('pear clicked wechat via %s', _sel)\n"
     "                            break\n"
     "                    except Exception as _e:\n"
     "                        log.warning('pear wechat click fail[%s]: %s', _sel, str(_e)[:60])\n"
     "            if not _pear_ok:\n"
     "                log.warning('梨视频：没唤起微信登录二维码，后续可能抓不到码')\n"),

    ('C4 通用 tab 切换排除梨视频',
     "        if platform not in ('抖音', '微博', '多多视频号'):\n"
     "            click_scan_tab(page)",
     "        if platform not in ('抖音', '微博', '多多视频号', '梨视频'):\n"
     "            click_scan_tab(page)"),
]


def main():
    s = io.open(SRC, encoding='utf-8').read()
    for desc, old, new in PATCHES:
        cnt = s.count(old)
        assert cnt == 1, '%s 命中 %d 次（应为 1）' % (desc, cnt)
        s = s.replace(old, new, 1)
        print('ok  %s' % desc)
    io.open(DST, 'w', encoding='utf-8').write(s)
    py_compile.compile(DST, doraise=True)
    print('written + compiled ->', DST)
    return 0


if __name__ == '__main__':
    sys.exit(main())

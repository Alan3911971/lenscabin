# -*- coding: utf-8 -*-
"""登录判定补丁：微信/QQ 扫码授权页不能被当成「已登录」（2026-10-11）

现象（体检实测）：企鹅号 → 点「微信登录」+「同意」后跳到
https://open.weixin.qq.com/connect/qrconnect?... 微信扫码页，脚本 is_logged_in 判成 True
→ 写 state=done + notify_java（"企鹅号账号扫码绑定成功"），而用户根本没扫码。
（本次未产生脏数据 —— 库里 43 条未变，id=12 是 9-23 的旧记录；但判定本身是错的，
 真实使用中会出现「没扫就提示绑定成功」。）

原因：LOGIN_MARKERS 只覆盖 login/passport/sso/signin/verify，不含第三方扫码授权域名，
而 LOGGED_URL_MARKERS 里的 'om.qq'/'platform' 等又可能被 redirect_uri 参数命中。

修法：把第三方扫码授权页的域名/路径加进 LOGIN_MARKERS（命中即视为「未登录」）。

用法: python3 _patch_scan_loginmark.py apply | dry
"""
import shutil
import sys
import time

SRC = '/opt/lenscabin-ai-publisher/scan_bind.py'

OLD = ("LOGIN_MARKERS = ['login', 'passport', 'sso', 'signin', 'account/login', "
       "'cas/login', 'verify']\n")
NEW = ("# 2026-10-11：第三方扫码授权页必须算「未登录」，否则点开微信/QQ 授权页的瞬间\n"
       "# 就会被判成已登录并回调 bind-scan（体检实测企鹅号 state=done）。\n"
       "LOGIN_MARKERS = ['login', 'passport', 'sso', 'signin', 'account/login', "
       "'cas/login', 'verify',\n"
       "                 'open.weixin.qq.com', 'qrconnect', 'qrcodecheck', 'qrlogin',\n"
       "                 'qrauth', 'scan_index', 'ptlogin2.qq.com', 'xlogin']\n")


def main():
    dry = len(sys.argv) > 1 and sys.argv[1] == 'dry'
    txt = open(SRC, encoding='utf-8').read()
    c = txt.count(OLD)
    assert c == 1, '期望匹配 1 处，实际 %d 处' % c
    txt = txt.replace(OLD, NEW)
    if dry:
        print('DRY：1 处替换，未写盘')
        return
    bak = SRC + '.bak-loginmark-' + time.strftime('%Y%m%d-%H%M%S')
    shutil.copy2(SRC, bak)
    open(SRC, 'w', encoding='utf-8').write(txt)
    print('已写入（备份 %s）' % bak)


if __name__ == '__main__':
    main()

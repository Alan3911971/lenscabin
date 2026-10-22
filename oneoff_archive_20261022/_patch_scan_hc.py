# -*- coding: utf-8 -*-
"""
体检修复补丁：给「配了官网首页所以拿不到码」的 3 个平台换成真实登录入口 + 实测裁剪参数。

来源：2026-10-10 出码体检（_healthcheck.py）+ 定点诊断（_probe_hc4/5.py），
判据均为 cv2 解出真实 URL，不是 DOM 元素存在。

  大众点评  www.dianping.com/            → www.dianping.com/login（跳 account.dianping.com/pclogin）
            整页解码 https://m.dianping.com/mlogin/qrcodeconfirm?qruuid=...
            CROP (0.71, 0.28, 0.86, 0.48)  像素框 x927~1083 / y266~422
  企业微信  work.weixin.qq.com/          → work.weixin.qq.com/login
            整页解码 https://work.weixin.qq.com/wework_admin/wwqrlogin/mng/scan?...
            CROP (0.40, 0.23, 0.60, 0.53)  像素框 x520~760 / y221~461
  贴吧      tieba.baidu.com/             → passport.baidu.com/v2/?login
            整页解码 https://wappass.baidu.com/wp/?qrlogin&t=...
            CROP (0.61, 0.27, 0.73, 0.45)  像素框 x787~924 / y252~389

★ 共同现象：这三个的元素截图（img 138~157px）解不出，只有整页截图解得出
  （元素截图拿到的是占位/未渲染的图），所以必须靠 PLATFORM_CROP 兜底。
"""
import io
import re

SRC = '_scan_bind_cur2.py'
DST = '_scan_bind_hc.py'

PAGES = {
    '大众点评': ('https://www.dianping.com/', 'https://www.dianping.com/login'),
    '企业微信': ('https://work.weixin.qq.com/', 'https://work.weixin.qq.com/login'),
    '贴吧': ('https://tieba.baidu.com/', 'https://passport.baidu.com/v2/?login'),
}
CROPS = {
    '大众点评': ('0.40, 0.28, 0.60, 0.62', '0.71, 0.28, 0.86, 0.48'),
    '企业微信': ('0.40, 0.28, 0.60, 0.62', '0.40, 0.23, 0.60, 0.53'),
    '贴吧': ('0.40, 0.28, 0.60, 0.62', '0.61, 0.27, 0.73, 0.45'),
}


def main():
    s = io.open(SRC, encoding='utf-8', newline='').read()
    crlf = s.count('\r\n') * 2 > s.count('\n')
    print('源文件 CRLF =', crlf)

    # 1) 入口 URL
    for plat, (old, new) in PAGES.items():
        pat = "'%s': '%s'" % (plat, old)
        assert s.count(pat) == 1, 'PAGES %s 命中 %d 次' % (plat, s.count(pat))
        s = s.replace(pat, "'%s': '%s'" % (plat, new), 1)
        print('  PAGES %-8s %s -> %s' % (plat, old, new))

    # 2) 裁剪参数：定位到该平台那一行再替换，避免误伤同值的其他平台
    for plat, (old, new) in CROPS.items():
        pat = re.compile(r"('%s'\s*:\s*\()%s(\))" % (plat, re.escape(old)))
        m = pat.search(s)
        assert m, 'CROP 找不到 %s' % plat
        s = pat.sub(lambda _m: _m.group(1) + new + _m.group(2), s, count=1)
        print('  CROP  %-8s %s -> %s' % (plat, old, new))

    io.open(DST, 'w', encoding='utf-8', newline='').write(s)

    # 复核
    s2 = io.open(DST, encoding='utf-8', newline='').read()
    ok = True
    for plat, (old, new) in PAGES.items():
        c = s2.count("'%s': '%s'" % (plat, new))
        print('  复核 PAGES %-8s 新值=%d 旧值残留=%d' % (plat, c, s2.count("'%s': '%s'" % (plat, old))))
        ok = ok and c == 1
    for plat, (old, new) in CROPS.items():
        c = len(re.findall(r"'%s'\s*:\s*\(%s\)" % (plat, re.escape(new)), s2))
        print('  复核 CROP  %-8s 新值=%d' % (plat, c))
        ok = ok and c == 1
    print('VERDICT =', 'PASS' if ok else 'FAIL')
    assert ok


if __name__ == '__main__':
    main()

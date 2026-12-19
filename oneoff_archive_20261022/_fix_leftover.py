# -*- coding: utf-8 -*-
"""清理 LC-DEL19-1010 的残留：
1) 绑定页 PLATFORM_META（零引用死代码）里的 XIMALAYA / PDD 条目
2) 分发页 DS_GROUPS（被引用，渲染 DS_PLATFORMS）里的 小红书商家号/美拍/多多视频/拼多多
两处文件换行符不同（绑定页 CRLF、分发页 LF），用 Python 精确替换，保持原换行。
"""
import io, re, sys

BIND = 'mod-merchant/src/main/resources/templates/merchant/platform-accounts.html'
DIST = 'mod-merchant/src/main/resources/templates/merchant/ai/distribute.html'


def rd(p):
    s = io.open(p, encoding='utf-8', newline='').read()
    crlf = s.count('\r\n') * 2 > s.count('\n')
    return s, crlf


def wr(p, s, crlf):
    if crlf:
        s = s.replace('\r\n', '\n').replace('\n', '\r\n')
    io.open(p, 'w', encoding='utf-8', newline='').write(s)


def sub1(s, old, new, tag):
    """严格命中 1 次"""
    n = s.count(old)
    if n != 1:
        raise AssertionError('%s 命中 %d 次（应为 1）：%r' % (tag, n, old[:60]))
    return s.replace(old, new, 1)


# ---------- 1. 绑定页 PLATFORM_META ----------
s, crlf = rd(BIND)
print('绑定页 CRLF =', crlf)

# 1a) 音频类最后一条 XIMALAYA（连同上一行 FEISHU 的尾逗号一起处理）
old = (
    "    FEISHU: {name: '\u98de\u4e66', icon: 'bi-chat', color: '#3370ff', cat: 'office', status: 'ready', scan: true},\n"
    "\n"
    "    /* ===== \u97f3\u9891 ===== */\n"
    "    XIMALAYA: {name: '\u559c\u9a6c\u62c9\u96c5', icon: 'bi-headphones', color: '#ff6600', cat: 'audio', status: 'ready', scan: true}\n"
    "};"
)
new = (
    "    FEISHU: {name: '\u98de\u4e66', icon: 'bi-chat', color: '#3370ff', cat: 'office', status: 'ready', scan: true}\n"
    "};"
)
s = sub1(s, old.replace('\n', '\r\n') if crlf else old,
            new.replace('\n', '\r\n') if crlf else new, 'PLATFORM_META.XIMALAYA')

# 1b) 电商类 PDD（拼多多 -> 已改多多视频号，本次已删）
old_pdd = "    PDD: {name: '\u62fc\u591a\u591a', icon: 'bi-cart', color: '#e02e24', cat: 'ecom', status: 'ready', scan: false},\n"
n = s.count(old_pdd.replace('\n', '\r\n') if crlf else old_pdd)
if n == 1:
    s = s.replace(old_pdd.replace('\n', '\r\n') if crlf else old_pdd, '', 1)
    print('   PLATFORM_META.PDD 已删')
elif n == 0:
    print('   PLATFORM_META.PDD 不存在（已删过），跳过')
else:
    raise AssertionError('PDD 命中 %d 次' % n)

wr(BIND, s, crlf)
print('   绑定页 PLATFORM_META 清理完成')

# ---------- 2. 分发页 DS_GROUPS ----------
s, crlf = rd(DIST)
print('分发页 CRLF =', crlf)

DEL_ITEMS = [
    "        ['\u5c0f\u7ea2\u4e66\u5546\u5bb6\u53f7', 'xhs_shop.png', 'video'],",   # XHS_SHOP 小红书商家
    "        ['\u7f8e\u62cd', 'meipai.png', 'video'],",                            # MEIPAI 美拍
    "        ['\u591a\u591a\u89c6\u9891', '', 'video']",                            # DUODUO_VIDEO 多多视频号
    "        ['\u62fc\u591a\u591a', '', ''],",                                      # PDD 拼多多（前身）
]
for item in DEL_ITEMS:
    line = item + '\n'
    line_crlf = item + '\r\n'
    if crlf:
        if s.count(line_crlf) == 1:
            s = s.replace(line_crlf, '', 1)
            print('   DS_GROUPS 已删:', item.strip())
            continue
    if s.count(line) == 1:
        s = s.replace(line, '', 1)
        print('   DS_GROUPS 已删:', item.strip())
    else:
        raise AssertionError('DS_GROUPS 未命中或多次命中: %s' % item)

wr(DIST, s, crlf)

# ---------- 3. 回读校验 ----------
for p, keys in ((BIND, ['\u559c\u9a6c\u62c9\u96c5', 'XIMALAYA']),
                (DIST, ['\u5c0f\u7ea2\u4e66\u5546\u5bb6\u53f7', '\u7f8e\u62cd', '\u591a\u591a\u89c6\u9891', '\u62fc\u591a\u591a'])):
    s2 = io.open(p, encoding='utf-8').read()
    print('%s 残留检查：' % p.split('/')[-1], {k: s2.count(k) for k in keys})

# DS_GROUPS 条目数
s2 = io.open(DIST, encoding='utf-8').read()
m = re.search(r'var DS_GROUPS = \[(.*?)\n\];', s2, re.S)
items = re.findall(r"^\s*\['[^']+', '[^']*', '[^']*'\]", m.group(1), re.M)
print('DS_GROUPS 剩余条目 =', len(items))
print('OK')

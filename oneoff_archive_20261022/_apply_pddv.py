# -*- coding: utf-8 -*-
"""把「拼多多(PDD)」替换为「多多视频号(DUODUO_VIDEO)」——精确块替换，只动必要的行。
涉及：Java 后端(PLATFORMS/SCAN_SUPPORTED/SCAN_BLOCKED/CODE_ALIAS)、
     绑定页与分发页的平台清单行、预览文件（保持同步防生成器漂移）。
每处替换都断言「恰好命中 1 次」，避免误伤。"""
import io
import re


def r(p):
    return io.open(p, encoding='utf-8', newline='').read()


def w(p, s):
    io.open(p, 'w', encoding='utf-8', newline='').write(s)


def apply(path, pairs, label):
    raw = r(path)
    eol = '\r\n' if '\r\n' in raw else '\n'
    s = raw
    for i, (old, new) in enumerate(pairs, 1):
        o = old.replace('\n', eol)
        n = new.replace('\n', eol)
        cnt = s.count(o)
        assert cnt == 1, '%s pair%d 命中 %d 次(应为1)：%r' % (label, i, cnt, old[:60])
        s = s.replace(o, n)
    w(path, s)
    print('OK  %-8s eol=%-4s %d 处替换' % (label, 'CRLF' if eol == '\r\n' else 'LF', len(pairs)))


# ================= A. Java 后端 =================
J = 'mod-merchant/src/main/java/com/lenscabin/merchant/controller/MerchantPlatformAccountController.java'
src = r(J)
EOL_J = '\r\n' if '\r\n' in src else '\n'

# A1 PLATFORMS：CHANNELS 后插入 DUODUO_VIDEO
o = '        put("CHANNELS", "视频号");' + EOL_J
assert src.count(o) == 1, 'A1 CHANNELS 命中 %d 次' % src.count(o)
src = src.replace(o, o + '        put("DUODUO_VIDEO", "多多视频号");' + EOL_J)

# A2 PLATFORMS：删除 PDD
o = '        put("PDD", "拼多多");' + EOL_J
assert src.count(o) == 1, 'A2 PDD 命中 %d 次' % src.count(o)
src = src.replace(o, '')

# A3 SCAN_SUPPORTED：在 CHANNELS 后插入 DUODUO_VIDEO（用正则，不依赖空格数）
pat = re.compile(r'("KUAISHOU",)(\s+)("CHANNELS",)')
assert len(pat.findall(src)) == 1, 'A3 SCAN_SUPPORTED 命中 %d 次' % len(pat.findall(src))
src = pat.sub(lambda m: m.group(1) + m.group(2) + m.group(3) + m.group(2) + '"DUODUO_VIDEO",', src, count=1)

# A4 SCAN_BLOCKED：删除 PDD
o = '"MIAOPAI", "MOMO", "PDD", "QQKD", "TIANYA");'
assert src.count(o) == 1, 'A4 SCAN_BLOCKED 命中 %d 次' % src.count(o)
src = src.replace(o, '"MIAOPAI", "MOMO", "QQKD", "TIANYA");')

# A5 CODE_ALIAS：加 PDD -> DUODUO_VIDEO（兼容库里可能残留的旧编码）
o = '            "TAOBAOLIVE", "TAOBAO_LIVE",' + EOL_J
assert src.count(o) == 1, 'A5 CODE_ALIAS 命中 %d 次' % src.count(o)
src = src.replace(o, o + '            "PDD", "DUODUO_VIDEO",' + EOL_J)
w(J, src)
print('OK  Java     eol=%-4s 5 处替换' % ('CRLF' if EOL_J == '\r\n' else 'LF'))

# ================= B. 绑定页 =================
B = 'mod-merchant/src/main/resources/templates/merchant/platform-accounts.html'
apply(B, [
    ("    ['CHANNELS', '视频号', 'shipinhao.svg', 1, 'video'],\n",
     "    ['CHANNELS', '视频号', 'shipinhao.svg', 1, 'video'],\n"
     "    ['DUODUO_VIDEO', '多多视频号', '', 0, 'video'],\n"),          # 新平台入短视频类
    ("    ['PDD', '拼多多', '', 0, 'ecom'],\n", ''),                     # 移除旧行
    ('const PLATFORM_META = {',
     '/* ⚠️ 已废弃：2026-10-10 起本页改用下方 DS_PA_PLATFORMS + DS_PA_CATS + renderAccounts，\n'
     '   PLATFORM_META / PLATFORM_CATS 零引用，仅作历史留存。\n'
     '   改平台清单请改 DS_PA_PLATFORMS 或总表 _platform_catalog.json，勿改这里。 */\n'
     'const PLATFORM_META = {'),
], '绑定页')

# ================= C. 分发页 =================
D = 'mod-merchant/src/main/resources/templates/merchant/ai/distribute.html'
apply(D, [
    ("    ['CHANNELS', '视频号', 'shipinhao.svg', 1, 'video'],\n",
     "    ['CHANNELS', '视频号', 'shipinhao.svg', 1, 'video'],\n"
     "    ['DUODUO_VIDEO', '多多视频号', '', 0, 'video'],\n"),
    ("    ['PDD', '拼多多', '', 0, 'ecom'],\n", ''),
], '分发页')

# ================= D. 预览文件（与分发页保持一致，防生成器漂移）=================
P = '_preview_distribute_catalog.html'
apply(P, [
    ("    ['CHANNELS', '视频号', 'shipinhao.svg', 1, 'video'],\n",
     "    ['CHANNELS', '视频号', 'shipinhao.svg', 1, 'video'],\n"
     "    ['DUODUO_VIDEO', '多多视频号', '', 0, 'video'],\n"),
    ("    ['PDD', '拼多多', '', 0, 'ecom'],\n", ''),
], '预览文件')

print('\n全部完成')

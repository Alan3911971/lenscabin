# -*- coding: utf-8 -*-
"""删除 19 个平台（用户 2026-10-10 21:12 指令：喜马拉雅/QQ看点/探探/小红书商家/快手小店/
抖音小店/天涯社区/绿洲/InfoQ/美拍/秒拍/抖音火山版/火山引擎/多多视频号 + 5 个直播）。

按唯一数据源原则，四处同步删除：
  ① 总表 _platform_catalog.json
  ② Java MerchantPlatformAccountController（PLATFORMS / SCAN_SUPPORTED / SCAN_BLOCKED / CODE_ALIAS）
  ③ 绑定页 platform-accounts.html（DS_PA_PLATFORMS + 已废弃死代码 PLATFORM_META + DS_PA_CATS）
  ④ 分发页 distribute.html（DS_PA_PLATFORMS）

删除后：55 → 36 个平台；SCAN_SUPPORTED 47 → 35；SCAN_BLOCKED 8 → 1（只剩 MOMO 陌陌）；
分类 8 → 6（直播 live 与音频 audio 两类被删空）。

用法：python _del_platforms.py [--dry]
"""
import io
import json
import os
import re
import sys

# (code, 中文名)
DEL = [
    ('DUODUO_VIDEO', '多多视频号'),
    ('HUOSHAN', '火山引擎'),
    ('HUOSHAN_APP', '抖音火山版'),
    ('MIAOPAI', '秒拍'),
    ('MEIPAI', '美拍'),
    ('INFOQ', 'InfoQ'),
    ('TIANYA', '天涯社区'),
    ('OASIS', '绿洲'),
    ('DOUYIN_SHOP', '抖音小店'),
    ('KS_SHOP', '快手小店'),
    ('XHS_SHOP', '小红书商家'),
    ('HUYA', '虎牙直播'),
    ('DOUYU', '斗鱼直播'),
    ('QQ_LIVE', '企鹅直播'),
    ('YY_LIVE', 'YY直播'),
    ('HUAJIAO', '花椒直播'),
    ('TANTAN', '探探'),
    ('QQKD', 'QQ看点'),
    ('XIMALAYA', '喜马拉雅'),
]
CODES = set(c for c, _ in DEL)
NAMES = set(n for _, n in DEL)

# 指向已删平台的别名，一并删（否则会指向不存在的 code）
DEL_ALIAS = {'DUODUO_VIDEO', 'DOUYIN_SHOP', 'KS_SHOP', 'XHS_SHOP', 'QQKD'}
DEL_CATS = {'live', 'audio'}   # 这两个分类被删空

CATALOG = '_platform_catalog.json'
JAVA = 'mod-merchant/src/main/java/com/lenscabin/merchant/controller/MerchantPlatformAccountController.java'
BIND = 'mod-merchant/src/main/resources/templates/merchant/platform-accounts.html'
DIST = 'mod-merchant/src/main/resources/templates/merchant/ai/distribute.html'

DRY = '--dry' in sys.argv


def rd(p):
    raw = io.open(p, encoding='utf-8', newline='').read()
    return raw.replace('\r\n', '\n'), (raw.count('\r\n') * 2 > raw.count('\n'))


def wr(p, text, crlf):
    if DRY:
        print('   [dry] would write %s (%d bytes)' % (p, len(text)))
        return
    if crlf:
        text = text.replace('\n', '\r\n')
    io.open(p, 'w', encoding='utf-8', newline='').write(text)


# ---------------------------------------------------------------- ① 总表
def do_catalog():
    d = json.load(io.open(CATALOG, encoding='utf-8'))
    before = sum(len(c['platforms']) for c in d['categories'])
    cats = []
    for c in d['categories']:
        keep = [p for p in c['platforms'] if p['name'] not in NAMES]
        if not keep:
            print('   分类「%s(%s)」被删空 → 整类移除' % (c['name'], c['id']))
            continue
        c['platforms'] = keep
        cats.append(c)
    d['categories'] = cats
    after = sum(len(c['platforms']) for c in d['categories'])
    print('   总表 %d → %d（分类 %d 个）' % (before, after, len(cats)))
    assert after == 36, '总表剩余 %d，应为 36' % after
    if not DRY:
        # 备份
        io.open(CATALOG + '.bak-del19', 'w', encoding='utf-8').write(
            io.open(CATALOG, encoding='utf-8').read())
        json.dump(d, io.open(CATALOG, 'w', encoding='utf-8'), ensure_ascii=False, indent=2)
    return after


# ---------------------------------------------------------------- ② Java
def _rewrite_set_block(s, var, per_line=6):
    """把 `Set<String> VAR = java.util.Set.of( ... );` 里的 code 过滤后整体重写。

    为什么不逐条正则删：SCAN_* 和 CODE_ALIAS 里的字符串长得一样，
    宽正则 '\"DUODUO_VIDEO\",' 会把 CODE_ALIAS 的 '\"PDD\", \"DUODUO_VIDEO\",' 一起咬掉（实测已踩）。
    整块抠出来重写最干净，也顺带避免删完留下 '\"X\", );' 这种尾逗号编译错误。
    """
    pat = re.compile(r'(Set<String> %s = java\.util\.Set\.of\(\s*)(.*?)(\s*\);)' % var, re.S)
    m = pat.search(s)
    assert m, '没找到 %s 定义块' % var
    codes = re.findall(r'"([A-Z_0-9]+)"', m.group(2))
    keep = [c for c in codes if c not in CODES]
    assert keep, '%s 删空了（Set.of() 不允许空参，会编译失败）' % var
    rows = []
    for i in range(0, len(keep), per_line):
        rows.append('            ' + ', '.join('"%s"' % c for c in keep[i:i + per_line]))
    newblock = '\n' + ',\n'.join(rows) + '\n        '
    s = s[:m.start(2)] + newblock + s[m.end(2):]
    return s, len(codes), len(keep)


def do_java():
    s, crlf = rd(JAVA)
    # PLATFORMS: put("CODE", "名字");
    n1 = 0
    for code, name in DEL:
        pat = re.compile(r'^[ \t]*put\("%s",\s*"%s"\);[ \t]*\n' % (code, re.escape(name)), re.M)
        s, k = pat.subn('', s)
        if k != 1:
            raise AssertionError('PLATFORMS 删除 %s 命中 %d 次（应为 1）' % (code, k))
        n1 += k
    # SCAN_SUPPORTED / SCAN_BLOCKED：整块重写
    s, b1, a1 = _rewrite_set_block(s, 'SCAN_SUPPORTED')
    s, b2, a2 = _rewrite_set_block(s, 'SCAN_BLOCKED')
    # CODE_ALIAS：删指向已删 code 的别名行（放在 SCAN 之后，此时它还是原样）
    n3 = 0
    m = re.search(r'(CODE_ALIAS = Map\.of\(\s*)(.*?)(\s*\);)', s, re.S)
    assert m, '没找到 CODE_ALIAS 块'
    lines = [l for l in m.group(2).split('\n') if l.strip()]
    keep_lines = []
    for l in lines:
        tgt = re.search(r'"([A-Z_0-9]+)",?\s*$', l.strip())
        if tgt and tgt.group(1) in DEL_ALIAS:
            n3 += 1
            continue
        keep_lines.append(l)
    assert keep_lines, 'CODE_ALIAS 被删空（Map.of() 不允许空参）'
    # 最后一行去掉尾逗号
    keep_lines[-1] = keep_lines[-1].rstrip().rstrip(',')
    s = s[:m.start(2)] + '\n'.join(keep_lines) + '\n    ' + s[m.end(2):]
    print('   PLATFORMS 删 %d 条 | SCAN_SUPPORTED %d→%d | SCAN_BLOCKED %d→%d | CODE_ALIAS 删 %d 条'
          % (n1, b1, a1, b2, a2, n3))
    assert a1 == 35, 'SCAN_SUPPORTED 剩余 %d，应为 35' % a1
    assert a2 == 1, 'SCAN_BLOCKED 剩余 %d，应为 1' % a2
    wr(JAVA, s, crlf)
    # 校验
    plats = len(re.findall(r'^\s*put\("', s, re.M))
    print('   PLATFORMS 剩余 =', plats)
    assert plats == 36, 'PLATFORMS 剩余 %d，应为 36' % plats
    return plats


# ---------------------------------------------------------------- ③④ 前端
def do_html(p, with_meta):
    s, crlf = rd(p)
    n = 0
    for code in sorted(CODES):
        pat = re.compile(r"^\s*\['%s',[^\n]*\]\,\s*\n" % code, re.M)
        s, k = pat.subn('', s)
        if k != 1:
            raise AssertionError('%s 清单行 %s 命中 %d 次（应为 1）' % (p, code, k))
        n += k
    nm = 0
    if with_meta:
        for code in sorted(CODES):
            pat = re.compile(r"^\s*%s:\s*\{name:[^\n]*\},\s*\n" % code, re.M)
            s, k = pat.subn('', s)
            if k:
                nm += k
        # 删空分类
        for cid in sorted(DEL_CATS):
            pat = re.compile(r"^\s*\{id:'%s',[^\n]*\},\s*\n" % cid, re.M)
            s, k = pat.subn('', s)
            if k:
                nm += k
            # PLATFORM_META 里的分组注释（死代码注释，不影响功能，顺手清）
        print('   %s: 清单删 %d 条 / 死代码+分类删 %d 处' % (os.path.basename(p), n, nm))
    else:
        print('   %s: 清单删 %d 条' % (os.path.basename(p), n))
    # 分发页是否也有 DS_PA_CATS？有就一并删空分类
    for cid in sorted(DEL_CATS):
        pat = re.compile(r"^\s*\{id:'%s',[^\n]*\},\s*\n" % cid, re.M)
        s, k = pat.subn('', s)
        if k:
            print('   %s: 分类 %s 删 %d 处' % (os.path.basename(p), cid, k))
    wr(p, s, crlf)
    # 只数「5 元素平台清单行」，别把分发页另一组海外平台清单（3 元素）数进来
    left = len(re.findall(r"^\s*\['[A-Z_0-9]+', '[^']*', '[^']*', [01], '[a-z]+'\],?\s*$", s, re.M))
    print('   清单剩余 =', left)
    assert left == 36, '%s 清单剩余 %d，应为 36' % (p, left)
    return left


if __name__ == '__main__':
    print('== ① 总表 ==')
    do_catalog()
    print('== ② Java ==')
    do_java()
    print('== ③ 绑定页 ==')
    do_html(BIND, True)
    print('== ④ 分发页 ==')
    do_html(DIST, False)
    print('DONE', '(dry run)' if DRY else '')

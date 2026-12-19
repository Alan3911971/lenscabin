# -*- coding: utf-8 -*-
"""逐页对照：原 wxml 的静态文案 → 预览对应页面里有没有。列出缺失项。"""
import io, os, re, json

MINI = 'lenscabin-miniapp/pages'
HTML = '_miniapp_redesign_preview.html'

PREV = io.open(HTML, encoding='utf-8').read()
# 用户 2026-10-21 拍板：文案统一为「AI眼镜试戴邀请码」，旧 wxml 里的「AI试戴邀请码」按新文案对照
PREV = PREV.replace('AI眼镜试戴邀请码', 'AI试戴邀请码').replace('AI 眼镜试戴邀请码', 'AI试戴邀请码')


def pg_block(pid):
    """取出预览里某个 .pg 的区间文本"""
    i = PREV.find('id="pg-%s"' % pid)
    if i < 0:
        return ''
    i = PREV.rfind('<div', 0, i)
    j = PREV.find('<div class="pg" id="pg-', i + 10)
    if j < 0:
        j = PREV.find('<!-- tabbar（移出滚动容器', i)
    return PREV[i:j]


def texts_from(wxml):
    """从 wxml 抽静态文案：中文串(>=4) 与全大写英文标签"""
    cn, en = set(), set()
    for m in re.finditer(r'>([^<>{}]{2,60})<', wxml):
        t = m.group(1).strip()
        if not t:
            continue
        if re.search(r'[\u4e00-\u9fa5]', t):
            if len(t) >= 4 and '%' not in t:
                cn.add(t)
        else:
            t2 = t.strip()
            if t2 and t2.upper() == t2 and re.match(r'^[A-Z0-9·\.\s\-/]{2,24}$', t2):
                en.add(t2)
    return cn, en


# 页面 id ↔ 目录
PAIRS = [('index', 'index'), ('products', 'products'), ('tryon', 'tryon'), ('cart', 'cart'), ('user', 'user'),
         ('detail', 'detail'), ('order', 'order'), ('orders', 'orders'), ('order-detail', 'order-detail'),
         ('address', 'address'), ('favorite', 'favorite'), ('refund', 'refund'),
         ('trecord', 'tryon-record'), ('scan', 'scan-tryon'), ('login', 'login'), ('member', 'member'),
         ('points', 'points'), ('coupon', 'coupon'), ('wallet', 'wallet-detail'), ('recharge', 'recharge'),
         ('help', 'help'), ('cs', 'customer-service'), ('fission', 'fission'), ('zhiyu', 'zhiyu-promo'),
         ('kiosk', 'kiosk-confirm')]

# 噪声：加载态 / 空状态 / 条件隐藏态，预览用有数据态或不需要渲染
NOISE = ('加载中', '正在加载', '暂无', '加载失败', '请稍候', '二维码生成中', '网络连接异常',
         '客服暂时无法连接', '请先登录', '暂不可进入', '去登录', '请先', '重试', '加载中...')

report = {}
for pid, d in PAIRS:
    path = os.path.join(MINI, d, d + '.wxml')
    if not os.path.exists(path):
        path = os.path.join(MINI, d, 'index.wxml')
    if not os.path.exists(path):
        report[pid] = ('NOFILE', [], [])
        continue
    w = io.open(path, encoding='utf-8').read()
    cn, en = texts_from(w)
    blk = pg_block(pid)
    miss_cn = sorted([t for t in cn if t not in blk and not any(k in t for k in NOISE)])
    miss_en = sorted([t for t in en if t not in blk])
    report[pid] = ('OK', miss_cn, miss_en)

print('=' * 66)
for pid, d in PAIRS:
    st, mc, me = report[pid]
    if st != 'OK':
        print('%-14s 源文件缺失 %s' % (pid, st)); continue
    if not mc and not me:
        print('%-14s 全部命中' % pid)
    else:
        print('%-14s 缺失 %d 条中文 / %d 条英文' % (pid, len(mc), len(me)))
        for t in mc[:16]:
            print('      - ' + t)
        for t in me[:10]:
            print('      * ' + t)
print('=' * 66)

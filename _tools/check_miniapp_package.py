#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""小程序包体自检关卡（2026-11-18 新增）。

为什么要有这个脚本：2026-11-17 我上传的 1.0.106 开发包，源目录里有 233 个文件，
其中 26 个 .bak、9 个 .sql（含生产库排查脚本）、46 个 .txt、15 个顶层 .py，
还有 custom-tab-bar.bak-* / custom-tab-bar-hidden-test 残留目录。
更严重的是 app.json 丢了 "custom": true 且 custom-tab-bar/ 目录不存在，
导致「AI试戴」tab 在后台开关关闭时仍然常驻 —— 用户质问「后台关闭了怎么给打开了」。
根因是没有任何「上传前包体断言」，靠人眼看包。

用法：
    python _tools/check_miniapp_package.py <小程序目录>
    python _tools/check_miniapp_package.py <小程序目录> --variant douyin

退出码：0 = 全部通过；非 0 = 有违规项（逐条打印）。
关卡位置：同步到服务器之后、ci.upload / ci.preview 之前 —— 服务器快照才是真正被打进包的那份。
"""
import json
import os
import sys

# 白名单必需项
TOP_FILES = ['app.js', 'app.json', 'app.wxss',
              'project.config.json', 'project.private.config.json', 'sitemap.json']
REQUIRED_DIRS = ['pages', 'images', 'utils']

# tabBar 组件四件（微信端 wxml/wxss；抖音端 ttml/ttss）
TABBAR_FILES = {
    'wechat': ['custom-tab-bar/index.js', 'custom-tab-bar/index.json',
               'custom-tab-bar/index.wxml', 'custom-tab-bar/index.wxss'],
    'douyin': ['custom-tab-bar/index.js', 'custom-tab-bar/index.json',
               'custom-tab-bar/index.ttml', 'custom-tab-bar/index.ttss'],
}

# 绝对不能进包的垃圾（扩展名 / 目录名）
BAD_EXTS = ('.sql', '.log', '.bak', '.out')
BAD_NAMES = ('custom-tab-bar-hidden-test', 'upload_history.log')
TAB_PAGES = ['index', 'products', 'tryon', 'cart', 'user']


def check(root, variant='wechat'):
    errs = []
    warns = []

    # ── 1. app.json：custom 必须为 true，list 必须仍是 5 项且含 tryon ──
    app_json = os.path.join(root, 'app.json')
    if not os.path.isfile(app_json):
        return ['[致命] 找不到 app.json：%s' % app_json]
    with open(app_json, encoding='utf-8-sig') as f:
        try:
            app = json.load(f)
        except Exception as e:
            return ['[致命] app.json 解析失败：%s' % e]
    tb = app.get('tabBar') or {}
    if tb.get('custom') is not True:
        errs.append("[致命] app.json 的 tabBar.custom 不是 true（当前=%r）"
                    " ⇒ 原生 tabBar 无法按开关隐藏「AI试戴」入口" % tb.get('custom'))
    lst = tb.get('list') or []
    if len(lst) != 5:
        errs.append('[致命] tabBar.list 应为 5 项，实际 %d 项（9 处 wx.switchTab 依赖 tryon 是 tab 页）' % len(lst))
    if not any(i.get('pagePath') == 'pages/tryon/tryon' for i in lst):
        errs.append('[致命] tabBar.list 里没有 pages/tryon/tryon —— switchTab 跳转会失败')

    # ── 2. 顶层必需文件 ──
    for f in TOP_FILES:
        if not os.path.isfile(os.path.join(root, f)):
            errs.append('[致命] 缺顶层文件 %s' % f)

    # ── 3. 必需目录 ──
    for d in REQUIRED_DIRS:
        if not os.path.isdir(os.path.join(root, d)):
            errs.append('[致命] 缺目录 %s' % d)

    # ── 4. 自定义 tabBar 四件齐全 ──
    for f in TABBAR_FILES[variant]:
        if not os.path.isfile(os.path.join(root, f)):
            errs.append('[致命] 缺自定义 tabBar 文件 %s' % f)

    # ── 5. 递归扫垃圾文件 ──
    for dirpath, dirnames, filenames in os.walk(root):
        for dn in list(dirnames):
            if dn in BAD_NAMES or dn.startswith('custom-tab-bar.bak'):
                errs.append('[垃圾] 残留目录进包了：%s'
                            % os.path.relpath(os.path.join(dirpath, dn), root))
        for fn in filenames:
            if fn in BAD_NAMES or fn.startswith('custom-tab-bar.bak'):
                errs.append('[垃圾] 残留文件进包了：%s'
                            % os.path.relpath(os.path.join(dirpath, fn), root))
            if fn.lower().endswith(BAD_EXTS):
                errs.append('[垃圾] 不该进包的文件：%s'
                            % os.path.relpath(os.path.join(dirpath, fn), root))
            if fn.lower().endswith('.py') and dirpath == root:
                errs.append('[垃圾] 顶层脚本不该进包：%s' % fn)

    # ── 6. 5 个 tab 页的底部留白（自定义 tabBar 是 fixed，不预留空间）──
    ext = 'wxss' if variant == 'wechat' else 'ttss'
    for p in TAB_PAGES:
        f = os.path.join(root, 'pages', p, '%s.%s' % (p, ext))
        if not os.path.isfile(f):
            warns.append('[提示] 找不到 %s，跳过留白检查' % os.path.relpath(f, root))
            continue
        with open(f, encoding='utf-8-sig') as fh:
            txt = fh.read()
        if 'padding-bottom' not in txt:
            errs.append('[致命] %s 的 .page 没有 padding-bottom —— 自定义底栏会盖住内容'
                        % os.path.relpath(f, root))
        elif 'safe-area-inset-bottom' not in txt:
            errs.append('[致命] %s 的 padding-bottom 未含 safe-area-inset-bottom'
                        % os.path.relpath(f, root))

    # ── 7. 守卫不得兜底读缓存（缓存可能残留脏真值导致守卫放行）──
    app_js = os.path.join(root, 'app.js')
    if os.path.isfile(app_js):
        with open(app_js, encoding='utf-8-sig') as f:
            txt = f.read()
        if "Object.assign({}, cached, { aiTryon: false })" not in txt:
            errs.append('[致命] app.js 的缓存覆盖处没有把 aiTryon 强制 false —— '
                        '缓存残留会让「AI试戴」入口先出现再消失')
    tryon_js = os.path.join(root, 'pages', 'tryon', 'tryon.js')
    if os.path.isfile(tryon_js):
        with open(tryon_js, encoding='utf-8-sig') as f:
            txt = f.read()
        if "getStorageSync('featureFlags')" in txt:
            errs.append('[致命] tryon.js 的守卫仍兜底读 featureFlags 缓存 —— '
                        '脏缓存会让关闭态被放行')

    return errs, warns


def main():
    args = [a for a in sys.argv[1:] if not a.startswith('--')]
    variant = 'douyin' if '--variant' in sys.argv and 'douyin' in sys.argv else 'wechat'
    if not args:
        print(__doc__)
        return 2
    root = args[0]
    if not os.path.isdir(root):
        print('[致命] 目录不存在：%s' % root)
        return 2

    errs, warns = check(root, variant)
    for w in warns:
        print(w)
    if errs:
        print('=== 包体自检 FAILED（%d 项）===' % len(errs))
        for e in errs:
            print('  ' + e)
        return 1
    total = sum(len(f) for _, _, f in os.walk(root))
    print('=== 包体自检 PASSED（%s 变体，%d 个文件）===' % (variant, total))
    return 0


if __name__ == '__main__':
    sys.exit(main())

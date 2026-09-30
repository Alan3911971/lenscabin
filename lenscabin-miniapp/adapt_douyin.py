# -*- coding: utf-8 -*-
"""微信小程序 -> 抖音小程序 批量适配：
1. 扩展名 .wxml->.ttml / .wxss->.ttss / app.wxss->app.ttss
2. JS: wx. -> tt.
3. TTML: wx: -> tt:
4. app.json 去除微信特有字段
"""
import os, io, json, re

dst = r'D:\workspace-java\lenscabin-platform\douyin-miniapp'

def read(p):
    with io.open(p, 'r', encoding='utf-8-sig') as f:
        return f.read()

def write(p, s):
    with io.open(p, 'w', encoding='utf-8') as f:
        f.write(s)

# ---------- 1. 重命名扩展名 ----------
renamed = []
for root, dirs, files in os.walk(dst):
    for f in files:
        fp = os.path.join(root, f)
        if f.endswith('.wxml'):
            np_ = fp[:-5] + '.ttml'
            os.rename(fp, np_); renamed.append(f + ' -> ' + os.path.basename(np_))
        elif f.endswith('.wxss'):
            np_ = fp[:-5] + '.ttss'
            os.rename(fp, np_); renamed.append(f + ' -> ' + os.path.basename(np_))
# 根 app.wxss
aw = os.path.join(dst, 'app.wxss')
if os.path.exists(aw):
    os.rename(aw, os.path.join(dst, 'app.ttss'))
    renamed.append('app.wxss -> app.ttss')
print('RENAMED', len(renamed))

# ---------- 2. 内容替换 ----------
js_repl = tt_repl = 0
for root, dirs, files in os.walk(dst):
    for f in files:
        fp = os.path.join(root, f)
        try:
            if f.endswith('.js'):
                s = read(fp)
                n = s.count('wx.')
                if n:
                    s = s.replace('wx.', 'tt.')
                    write(fp, s); js_repl += n
            elif f.endswith('.ttml'):
                s = read(fp)
                n = s.count('wx:')
                if n:
                    s = s.replace('wx:', 'tt:')
                    write(fp, s); tt_repl += n
        except Exception as e:
            print('SKIP', fp, e)
print('JS wx.->tt.', js_repl, '| TTML wx:->tt:', tt_repl)

# ---------- 3. app.json 适配 ----------
ap = os.path.join(dst, 'app.json')
d = json.loads(read(ap))
# 删除微信特有字段
for k in ['style', 'sitemapLocation', 'lazyCodeLoading', 'usingComponents']:
    if k in d:
        del d[k]
# 抖音 tabBar 原生配置兼容（保留）
write(ap, json.dumps(d, ensure_ascii=False, indent=2))
print('app.json adapted:', list(d.keys()))

# ---------- 4. project.config.json 抖音格式 ----------
pc = os.path.join(dst, 'project.config.json')
proj = {
    "appid": "tt4b7c3dc1d5044bf901",
    "projectname": "douyin-miniapp",
    "description": "LensCabin 试镜舱 - 抖音小程序（按微信小程序标准开发）",
    "setting": {
        "es6": True,
        "minified": True,
        "urlCheck": False,
        "postcss": True,
        "minifyWXSS": True,
        "minifyWXML": True,
        "compileHotReLoad": True,
        "uploadWithSourceMap": True
    },
    "compileType": "miniprogram",
    "condition": {}
}
write(pc, json.dumps(proj, ensure_ascii=False, indent=2))
print('project.config.json written')

# ---------- 5. 残留检查 ----------
print('--- remaining chooseAvatar/nickname/getUserProfile refs ---')
for root, dirs, files in os.walk(dst):
    for f in files:
        if f.endswith(('.js', '.ttml')):
            fp = os.path.join(root, f)
            s = read(fp)
            for kw in ['chooseAvatar', 'nickname', 'getUserProfile', 'wx.']:
                if kw in s:
                    print(kw, '->', fp.replace(dst, ''))
print('DONE')

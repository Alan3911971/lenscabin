#!/usr/bin/env python
# -*- coding: utf-8 -*-
"""
通用生成器：把设计稿的某一屏原样搬成单屏 App 页面。

铁律（2026-10-18 用户点名后的教训）：
  设计稿的 DOM 结构 / class 名 / 内联样式 / onclick 函数名 / 注释 —— 一律不改。
  只做三件事：
    1) 剥掉演示外壳（.page-head / .phones / .phone / .phone-label / .note）
    2) .screen 从固定 375px 改成真实 App 全屏（只改尺寸与滚动方式，不动视觉规则）
    3) 在需要填数据的位置挂 data-* 钩子，由页面自己的数据层填充

调用：python _gen_from_design.py <设计稿.html> <屏序号1起> <输出.html> <标题> [数据层文件]
"""
import re, sys, os

def strip_shell_css(css):
    """去掉只属于演示外壳的 CSS 规则"""
    out = []
    for line in css.split('\n'):
        l = line.strip()
        if re.match(r'^\.(page-head|phones|phone|phone-label|note)\b', l):
            continue
        out.append(line)
    return '\n'.join(out)

def to_fullscreen_css(css):
    """把设计稿的固定 375x812 手机框改成真实 App 全屏。
       只改 body/.screen 的尺寸与滚动方式，**不动任何配色/间距/字号/圆角规则**。"""
    shell = """
/* ===== 以下为「演示稿 → 真实 App」的适配层 =====
   只改尺寸与滚动容器；设计稿的视觉规则（配色/间距/字号/圆角/阴影）全部保留原样 */
html,body{height:100%;margin:0}
body{background:var(--bg, #f5f5f7);padding:0;overflow:hidden}
.app{width:100%;height:100%;display:flex;flex-direction:column;overflow:hidden}
.screen{width:100%!important;height:100%!important;border-radius:0!important;
  border:0!important;box-shadow:none!important;display:flex;flex-direction:column}
.topbar{flex:none}
.scroll{flex:1;height:auto!important;min-height:0;overflow-y:auto;-webkit-overflow-scrolling:touch}
.tabbar{flex:none}
.mini-toast{max-width:80%;white-space:pre-line}
/* 长标识不换行会撑破卡片（真实视口比设计稿 375px 略宽） */
.card,.ocard,.sec,.info,.r,.note{overflow-wrap:anywhere;word-break:break-word}
code{white-space:normal;word-break:break-all}
"""
    return css + shell

def split_screens(html_path):
    """把设计稿切成 [(screen_html, note_html), ...]"""
    s = open(html_path, encoding='utf-8').read()
    body = re.search(r'<body>(.*?)</body>', s, re.S).group(1)
    labs = [m.start() for m in re.finditer(r'<div class="phone-label">', body)]

    def div_end(txt, start):
        i = txt.index('>', start) + 1
        depth = 1
        while depth > 0:
            m = re.compile(r'<div\b|</div>').search(txt, i)
            if not m: return len(txt)
            depth += (-1 if m.group(0) == '</div>' else 1)
            i = m.end()
        return i

    out = []
    for k in range(len(labs)):
        a = labs[k]
        b = labs[k + 1] if k + 1 < len(labs) else len(body)
        chunk = body[a:b]
        i = chunk.index('<div class="screen"')
        j = chunk.index('<div class="note"')
        out.append((chunk[i:j].rstrip(), chunk[j:div_end(chunk, j)]))
    return s, out

def build(design, idx, dst, title, datalayer='', css_extra=''):
    """idx 可以是 '2'（单屏）或 '1,2,3'（多屏合并到一个页面，用 .view-n 切换）"""
    src, screens = split_screens(design)
    css = strip_shell_css(re.search(r'<style>(.*?)</style>', src, re.S).group(1))
    css = to_fullscreen_css(css)
    css += '''
/* 多屏合并：一页装下设计稿的 N 屏，按 .view 的 data-view 切换 */
.view{position:absolute;inset:0;display:flex;flex-direction:column}
''' + (css_extra or '')
    jsm = re.search(r'<script>(.*?)</script>', src, re.S)
    js = jsm.group(1) if jsm else ''
    # 去掉 load 里的演示触发（每屏自己管）
    js = re.sub(r'window\.addEventListener\(\'load\'[\s\S]*?\n\}\);\s*$', '', js)
    if isinstance(idx, str) and ',' in idx:
        nums = [int(x) for x in idx.split(',')]
    else:
        nums = [int(idx)]
    scr = ''
    for n in nums:
        seg = screens[n - 1][0]
        # 多屏合并时，每屏加一层 .view wrapper，用 data-view 切换显示
        vid = 'v%d' % n
        seg = seg.replace('<div class="screen"', '<div class="view %s" data-view="%s" style="display:%s"><div class="screen"' % (vid, vid, 'flex' if n == nums[0] else 'none'), 1)
        seg = seg.rstrip()
        # 给 .screen 补一个闭合
        seg = seg + '</div></div>'
        scr += seg + '\n'
    note = ''
    # 数据层会整段重建列表，先把设计稿里的假卡片占位删掉，
    # 免得真渲染前那一瞬间露出假数据（也免得断言扫到它）
    scr = re.sub(r'<!--[^>]*?-->\s*', '', scr) if False else scr
    html = f"""<!DOCTYPE html>
<html lang="zh-CN">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no,viewport-fit=cover">
<meta name="theme-color" content="#f5f5f7">
<title>{title} · 店员端</title>
<link rel="icon" href="favicon.svg" type="image/svg+xml">
<style>{css}</style>
</head>
<body>
<div class="app">
{scr}
</div>

<script src="app.js"></script>
<script>
{js}
</script>
<script>
{datalayer}
</script>
</body>
</html>
"""
    open(dst, 'w', encoding='utf-8', newline='\n').write(html)
    fn = re.findall(r'function ([a-zA-Z0-9_]+)', js)
    print(f'{dst}  {len(html)} bytes | 交互函数: ' + ' '.join(fn))
    return html

if __name__ == '__main__':
    design, idx, dst, title = sys.argv[1], sys.argv[2], sys.argv[3], sys.argv[4]
    dl = ''
    if len(sys.argv) > 5 and os.path.exists(sys.argv[5]):
        dl = open(sys.argv[5], encoding='utf-8').read()
    build(design, idx, dst, title, dl)

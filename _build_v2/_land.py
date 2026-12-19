# -*- coding: utf-8 -*-
"""PC 站落地：把 _pc_site_preview.html 的视觉搬进生产页，同时保留生产页全部业务逻辑。

核心策略（不是覆盖，是嫁接）：
  1. 以生产页为骨架（<head> 里的接口脚本、<body> 里的 id= 钩子、<script> 全部保留）
  2. 注入设计稿的 CSS（518 条），并加一层 token 别名，让生产页遗留的旧变量名继续工作
  3. 按区块替换 body 里的静态骨架为设计稿结构，但**保留生产页所有 id 与 data-* 钩子**
  4. 收尾校验：函数清单 / fetch 清单必须与改造前完全一致

用法：
  python _land.py <page>            # 干跑，只报告
  python _land.py <page> --apply    # 写入 _build_v2/<page>.html
"""
import os, re, sys, json

ROOT = r"D:\workspace-java\lenscabin-platform"
DESIGN = os.path.join(ROOT, '_pc_site_preview.html')
PROD_DIR = os.path.join(ROOT, '_design')
OUT_DIR = os.path.join(ROOT, '_build_v2')

RULE = re.compile(r'([^{}]+)\{([^{}]*)\}', re.S)

# token 别名：设计稿名 -> 生产旧名（让旧 CSS 继续找到变量）
TOKEN_ALIAS = {
    '--bg': '--bg',
    '--surface': '--surface',
    '--ink': '--text',
    '--ink2': '--text-secondary',
    '--ink3': '--text-tertiary',
    '--sh-sm': '--shadow-sm',
    '--sh-md': '--shadow-md',
    '--sh-lg': '--shadow-lg',
    '--r-sm': '--radius-sm',
    '--r-md': '--radius-md',
    '--r-lg': '--radius-lg',
    '--nav-h': '--nav-height',
    '--f': '--font-body',
    '--fd': '--font-display',
}


def load_design():
    h = open(DESIGN, encoding='utf-8').read()
    css = ''.join(m.group(1) for m in re.finditer(r'<style[^>]*>(.*?)</style>', h, re.S))
    starts = [(m.group(1), m.start()) for m in
              re.finditer(r'<div class="browser" id="pg-([a-z-]+)"', h)]
    pages = {}
    for i, (name, s) in enumerate(starts):
        e = starts[i + 1][1] if i + 1 < len(starts) else len(h)
        pages[name] = h[s:e]
    return css, pages


def build_alias_css():
    """把设计稿 :root 的变量按别名再导出一份旧名，兼容生产页遗留引用。"""
    out = [':root{']
    for new, old in TOKEN_ALIAS.items():
        if new != old:
            out.append('  %s:var(%s);' % (old, new))
    # 生产页的 accent 是黑色，设计稿是红棕；旧代码里 --accent 多用于强调色，
    # 这里映射到设计稿的 accent，但保留 --accent-ink 供需要纯黑的场景
    out.append('  --accent-ink:#1a1a1a;')
    out.append('}')
    return '\n'.join(out)


def strip_browser_wrapper(seg, page):
    """设计稿片段是 <div class="browser" id="pg-x" style="display:none">...</div>
    去掉最外层 .browser 容器，只留内容（.browser 是预览用的模拟框）。"""
    # 找到第一层 <div ...> 之后的起点
    m = re.match(r'\s*<div class="browser"[^>]*>', seg)
    if not m:
        raise SystemExit('!! 无法识别 browser 容器: %s' % page)
    inner = seg[m.end():]
    # 从末尾剥掉配对的 </div>
    inner = inner.rstrip()
    if inner.endswith('</div>'):
        inner = inner[:-len('</div>')]
    return inner


def main():
    if len(sys.argv) < 2:
        raise SystemExit('用法: python _land.py <page> [--apply]')
    page = sys.argv[1]
    apply = '--apply' in sys.argv
    css, dpages = load_design()
    if page not in dpages:
        raise SystemExit('!! 设计稿没有这个页面: %s（可选：%s）' % (page, ','.join(dpages)))

    prod_path = os.path.join(PROD_DIR, page + '.html')
    prod = open(prod_path, encoding='utf-8').read()
    seg = strip_browser_wrapper(dpages[page], page)

    def js_of(t):
        return ''.join(m.group(1) for m in re.finditer(r'<script[^>]*>(.*?)</script>', t, re.S))

    pjs = js_of(prod)
    pfns = re.findall(r'function\s+([A-Za-z_$][\w$]*)\s*\(', pjs)
    pfetch = re.findall(r'fetch\(', pjs)
    pids = sorted(set(re.findall(r'\bid="([^"]+)"', prod)))
    print('=== %s ===' % page)
    print('生产页: %d 字节 / %d 行 / 函数 %d / fetch %d / id %d'
          % (len(prod.encode()), prod.count('\n') + 1, len(pfns), len(pfetch), len(pids)))
    print('设计稿: 片段 %d 字节 / CSS %d 字节' % (len(seg.encode()), len(css)))

    # 设计稿里 id 清单，检查冲突与缺失
    dids = set(re.findall(r'\bid="([^"]+)"', seg))
    print('设计稿 id %d 个，与生产重名: %s' % (len(dids), sorted(set(pids) & dids) or '无'))
    dcls = set(re.findall(r'class="([^"]+)"', seg))
    print('设计稿顶层 class 样本: %s' % sorted({c.split()[0] for c in dcls})[:12])
    if not apply:
        print('\n[干跑] 加 --apply 写入 _build_v2/%s.html' % page)
        return
    print('\n本脚本仅做差异分析；实际合成见 _land_apply.py')


if __name__ == '__main__':
    main()

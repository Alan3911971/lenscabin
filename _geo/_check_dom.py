import re, os, glob
D = r'D:/workspace-java/lenscabin-platform/mod-merchant/src/main/resources/templates/merchant/ai'
for f in sorted(glob.glob(os.path.join(D, 'geo-*.html'))):
    src = open(f, encoding='utf-8').read()
    # 收集 HTML 中的 id
    html_ids = set(re.findall(r'\bid="([^"]+)"', src))
    # 收集 JS 中引用的 id
    used = set()
    used |= set(re.findall(r"getElementById\(\s*['\"]([^'\"]+)['\"]", src))
    used |= set(re.findall(r"\$\(\s*['\"]#([A-Za-z0-9_\-]+)['\"]", src))
    used |= set(re.findall(r"querySelector\(\s*['\"]#([A-Za-z0-9_\-]+)['\"]", src))
    # JS 动态生成的 innerHTML 里带的 id 也算存在
    dyn = set(re.findall(r'id=[\'"]([A-Za-z0-9_\-]+)[\'"]', src))
    allids = html_ids | dyn
    missing = sorted(used - allids)
    print(f'{os.path.basename(f):22s} html_id={len(html_ids):3d} js引用={len(used):3d} 缺失={missing if missing else "无 [OK]"}')

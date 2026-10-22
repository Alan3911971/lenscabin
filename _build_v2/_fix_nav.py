# -*- coding: utf-8 -*-
import os

path = '/www/wwwroot/lenscabin.com/index.html'
h = open(path, encoding='utf-8').read()
orig = h

# 1. 导航链接：href="#" -> 真实 URL
nav_map = {
    'index': '/',
    'products': '/products.html',
    'tryon': '/tryon.html?v=20260907',
    'discover': '/discover.html',
    'member': '/member.html',
}
for go, url in nav_map.items():
    old = f'href="#" data-go="{go}"'
    new = f'href="{url}" data-go="{go}"'
    if old in h:
        h = h.replace(old, new)
        print(f'导航 {go}: {old} -> {new}')

# 2. hero 按钮：加 href
h = h.replace(
    '<a class="btn btn-d">开始选镜 →</a>',
    '<a href="/products.html" class="btn btn-d">开始选镜 →</a>'
)
h = h.replace(
    '<a class="btn btn-o">AI 试戴体验</a>',
    '<a href="/tryon.html?v=20260907" class="btn btn-o">AI 试戴体验</a>'
)
print('hero 按钮: href 已加')

# 3. 公告条"立即选购"
h = h.replace('href="#">立即选购', 'href="/products.html">立即选购')
print('公告条: href 已修')

# 4. 购物车/会员图标（nacts 区）检查
import re
nacts_links = re.findall(r'data-go="(\w+)"[^>]*href="([^"]*)"', h)
for go, href in nacts_links:
    if href == '#' or href == '':
        print(f'  !! nacts {go} href={href} (仍为空)')

open(path, 'w', encoding='utf-8').write(h)
print(f'\n写入 {len(h)}B (原 {len(orig)}B)')

# 验证
h2 = open(path, encoding='utf-8').read()
remaining = h2.count('href="#"')
print(f'剩余 href="#" 数: {remaining}')

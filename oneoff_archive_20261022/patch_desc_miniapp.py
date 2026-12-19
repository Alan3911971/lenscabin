#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""小程序 detail.js: 描述 HTML 相对路径转完整 URL + rich-text 支持"""
import io

p = r"lenscabin-miniapp\pages\detail\detail.js"
s = io.open(p, encoding="utf-8").read()

o1 = "description: p.description || '精选优质材料，舒适佩戴体验',"
n1 = "description: descHtml(p.description) || '精选优质材料，舒适佩戴体验',"
o2 = "description: p.description || p.desc || '精选优质材料，舒适佩戴体验',"
n2 = "description: descHtml(p.description) || descHtml(p.desc) || '精选优质材料，舒适佩戴体验',"
assert o1 in s, "o1 not found"
assert o2 in s, "o2 not found"
s = s.replace(o1, n1, 1).replace(o2, n2, 1)

if "function descHtml" not in s:
    s = s.rstrip() + '''

// 描述 HTML: 相对图片路径转完整URL
function descHtml(html) {
  if (!html) return '';
  return String(html)
    .replace(/src="\\/(uploads\\/)/g, 'src="https://lenscabin.com/$1')
    .replace(/src='\\/(uploads\\/)/g, "src='https://lenscabin.com/$1");
}
'''
io.open(p, "w", encoding="utf-8", newline="").write(s)
print("OK")

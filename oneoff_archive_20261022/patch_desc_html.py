#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""C端网页详情: 描述 HTML 渲染 + sanitize"""
import io, re

p = "product.html"
s = io.open(p, encoding="utf-8").read()

old = "document.getElementById('prodDesc').textContent=p.description||'经典款式，精湛工艺。'+p.name+'采用'+(p.material||'优质')+'材质打造，兼具舒适佩戴体验与时尚外观。适合日常佩戴，彰显个人品味。';"
assert old in s, "prodDesc line not found"
new = ("var _desc=sanitizeHtml(p.description)||('经典款式，精湛工艺。'+p.name+'采用'+(p.material||'优质')+'材质打造，兼具舒适佩戴体验与时尚外观。适合日常佩戴，彰显个人品味。');\n"
       "    document.getElementById('prodDesc').innerHTML=_desc;")
s = s.replace(old, new, 1)

# 追加 sanitizeHtml 工具函数（文件末尾）
append = r'''

/* 描述 HTML 安全过滤：仅保留基础排版标签，去除脚本/iframe/事件 */
function sanitizeHtml(html) {
  if (!html) return '';
  var s = String(html);
  s = s.replace(/<script[\s\S]*?<\/script>/gi, '');
  s = s.replace(/<iframe[\s\S]*?<\/iframe>/gi, '');
  s = s.replace(/<style[\s\S]*?<\/style>/gi, '');
  s = s.replace(/<link[^>]*>/gi, '');
  s = s.replace(/\son\w+\s*=\s*("[^"]*"|'[^']*'|[^\s>]+)/gi, '');
  s = s.replace(/javascript\s*:/gi, '');
  s = s.replace(/<img[^>]*src\s*=\s*(""|'')/gi, '');
  return s;
}
'''
s = s.rstrip() + "\n" + append
io.open(p, "w", encoding="utf-8", newline="").write(s)
print("OK")

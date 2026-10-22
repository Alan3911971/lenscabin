#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""补 sanitizeDesc 定义（被调用但未定义）"""
import io

p = "product.html"
s = io.open(p, encoding="utf-8").read()
assert s.count("sanitizeDesc") == 1 and "function sanitizeDesc" not in s, "unexpected state"

append = r'''

/* 描述 HTML 安全过滤：仅保留基础排版标签，去除脚本/iframe/事件 */
function sanitizeDesc(html) {
  if (!html) return '';
  var s = String(html);
  s = s.replace(/<script[\s\S]*?<\/script>/gi, '');
  s = s.replace(/<iframe[\s\S]*?<\/iframe>/gi, '');
  s = s.replace(/<style[\s\S]*?<\/style>/gi, '');
  s = s.replace(/<link[^>]*>/gi, '');
  s = s.replace(/\son\w+\s*=\s*("[^"]*"|'[^']*'|[^\s>]+)/gi, '');
  s = s.replace(/javascript\s*:/gi, '');
  return s;
}
'''
s = s.rstrip() + "\n" + append
io.open(p, "w", encoding="utf-8", newline="").write(s)
print("OK, sanitizeDesc defined")

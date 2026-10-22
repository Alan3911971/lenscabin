#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""tryon.js 价格单位修复：
- directProduct(缓存, detail 已传元) -> 直接显示
- /glasses/{id}(分) -> fen2yuan
"""
import io

p = r"lenscabin-miniapp\pages\tryon\tryon.js"
s = io.open(p, encoding="utf-8").read()

# 1. 直接试戴（缓存 directProduct，price 已是元）
old1 = "price: directProduct.price ? Number(directProduct.price).toFixed(0) : '0'"
new1 = "price: directProduct.price ? Number(directProduct.price) : '0'"
c1 = s.count(old1)
s = s.replace(old1, new1)

# 2. /glasses/{id} 接口（分）加载的商品信息
old2 = "price: p.price ? Number(p.price).toFixed(0) : (p.retailPrice ? Number(p.retailPrice).toFixed(0) : '0')"
new2 = "price: p.price ? fen2yuan(p.price) : (p.retailPrice ? Number(p.retailPrice) : '0')"
c2 = s.count(old2)
s = s.replace(old2, new2)

# 3. 加 fen2yuan 工具函数
if "function fen2yuan" not in s:
    s = s.rstrip() + '''

// 分转元（去尾零）：100 -> "1"，12800 -> "128"
function fen2yuan(v) {
  var n = Number(v);
  if (!n && n !== 0) return '0';
  return (n / 100).toFixed(2).replace(/\\.?0+$/, '');
}
'''
io.open(p, "w", encoding="utf-8", newline="").write(s)
print("tryon.js: direct=%d glasses=%d" % (c1, c2))

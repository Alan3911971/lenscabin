#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""小程序 products/detail 价格分转元 + 去演示数据兜底"""
import io

FILES = [r"lenscabin-miniapp\pages\products\products.js", r"lenscabin-miniapp\pages\detail\detail.js"]

REPL = [
    ("Number(p.price).toFixed(0)", "fen2yuan(p.price)"),
    ("Number(p.retailPrice).toFixed(0)", "fen2yuan(p.retailPrice)"),
    ("Number(p.salePrice).toFixed(0)", "fen2yuan(p.salePrice)"),
    ("Number(p.original_price).toFixed(0)", "fen2yuan(p.original_price)"),
    ("Number(p.marketPrice).toFixed(0)", "fen2yuan(p.marketPrice)"),
    ("Number(product.price).toFixed(0)", "fen2yuan(product.price)"),
    ("Number(product.originalPrice).toFixed(0)", "fen2yuan(product.originalPrice)"),
]

FUNC = '''
// 分转元（去尾零）：100 -> "1"，12800 -> "128"
function fen2yuan(v) {
  var n = Number(v);
  if (!n && n !== 0) return '0';
  return (n / 100).toFixed(2).replace(/\\.?0+$/, '');
}
'''

for f in FILES:
    s = io.open(f, encoding="utf-8").read()
    n = 0
    for a, b in REPL:
        c = s.count(a)
        if c:
            s = s.replace(a, b)
            n += c
    if "function fen2yuan" not in s:
        s = s.rstrip() + "\n" + FUNC
        n += 1
    io.open(f, "w", encoding="utf-8", newline="").write(s)
    print(f, "replacements:", n)

# products.js: 接口空时不加载演示数据（用户规矩：禁演示数据）
p = r"lenscabin-miniapp\pages\products\products.js"
s = io.open(p, encoding="utf-8").read()
old = """        if (list.length === 0) {
          console.log('API返回商品列表为空，使用默认数据');
          that.loadDefaultProducts();
          return;
        }"""
new = """        if (list.length === 0) {
          console.log('API返回商品列表为空');
          that.setData({ products: [], loading: false });
          return;
        }"""
if old in s:
    s = s.replace(old, new, 1)
    io.open(p, "w", encoding="utf-8", newline="").write(s)
    print("products.js demo fallback removed")
else:
    print("demo fallback pattern not found (check manually)")

#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""order.js: 提交体补 total 分字段（后端 SiteOrderController 读 data.total 作为支付分）"""
import io

p = r"lenscabin-miniapp\pages\order\order.js"
s = io.open(p, encoding="utf-8").read()
old = """      totalAmount: Number(d.total),"""
new = """      totalAmount: Number(d.total),
      total: Math.round(Number(d.total) * 100),"""
assert old in s, "totalAmount line not found"
s = s.replace(old, new, 1)
io.open(p, "w", encoding="utf-8", newline="").write(s)
print("OK")

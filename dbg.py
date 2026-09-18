#!/usr/bin/env python3
# -*- coding: utf-8 -*-
import io, re

p = r"lenscabin-miniapp\pages\order-detail\order-detail.js"
s = io.open(p, encoding="utf-8").read()
i = s.find("getDefaultOrder(orderId)")
print("def idx:", i)
print(repr(s[i - 120:i + 80]))
# 找函数结束：下一个 2 空格缩进的 "xxx:" 或 "xxx(" 方法定义
rest = s[i:]
m = re.search(r"\n  (updateStatusInfo|loadOrderDetail|onLoad|onShow|updateFlow|formatTime|goPay|confirmPickup|copyOrderNo|onShareAppMessage)\(", rest)
print("next method offset:", m.start() if m else None)

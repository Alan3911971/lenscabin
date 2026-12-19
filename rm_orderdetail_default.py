#!/usr/bin/env python3
# -*- coding: utf-8 -*-
import io, re

p = r"lenscabin-miniapp\pages\order-detail\order-detail.js"
s = io.open(p, encoding="utf-8").read()
i = s.find("getDefaultOrder(orderId)")
assert i != -1
rest = s[i:]
m = re.search(r"\n  (updateStatusInfo|loadOrderDetail|onLoad|onShow|updateFlow|formatTime|goPay|confirmPickup|copyOrderNo|onShareAppMessage|onPullDownRefresh)\(", rest)
assert m, "next method not found"
end = i + m.start() + 1  # 保留换行
# 往前找函数起始（最近的注释行）
head = s.rfind("//", 0, i)
if head != -1 and s[head - 3:head].endswith("\n  "):
    start = head
else:
    start = i
s = s[:start] + s[end:]
io.open(p, "w", encoding="utf-8", newline="").write(s)
print("removed; getDefaultOrder:", s.count("getDefaultOrder"), "| unsplash:", s.count("unsplash"))

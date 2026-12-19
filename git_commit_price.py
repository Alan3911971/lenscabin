#!/usr/bin/env python3
# -*- coding: utf-8 -*-
import subprocess, os

os.chdir(r"D:\workspace-java\lenscabin-platform")
files = [
    "lenscabin-miniapp/pages/index/index.js",
    "lenscabin-miniapp/pages/products/products.js",
    "lenscabin-miniapp/pages/detail/detail.js",
    "lenscabin-miniapp/pages/tryon/tryon.js",
    "lenscabin-miniapp/pages/order/order.js",
    "patch_price_fen2yuan.py", "patch_tryon_price.py", "patch_order_total.py",
]
r = subprocess.run(["git", "add", "--"] + files, capture_output=True, text=True)
print("add:", r.returncode, r.stderr.strip()[:400])
r = subprocess.run(["git", "commit", "-m", "小程序价格分转元: products/detail/tryon首页价格显示统一元单位, 下单total补分字段对齐后端, 移除商品列表演示数据兜底"], capture_output=True, text=True)
print("commit:", r.returncode, (r.stdout + r.stderr).strip()[:600])

r = subprocess.run(["git", "push", "ssh://alan@192.168.31.228/volume1/homes/alan/lenscabin-platform.git", "HEAD:master"], capture_output=True, text=True, timeout=300)
print("NAS push:", r.returncode)
print((r.stdout + r.stderr).strip()[-400:])

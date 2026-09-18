#!/usr/bin/env python3
# -*- coding: utf-8 -*-
import subprocess, os

os.chdir(r"D:\workspace-java\lenscabin-platform")
files = [
    "mod-merchant/src/main/java/com/lenscabin/merchant/controller/MerchantMediaController.java",
    "mod-merchant/src/main/resources/templates/merchant/products.html",
    "product.html",
    "lenscabin-miniapp/pages/detail/detail.js",
    "lenscabin-miniapp/pages/detail/detail.wxml",
    "lenscabin-miniapp/pages/index/index.js",
    "patch_desc_image.py", "patch_desc_html.py", "patch_sanitize_def.py", "patch_desc_miniapp.py",
    "deploy_desc.py", "check_merchant_up.py", "test_upload.py",
]
r = subprocess.run(["git", "add", "--"] + files, capture_output=True, text=True)
print("add:", r.returncode, r.stderr.strip()[:500])
r = subprocess.run(["git", "commit", "-m", "商品描述支持图片: 后台Ctrl+V粘贴/插入图片 + C端网页innerHTML渲染sanitize + 小程序rich-text + /merchant/media/upload上传接口 + 小程序价格分转元"], capture_output=True, text=True)
print("commit:", r.returncode, (r.stdout + r.stderr).strip()[:800])

#!/usr/bin/env python3
# -*- coding: utf-8 -*-
import io, re

for f in [r"lenscabin-miniapp\pages\products\products.js", r"lenscabin-miniapp\pages\detail\detail.js"]:
    s = io.open(f, encoding="utf-8").read()
    print("===", f)
    for m in re.finditer(r"url:\s*['\"]([^'\"]+)", s):
        print("  ", m.group(1))

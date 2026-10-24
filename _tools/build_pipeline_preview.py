#!/usr/bin/env python3
# Build a static, offline-renderable preview of merchant/ai/pipeline.html
# by injecting the real theme CSS (merchant.css / theme.css / layout-v2.css)
# in place of the Thymeleaf <head th:replace="~{layout :: head}"> fragment.
import re, pathlib, sys

ROOT = pathlib.Path(r"D:\workspace-java\lenscabin-platform")
SRC = pathlib.Path(sys.argv[1]) if len(sys.argv) > 1 else \
      ROOT / "mod-merchant/src/main/resources/templates/merchant/ai/pipeline.html"
STATIC = (ROOT / "mod-merchant/src/main/resources/static/merchant").as_posix()
OUT = pathlib.Path(sys.argv[2]) if len(sys.argv) > 2 else ROOT / "_tools/_pv_pipeline.html"

html = SRC.read_text(encoding="utf-8")

head = f"""<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>AI 数字员工中心</title>
<link rel="stylesheet" href="file:///{STATIC}/vendor/bootstrap/bootstrap.min.css">
<link rel="stylesheet" href="file:///{STATIC}/vendor/fontawesome/css/all.min.css">
<link rel="stylesheet" href="file:///{STATIC}/merchant.css">
<link rel="stylesheet" href="file:///{STATIC}/theme.css">
<link rel="stylesheet" href="file:///{STATIC}/layout-v2.css">
</head>"""

# Replace the Thymeleaf head fragment (from <head ...> to </head>)
html = re.sub(r"<head[^>]*>.*?</head>", head, html, count=1, flags=re.S)

# Drop th: attributes / namespace that browsers ignore anyway (harmless but tidy)
html = html.replace('xmlns:th="http://www.thymeleaf.org"', '')
html = re.sub(r'\s+th:[a-zA-Z-]+="[^"]*"', '', html)

OUT.write_text(html, encoding="utf-8")
print("wrote", OUT, len(html), "bytes")

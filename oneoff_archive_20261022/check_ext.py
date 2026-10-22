# -*- coding: utf-8 -*-
import urllib.request, ssl, json
ctx = ssl.create_default_context()
ctx.check_hostname = False
ctx.verify_mode = ssl.CERT_NONE

urls = [
    "https://lenscabin.com/api/v1/glasses/frames?page=1&limit=4",
    "https://lenscabin.com/api/v1/banners",
    "https://lenscabin.com/",
]
for u in urls:
    try:
        req = urllib.request.Request(u, headers={"User-Agent": "Mozilla/5.0 (iPhone; CPU iPhone OS 16_0 like Mac OS X) AppleWebKit/605.1.15 Mobile/15E148 MicroMessenger/8.0.40"})
        with urllib.request.urlopen(req, timeout=15, context=ctx) as r:
            body = r.read(300).decode("utf-8", "replace")
            print(u, "->", r.status, body[:120].replace("\n", " "))
    except Exception as e:
        print(u, "-> FAIL:", str(e)[:200])

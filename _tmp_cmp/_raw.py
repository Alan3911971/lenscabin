# -*- coding: utf-8 -*-
from playwright.sync_api import sync_playwright
with sync_playwright() as p:
    b = p.chromium.launch(args=['--no-sandbox','--disable-dev-shm-usage'])
    ctx = b.new_context(ignore_https_errors=True)
    pg = ctx.new_page()
    pg.goto('https://lenscabin.com/merchant/login', wait_until='domcontentloaded')
    pg.fill('input[name=username]','sjdz'); pg.fill('input[name=password]','admin321'); pg.click('button')
    pg.wait_for_timeout(2000)
    resp = pg.goto('https://lenscabin.com/merchant/decorations', wait_until='domcontentloaded')
    raw = resp.text()
    open(r'D:/workspace-java/lenscabin-platform/_tmp_cmp/raw.html','w',encoding='utf-8').write(raw)
    b.close()
h = raw
for kw in ['<body','adminSidebar','merchant-main','merchant-content','<style','</style>','dcForm','<title','</head>','layout ::','<script']:
    print(f'{kw:20} {h.count(kw)}')
i = h.find('</style>')
print()
print('=== </style> 后 600 字符 ===')
print(h[i:i+600])

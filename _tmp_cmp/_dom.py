# -*- coding: utf-8 -*-
from playwright.sync_api import sync_playwright
with sync_playwright() as p:
    b = p.chromium.launch(args=['--no-sandbox','--disable-dev-shm-usage'])
    ctx = b.new_context(viewport={'width':1500,'height':1100}, ignore_https_errors=True)
    pg = ctx.new_page()
    pg.goto('https://lenscabin.com/merchant/login', wait_until='domcontentloaded')
    pg.fill('input[name=username]','sjdz'); pg.fill('input[name=password]','admin321'); pg.click('button')
    pg.wait_for_timeout(2000)
    pg.goto('https://lenscabin.com/merchant/decorations', wait_until='domcontentloaded')
    pg.wait_for_timeout(2000)
    info = pg.evaluate("""() => {
      const sbs = document.querySelectorAll('.merchant-sidebar');
      const mains = document.querySelectorAll('.merchant-main');
      const content = document.querySelector('.merchant-content');
      const form = document.querySelector('#dcForm');
      const header4 = [...document.querySelectorAll('h4')].map(h=>h.textContent.trim()).slice(0,4);
      // 内容里第一个元素是什么
      const firstChildren = content ? [...content.children].map(e=>e.tagName+'.'+(e.className||'').toString().split(' ')[0]) : [];
      return {
        sidebarCount: sbs.length,
        mainCount: mains.length,
        formExists: !!form,
        firstChildren,
        header4,
        bodyChildren: [...document.body.children].map(e=>e.tagName+'.'+(e.className||'').toString().split(' ')[0]).slice(0,8),
      };
    }""")
    import json; print(json.dumps(info, ensure_ascii=False, indent=1))
    # 滚动到表单区截图
    pg.locator('#dcForm').scroll_into_view_if_needed()
    pg.wait_for_timeout(800)
    pg.screenshot(path=r'D:/workspace-java/lenscabin-platform/_tmp_cmp/_final2.png')
    b.close()

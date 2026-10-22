import asyncio
from playwright.async_api import async_playwright

async def analyze_site():
    async with async_playwright() as p:
        browser = await p.chromium.launch(headless=True)
        page = await browser.new_page(viewport={"width": 1920, "height": 1080})
        
        print("="*60)
        print("LensCabin 网站流程分析")
        print("="*60)
        
        # 1. 首页
        print("\n【1. 首页】")
        await page.goto("https://lenscabin.com/", timeout=30000)
        await page.wait_for_timeout(2000)
        
        title = await page.title()
        print(f"页面标题: {title}")
        
        # 获取主要链接
        links = await page.query_selector_all("a[href]")
        link_texts = []
        for link in links[:30]:
            try:
                text = (await link.inner_text()).strip()
                href = await link.get_attribute("href")
                if text and len(text) < 30 and href:
                    link_texts.append((text, href))
            except:
                pass
        
        print("\n主要链接:")
        for text, href in link_texts[:20]:
            print(f"  {text} -> {href}")
        
        # 2. 商品列表
        print("\n\n【2. 商品列表】")
        await page.goto("https://lenscabin.com/products", timeout=15000)
        await page.wait_for_timeout(2000)
        
        body = await page.evaluate("() => document.body.innerText")
        lines = [l.strip() for l in body.split('\n') if l.strip()][:30]
        print("页面内容:")
        for line in lines[:20]:
            if len(line) < 100:
                print(f"  {line}")
        
        # 3. 商家后台
        print("\n\n【3. 商家后台】")
        await page.goto("https://lenscabin.com/merchant/", timeout=15000)
        await page.wait_for_timeout(2000)
        
        body = await page.evaluate("() => document.body.innerText")
        lines = [l.strip() for l in body.split('\n') if l.strip()][:30]
        print("页面内容:")
        for line in lines[:15]:
            if len(line) < 100:
                print(f"  {line}")
        
        # 4. 管理后台
        print("\n\n【4. SaaS管理后台】")
        await page.goto("https://lenscabin.com/admin/", timeout=15000)
        await page.wait_for_timeout(2000)
        
        body = await page.evaluate("() => document.body.innerText")
        lines = [l.strip() for l in body.split('\n') if l.strip()][:30]
        print("页面内容:")
        for line in lines[:15]:
            if len(line) < 100:
                print(f"  {line}")
        
        # 截图
        await page.screenshot(path="D:/workspace-java/lenscabin-platform/site_analysis_home.png", full_page=True)
        await page.goto("https://lenscabin.com/products")
        await page.wait_for_timeout(1000)
        await page.screenshot(path="D:/workspace-java/lenscabin-platform/site_analysis_products.png", full_page=True)
        
        await browser.close()
        print("\n\n截图已保存")

asyncio.run(analyze_site())

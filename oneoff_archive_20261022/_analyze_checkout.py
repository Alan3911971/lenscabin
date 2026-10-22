import asyncio
from playwright.async_api import async_playwright

async def analyze_checkout_flow():
    async with async_playwright() as p:
        browser = await p.chromium.launch(headless=True)
        page = await browser.new_page(viewport={"width": 1920, "height": 1080})
        
        print("="*60)
        print("LensCabin 完整购物流程分析")
        print("="*60)
        
        # 登录
        print("\n【登录】")
        await page.goto("https://lenscabin.com/member.html", timeout=30000)
        await page.wait_for_timeout(2000)
        
        phone_input = await page.query_selector("input[name='phone'], input[type='tel']")
        if phone_input:
            await phone_input.fill("13851918986")
        pwd_input = await page.query_selector("input[name='password'], input[type='password']")
        if pwd_input:
            await pwd_input.fill("123456")
        login_btn = await page.query_selector("button[type='submit'], button:has-text('登录'), button:has-text('登')")
        if login_btn:
            await login_btn.click()
        await page.wait_for_timeout(3000)
        print("登录成功")
        
        # 发现页
        print("\n【发现页】")
        await page.goto("https://lenscabin.com/discover.html", timeout=15000)
        await page.wait_for_timeout(2000)
        
        body = await page.evaluate("() => document.body.innerText")
        lines = [l.strip() for l in body.split('\n') if l.strip()][:40]
        print("页面内容:")
        for line in lines[:30]:
            if len(line) < 80:
                print(f"  {line}")
        
        await page.screenshot(path="D:/workspace-java/lenscabin-platform/discover_page.png", full_page=True)
        
        # 检查订单页面
        print("\n\n【全部订单页】")
        await page.goto("https://lenscabin.com/orders.html", timeout=15000)
        await page.wait_for_timeout(2000)
        
        body = await page.evaluate("() => document.body.innerText")
        lines = [l.strip() for l in body.split('\n') if l.strip()][:40]
        print("页面内容:")
        for line in lines[:25]:
            if len(line) < 80:
                print(f"  {line}")
        
        await page.screenshot(path="D:/workspace-java/lenscabin-platform/orders_page.png", full_page=True)
        
        # 检查支付流程
        print("\n\n【立即购买流程】")
        # 添加商品到购物车
        await page.goto("https://lenscabin.com/product.html?id=4", timeout=15000)
        await page.wait_for_timeout(2000)
        
        # 查找立即购买按钮
        buy_btn = await page.query_selector("button:has-text('立即购买'), button:has-text('立即购买')")
        if buy_btn:
            print("找到立即购买按钮")
            await buy_btn.click()
            await page.wait_for_timeout(2000)
            
            # 检查跳转
            url = page.url
            print(f"跳转后URL: {url}")
            
            body = await page.evaluate("() => document.body.innerText")
            lines = [l.strip() for l in body.split('\n') if l.strip()][:30]
            print("页面内容:")
            for line in lines[:20]:
                if len(line) < 80:
                    print(f"  {line}")
            
            await page.screenshot(path="D:/workspace-java/lenscabin-platform/checkout_page.png", full_page=True)
        
        await browser.close()
        print("\n\n流程分析完成")

asyncio.run(analyze_checkout_flow())

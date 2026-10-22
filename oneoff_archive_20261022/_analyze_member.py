import asyncio
from playwright.async_api import async_playwright

async def analyze_member_flow():
    async with async_playwright() as p:
        browser = await p.chromium.launch(headless=True)
        page = await browser.new_page(viewport={"width": 1920, "height": 1080})
        
        print("="*60)
        print("LensCabin 会员购物流程分析")
        print("="*60)
        
        # 1. 登录
        print("\n【1. 登录会员】")
        await page.goto("https://lenscabin.com/member.html", timeout=30000)
        await page.wait_for_timeout(2000)
        
        # 查找登录表单
        phone_input = await page.query_selector("input[name='phone'], input[type='tel']")
        if phone_input:
            await phone_input.fill("13851918986")
            print("已输入手机号")
        
        # 查找密码输入框
        pwd_input = await page.query_selector("input[name='password'], input[type='password']")
        if pwd_input:
            await pwd_input.fill("123456")
            print("已输入密码")
        
        # 点击登录
        login_btn = await page.query_selector("button[type='submit'], button:has-text('登录'), button:has-text('登')")
        if login_btn:
            await login_btn.click()
            print("已点击登录")
        
        await page.wait_for_timeout(3000)
        
        # 检查登录结果
        body = await page.evaluate("() => document.body.innerText")
        print(f"\n登录后页面内容（前500字符）:\n{body[:500]}")
        
        await page.screenshot(path="D:/workspace-java/lenscabin-platform/member_after_login.png", full_page=True)
        
        # 2. 商品列表
        print("\n\n【2. 商品列表】")
        await page.goto("https://lenscabin.com/products.html", timeout=15000)
        await page.wait_for_timeout(2000)
        
        body = await page.evaluate("() => document.body.innerText")
        lines = [l.strip() for l in body.split('\n') if l.strip()][:30]
        print("页面内容:")
        for line in lines[:20]:
            if len(line) < 80:
                print(f"  {line}")
        
        await page.screenshot(path="D:/workspace-java/lenscabin-platform/products_page.png", full_page=True)
        
        # 3. 商品详情
        print("\n\n【3. 商品详情】")
        await page.goto("https://lenscabin.com/product.html?id=4", timeout=15000)
        await page.wait_for_timeout(2000)
        
        body = await page.evaluate("() => document.body.innerText")
        lines = [l.strip() for l in body.split('\n') if l.strip()][:30]
        print("页面内容:")
        for line in lines[:20]:
            if len(line) < 80:
                print(f"  {line}")
        
        await page.screenshot(path="D:/workspace-java/lenscabin-platform/product_detail.png", full_page=True)
        
        # 4. AI试戴
        print("\n\n【4. AI试戴】")
        await page.goto("https://lenscabin.com/tryon.html", timeout=15000)
        await page.wait_for_timeout(2000)
        
        body = await page.evaluate("() => document.body.innerText")
        lines = [l.strip() for l in body.split('\n') if l.strip()][:30]
        print("页面内容:")
        for line in lines[:20]:
            if len(line) < 80:
                print(f"  {line}")
        
        await page.screenshot(path="D:/workspace-java/lenscabin-platform/tryon_page.png", full_page=True)
        
        # 5. 购物车
        print("\n\n【5. 购物车】")
        await page.goto("https://lenscabin.com/cart.html", timeout=15000)
        await page.wait_for_timeout(2000)
        
        body = await page.evaluate("() => document.body.innerText")
        lines = [l.strip() for l in body.split('\n') if l.strip()][:30]
        print("页面内容:")
        for line in lines[:20]:
            if len(line) < 80:
                print(f"  {line}")
        
        await page.screenshot(path="D:/workspace-java/lenscabin-platform/cart_page.png", full_page=True)
        
        # 6. 会员中心
        print("\n\n【6. 会员中心】")
        await page.goto("https://lenscabin.com/member.html", timeout=15000)
        await page.wait_for_timeout(2000)
        
        body = await page.evaluate("() => document.body.innerText")
        lines = [l.strip() for l in body.split('\n') if l.strip()][:40]
        print("页面内容:")
        for line in lines[:30]:
            if len(line) < 80:
                print(f"  {line}")
        
        await page.screenshot(path="D:/workspace-java/lenscabin-platform/member_page.png", full_page=True)
        
        await browser.close()
        print("\n\n截图已保存")

asyncio.run(analyze_member_flow())

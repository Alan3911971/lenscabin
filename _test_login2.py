import asyncio
from playwright.async_api import async_playwright

async def test_login():
    async with async_playwright() as p:
        browser = await p.chromium.launch(headless=True)
        page = await browser.new_page()
        await page.set_viewport_size({"width": 1920, "height": 1080})
        
        print("="*60)
        print("测试会员登录流程")
        print("="*60)
        
        # 1. 访问会员中心
        print("\n【1. 访问会员中心】")
        await page.goto("https://lenscabin.com/member.html", timeout=30000)
        await page.wait_for_timeout(2000)
        
        # 填写表单
        await page.fill("input[name='phone']", "13851918986")
        await page.fill("input[name='password']", "123456")
        print("已填写表单")
        
        # 点击登录
        await page.click("button[type='submit']")
        print("已点击登录")
        
        # 等待响应
        await page.wait_for_timeout(5000)
        
        # 检查URL
        print(f"\n当前URL: {page.url}")
        await page.screenshot(path="D:/workspace-java/lenscabin-platform/login_result.png")
        
        # 获取页面内容
        body = await page.evaluate("() => document.body.innerText")
        print(f"\n页面内容:\n{body[:800]}")
        
        # 检查localStorage
        local_data = await page.evaluate("""
            () => {
                return {
                    token: localStorage.getItem('token'),
                    userInfo: localStorage.getItem('userInfo')
                }
            }
        """)
        print(f"\nlocalStorage: {local_data}")
        
        # 2. 访问订单页
        print("\n【2. 访问订单页】")
        await page.goto("https://lenscabin.com/orders.html", timeout=15000)
        await page.wait_for_timeout(2000)
        await page.screenshot(path="D:/workspace-java/lenscabin-platform/orders_after.png")
        
        body = await page.evaluate("() => document.body.innerText")
        print(f"\n订单页内容:\n{body[:800]}")
        
        # 3. 查找订单详情
        print("\n【3. 查找订单详情入口】")
        # 查找所有链接
        links = await page.query_selector_all("a[href*='order'], a[href*='detail']")
        for link in links[:10]:
            try:
                href = await link.get_attribute("href")
                text = await link.inner_text()
                if href:
                    print(f"  {text[:30]} -> {href}")
            except:
                pass
        
        await browser.close()

asyncio.run(test_login())

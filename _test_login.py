import asyncio
from playwright.async_api import async_playwright

async def test_login():
    async with async_playwright() as p:
        browser = await p.chromium.launch(headless=True)
        context = await browser.new_context()
        page = await context.new_page(viewport={"width": 1920, "height": 1080})
        
        print("="*60)
        print("测试会员登录流程")
        print("="*60)
        
        # 1. 直接访问会员中心
        print("\n【1. 访问会员中心】")
        await page.goto("https://lenscabin.com/member.html", timeout=30000)
        await page.wait_for_timeout(2000)
        
        # 打印所有input
        inputs = await page.query_selector_all("input")
        print(f"找到 {len(inputs)} 个输入框:")
        for inp in inputs:
            ptype = await inp.get_attribute("type") or "text"
            pname = await inp.get_attribute("name") or ""
            pplaceholder = await inp.get_attribute("placeholder") or ""
            print(f"  type={ptype}, name={pname}, placeholder={pplaceholder}")
        
        # 2. 尝试登录
        print("\n【2. 执行登录】")
        
        # 填写表单
        await page.fill("input[name='phone']", "13851918986")
        await page.fill("input[name='password']", "123456")
        print("已填写表单")
        
        # 点击登录
        await page.click("button[type='submit']")
        print("已点击登录")
        
        # 等待响应
        await page.wait_for_timeout(5000)
        
        # 检查URL和内容
        print(f"\n当前URL: {page.url}")
        
        # 截图
        await page.screenshot(path="D:/workspace-java/lenscabin-platform/login_result.png")
        
        # 获取页面内容
        body = await page.evaluate("() => document.body.innerText")
        print(f"\n页面内容:\n{body[:1000]}")
        
        # 检查是否有错误提示
        errors = await page.query_selector_all("[class*='error'], [class*='fail'], [class*='toast']")
        if errors:
            print("\n发现错误提示:")
            for err in errors:
                text = await err.inner_text()
                print(f"  {text}")
        
        # 3. 尝试获取localStorage
        print("\n【3. 检查登录状态】")
        local_data = await page.evaluate("""
            () => {
                return {
                    token: localStorage.getItem('token'),
                    userInfo: localStorage.getItem('userInfo'),
                    phone: localStorage.getItem('phone')
                }
            }
        """)
        print(f"localStorage: {local_data}")
        
        # 4. 直接访问订单页
        print("\n【4. 直接访问订单页】")
        await page.goto("https://lenscabin.com/orders.html", timeout=15000)
        await page.wait_for_timeout(2000)
        
        body = await page.evaluate("() => document.body.innerText")
        print(f"订单页内容:\n{body[:800]}")
        
        await page.screenshot(path="D:/workspace-java/lenscabin-platform/orders_after_login.png")
        
        await browser.close()

asyncio.run(test_login())

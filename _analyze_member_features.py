import asyncio
from playwright.async_api import async_playwright

async def analyze_member_features():
    async with async_playwright() as p:
        browser = await p.chromium.launch(headless=True)
        page = await browser.new_page(viewport={"width": 1920, "height": 1080})
        
        print("="*60)
        print("会员中心：加工/售后/退费 功能测试")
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
        login_btn = await page.query_selector("button[type='submit']")
        if login_btn:
            await login_btn.click()
        await page.wait_for_timeout(3000)
        print("登录成功")
        
        # 1. 检查订单列表中的操作按钮
        print("\n\n【1. 订单操作按钮】")
        await page.goto("https://lenscabin.com/orders.html", timeout=15000)
        await page.wait_for_timeout(2000)
        
        # 获取所有按钮
        buttons = await page.query_selector_all("button")
        print("页面按钮:")
        for btn in buttons[:20]:
            try:
                text = (await btn.inner_text()).strip()
                if text:
                    print(f"  [{text}]")
            except:
                pass
        
        # 检查是否有"加工""售后""退费"相关文字
        body = await page.evaluate("() => document.body.innerText")
        keywords = ["加工", "售后", "退费", "退款", "申请", "补款", "镜片"]
        print("\n关键词搜索:")
        for kw in keywords:
            if kw in body:
                print(f"  ✓ 找到: {kw}")
            else:
                print(f"  ✗ 未找到: {kw}")
        
        await page.screenshot(path="D:/workspace-java/lenscabin-platform/orders_page_full.png", full_page=True)
        
        # 2. 查找订单详情
        print("\n\n【2. 查找订单详情页】")
        # 查找订单链接
        order_links = await page.query_selector_all("a[href*='order'], a[href*='detail']")
        for link in order_links[:5]:
            try:
                href = await link.get_attribute("href")
                text = await link.inner_text()
                if href:
                    print(f"  链接: {text[:30]} -> {href}")
            except:
                pass
        
        # 3. 检查售后申请入口
        print("\n\n【3. 售后申请入口】")
        # 查找售后相关链接
        aftersale_links = await page.query_selector_all("a[href*='aftersale'], a[href*='refund'], a[href*='售后']")
        if aftersale_links:
            for link in aftersale_links:
                href = await link.get_attribute("href")
                text = await link.inner_text()
                print(f"  售后链接: {text} -> {href}")
        else:
            print("  未找到售后入口链接")
        
        # 4. 检查加工申请入口
        print("\n\n【4. 加工申请入口】")
        process_links = await page.query_selector_all("a[href*='process'], a[href*='加工'], a[href*='lens']")
        if process_links:
            for link in process_links:
                href = await link.get_attribute("href")
                text = await link.inner_text()
                print(f"  加工链接: {text} -> {href}")
        else:
            print("  未找到加工申请入口链接")
        
        # 5. 尝试访问可能的售后页面
        print("\n\n【5. 尝试访问各功能页面】")
        pages_to_try = [
            "/aftersale.html",
            "/refund.html", 
            "/process.html",
            "/order-process.html",
            "/lens-prescription.html",
            "/prescription.html",
            "/service.html"
        ]
        
        for path in pages_to_try:
            await page.goto(f"https://lenscabin.com{path}", timeout=10000)
            await page.wait_for_timeout(1000)
            body = await page.evaluate("() => document.body.innerText")
            if "404" in body or "Not Found" in body:
                print(f"  {path}: ❌ 404")
            else:
                print(f"  {path}: ✅ 存在")
                print(f"    内容预览: {body[:100].strip()}")
        
        # 6. 检查会员中心完整菜单
        print("\n\n【6. 会员中心完整菜单】")
        await page.goto("https://lenscabin.com/member.html", timeout=15000)
        await page.wait_for_timeout(2000)
        
        all_links = await page.query_selector_all("a[href]")
        print("会员中心所有链接:")
        for link in all_links:
            try:
                href = await link.get_attribute("href")
                text = (await link.inner_text()).strip()
                if href and text and len(text) < 50:
                    print(f"  {text} -> {href}")
            except:
                pass
        
        await browser.close()
        print("\n\n测试完成")

asyncio.run(analyze_member_features())

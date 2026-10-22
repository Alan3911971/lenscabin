import asyncio
from playwright.async_api import async_playwright

async def analyze_member_after_login():
    async with async_playwright() as p:
        browser = await p.chromium.launch(headless=True)
        page = await browser.new_page(viewport={"width": 1920, "height": 1080})
        
        print("="*60)
        print("会员中心登录后完整测试")
        print("="*60)
        
        # 1. 登录
        print("\n【登录并查看会员中心】")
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
        
        # 等待登录完成
        await page.wait_for_timeout(5000)
        await page.screenshot(path="D:/workspace-java/lenscabin-platform/member_logged_in.png", full_page=True)
        
        # 获取完整页面内容
        body = await page.evaluate("() => document.body.innerText")
        print("登录后会员中心内容:")
        print(body[:2000])
        
        # 2. 检查订单列表
        print("\n\n【订单列表】")
        await page.goto("https://lenscabin.com/orders.html", timeout=15000)
        await page.wait_for_timeout(3000)
        
        await page.screenshot(path="D:/workspace-java/lenscabin-platform/orders_full.png", full_page=True)
        
        body = await page.evaluate("() => document.body.innerText")
        print("订单列表内容:")
        print(body[:2000])
        
        # 3. 查找具体的订单操作按钮
        print("\n\n【查找订单详情链接】")
        # 点击第一个订单
        order_items = await page.query_selector_all(".order-item, [class*='order'], [class*='item']")
        print(f"找到 {len(order_items)} 个订单相关元素")
        
        for item in order_items[:5]:
            try:
                text = await item.inner_text()
                href = await item.evaluate("el => el.querySelector('a')?.href || el.onclick?.toString() || ''")
                print(f"  {text[:100].strip()} -> {href[:50]}")
            except:
                pass
        
        # 4. 尝试进入订单详情
        print("\n\n【进入订单详情】")
        # 查找订单ID
        order_ids = await page.query_selector_all("[class*='order-id'], [class*='orderNo'], .order-no")
        for oid in order_ids[:3]:
            try:
                text = await oid.inner_text()
                print(f"订单号: {text}")
            except:
                pass
        
        # 点击查看详情按钮
        detail_btns = await page.query_selector_all("button:has-text('查看'), a:has-text('详情'), button:has-text('详情')")
        if detail_btns:
            print(f"找到 {len(detail_btns)} 个详情按钮")
            await detail_btns[0].click()
            await page.wait_for_timeout(2000)
            await page.screenshot(path="D:/workspace-java/lenscabin-platform/order_detail.png", full_page=True)
            
            body = await page.evaluate("() => document.body.innerText")
            print("\n订单详情内容:")
            print(body[:1500])
        
        await browser.close()
        print("\n\n测试完成")

asyncio.run(analyze_member_after_login())

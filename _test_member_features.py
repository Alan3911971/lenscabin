import asyncio
from playwright.async_api import async_playwright

async def test_member_flow():
    async with async_playwright() as p:
        browser = await p.chromium.launch(headless=True)
        page = await browser.new_page()
        
        print("="*60)
        print("会员中心：加工/售后/退费 功能测试")
        print("="*60)
        
        # 1. 登录
        print("\n【1. 登录】")
        await page.goto("https://lenscabin.com/login.html", timeout=30000)
        await page.wait_for_timeout(2000)
        
        await page.fill("#mobile", "13851918986")
        await page.fill("#password", "123456")
        await page.click("button[type='submit']")
        
        await page.wait_for_timeout(5000)
        print(f"登录后URL: {page.url}")
        
        await page.screenshot(path="D:/workspace-java/lenscabin-platform/after_login.png")
        
        # 2. 会员中心
        print("\n【2. 会员中心】")
        await page.goto("https://lenscabin.com/member.html", timeout=15000)
        await page.wait_for_timeout(3000)
        await page.screenshot(path="D:/workspace-java/lenscabin-platform/member_center.png")
        
        body = await page.evaluate("() => document.body.innerText")
        print("会员中心内容:")
        print(body[:1500])
        
        # 3. 订单列表
        print("\n\n【3. 订单列表】")
        await page.goto("https://lenscabin.com/orders.html", timeout=15000)
        await page.wait_for_timeout(3000)
        await page.screenshot(path="D:/workspace-java/lenscabin-platform/order_list.png")
        
        body = await page.evaluate("() => document.body.innerText")
        print("订单列表内容:")
        print(body[:1500])
        
        # 4. 查找加工/售后入口
        print("\n\n【4. 查找加工/售后/退费入口】")
        keywords = ["加工", "售后", "退费", "退款", "镜片", "验光", "补片"]
        
        # 检查页面链接
        links = await page.query_selector_all("a[href]")
        print("所有链接:")
        for link in links[:30]:
            try:
                href = await link.get_attribute("href")
                text = await link.inner_text()
                if href and text and len(text) < 50:
                    # 检查是否包含关键词
                    match = any(kw in text for kw in keywords)
                    marker = " ⭐" if match else ""
                    print(f"  {text[:40]} -> {href[:60]}{marker}")
            except:
                pass
        
        # 5. 尝试点击订单进入详情
        print("\n\n【5. 进入订单详情】")
        order_items = await page.query_selector_all("[class*='order-item'], [class*='order-card'], .order")
        print(f"找到 {len(order_items)} 个订单卡片")
        
        if order_items:
            await order_items[0].click()
            await page.wait_for_timeout(2000)
            await page.screenshot(path="D:/workspace-java/lenscabin-platform/order_detail_page.png")
            
            body = await page.evaluate("() => document.body.innerText")
            print("订单详情内容:")
            print(body[:1500])
        
        # 6. 查找售后申请入口
        print("\n\n【6. 查找售后相关页面】")
        pages = [
            "/orders.html",
            "/order-detail.html",
            "/service.html",
            "/aftersale.html",
            "/refund.html",
            "/repair.html",
            "/lens.html"
        ]
        
        for pg in pages:
            await page.goto(f"https://lenscabin.com{pg}", timeout=10000)
            await page.wait_for_timeout(1500)
            body = await page.evaluate("() => document.body.innerText")
            has_content = "加工" in body or "售后" in body or "退费" in body or "退款" in body or "镜片" in body
            status = "✅ 有关键词" if has_content else "❌ 无"
            print(f"  {pg}: {status}")
            if has_content:
                for kw in ["加工", "售后", "退费", "退款"]:
                    if kw in body:
                        print(f"    找到: {kw}")
        
        await browser.close()
        print("\n\n测试完成")

asyncio.run(test_member_flow())

import asyncio
from playwright.async_api import async_playwright

async def analyze_login_form():
    async with async_playwright() as p:
        browser = await p.chromium.launch(headless=True)
        page = await browser.new_page(viewport={"width": 1920, "height": 1080})
        
        await page.goto("https://www.zhuaci.com/app/login", timeout=30000)
        await page.wait_for_timeout(2000)
        
        # 打印页面所有元素
        print("=== 页面所有input元素 ===")
        inputs = await page.query_selector_all("input")
        for i, inp in enumerate(inputs):
            iname = await inp.get_attribute("name") or ""
            itype = await inp.get_attribute("type") or ""
            iplaceholder = await inp.get_attribute("placeholder") or ""
            iclass = await inp.get_attribute("class") or ""
            print(f"  [{i}] name={iname}, type={itype}, placeholder={iplaceholder}")
            print(f"      class={iclass[:80]}")
        
        print("\n=== 页面所有button元素 ===")
        buttons = await page.query_selector_all("button")
        for i, btn in enumerate(buttons):
            btext = await btn.inner_text()
            bclass = await btn.get_attribute("class") or ""
            print(f"  [{i}] text={btext.strip()[:30]}, class={bclass[:60]}")
        
        print("\n=== 页面所有a元素 ===")
        links = await page.query_selector_all("a")
        for i, link in enumerate(links[:15]):
            ltext = await link.inner_text()
            lhref = await link.get_attribute("href") or ""
            print(f"  [{i}] text={ltext.strip()[:30]}, href={lhref}")
        
        # 尝试执行登录
        print("\n=== 尝试密码登录模式 ===")
        
        # 点击密码登录tab
        tabs = await page.query_selector_all("[class*='tab'], [role='tab']")
        for tab in tabs:
            ttext = await tab.inner_text()
            print(f"  Tab: {ttext.strip()}")
            if "密码" in ttext:
                await tab.click()
                await page.wait_for_timeout(1000)
                print("  -> 已点击")
        
        # 再次列出input
        print("\n=== 切换后input元素 ===")
        inputs = await page.query_selector_all("input")
        for i, inp in enumerate(inputs):
            iname = await inp.get_attribute("name") or ""
            itype = await inp.get_attribute("type") or ""
            iplaceholder = await inp.get_attribute("placeholder") or ""
            print(f"  [{i}] name={iname}, type={itype}, placeholder={iplaceholder}")
        
        # 填写表单
        print("\n=== 填写表单 ===")
        for inp in inputs:
            itype = await inp.get_attribute("type")
            iplaceholder = await inp.get_attribute("placeholder") or ""
            
            if itype == "tel" or "phone" in iplaceholder.lower():
                await inp.fill("18652915025")
                print(f"  已填手机号")
            elif itype == "password":
                await inp.fill("Su001912")
                print(f"  已填密码")
            elif "验证码" in iplaceholder or "code" in iplaceholder.lower():
                # 跳过验证码
                pass
        
        await page.wait_for_timeout(500)
        
        # 提交
        submit_btn = await page.query_selector("button[type='submit']")
        if submit_btn:
            await submit_btn.click()
            print("  已点击提交")
        else:
            login_btn = await page.query_selector("button:has-text('登录')")
            if login_btn:
                await login_btn.click()
                print("  已点击登录按钮")
        
        await page.wait_for_timeout(3000)
        
        print(f"\n=== 登录后URL: {page.url} ===")
        body = await page.evaluate("() => document.body.innerText")
        print(body[:500])
        
        await page.screenshot(path="D:/workspace-java/lenscabin-platform/zhuaci_login_attempt.png")
        
        await browser.close()

asyncio.run(analyze_login_form())

import asyncio
from playwright.async_api import async_playwright

async def login_and_analyze():
    async with async_playwright() as p:
        browser = await p.chromium.launch(headless=True)
        context = await browser.new_context(viewport={"width": 1920, "height": 1080})
        page = await context.new_page()
        
        # 1. 访问登录页
        print("访问登录页...")
        await page.goto("https://www.zhuaci.com/app/login", timeout=30000)
        await page.wait_for_timeout(2000)
        
        # 2. 点击"密码登录"tab
        print("点击密码登录...")
        pwd_tab = await page.query_selector("text=密码登录")
        if pwd_tab:
            await pwd_tab.click()
            await page.wait_for_timeout(1000)
        
        # 3. 输入手机号和密码
        print("输入手机号...")
        phone_input = await page.query_selector("input[name='phone']")
        if phone_input:
            await phone_input.fill("18652915025")
        
        print("输入密码...")
        pwd_input = await page.query_selector("input[name='password']")
        if pwd_input:
            await pwd_input.fill("Su001912")
        else:
            # 尝试其他选择器
            all_inputs = await page.query_selector_all("input")
            for inp in all_inputs:
                ptype = await inp.get_attribute("type")
                if ptype == "password":
                    await inp.fill("Su001912")
                    print("通过类型找到密码框")
                    break
        
        await page.wait_for_timeout(500)
        
        # 4. 点击登录
        print("点击登录...")
        login_btn = await page.query_selector("button:has-text('登录')")
        if login_btn:
            await login_btn.click()
        
        await page.wait_for_timeout(3000)
        
        # 检查是否登录成功
        current_url = page.url
        print(f"登录后URL: {current_url}")
        
        body_text = await page.evaluate("() => document.body.innerText")
        print(f"\n登录后页面内容（前50行）:")
        lines = [l.strip() for l in body_text.split('\n') if l.strip()]
        for i, line in enumerate(lines[:50]):
            print(f"  {i+1}. {line[:80]}")
        
        await page.screenshot(path="D:/workspace-java/lenscabin-platform/zhuaci_logged_in.png", full_page=True)
        
        # 如果登录成功，访问各页面
        if "/login" not in current_url and "验证码" not in body_text:
            print("\n登录成功！开始分析各页面...")
            
            # 尝试访问可能的页面
            paths = [
                "/app",
                "/app/dashboard",
                "/app/workspace",
                "/app/keywords",
                "/app/topics",
                "/app/content",
                "/app/monitor",
                "/app/automation",
                "/app/settings",
            ]
            
            for path in paths:
                try:
                    print(f"\n访问 {path}...")
                    await page.goto(f"https://www.zhuaci.com{path}", timeout=15000)
                    await page.wait_for_timeout(2000)
                    
                    url = page.url
                    text = await page.evaluate("() => document.body.innerText")
                    
                    if "404" in text or "not found" in text.lower():
                        print(f"  404")
                    else:
                        print(f"  OK: {url}")
                        print(f"  内容:")
                        lines = [l.strip() for l in text.split('\n') if l.strip()][:20]
                        for line in lines:
                            if line[:2].strip():
                                print(f"    {line[:60]}")
                        
                        name = path.replace("/app/", "").replace("/", "_") or "home"
                        await page.screenshot(path=f"D:/workspace-java/lenscabin-platform/zhuaci_{name}.png", full_page=True)
                        
                except Exception as e:
                    print(f"  错误: {e}")
        else:
            print("登录可能失败，请手动确认")
        
        await browser.close()

asyncio.run(login_and_analyze())

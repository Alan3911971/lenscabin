import asyncio
from playwright.async_api import async_playwright

async def login_and_analyze():
    async with async_playwright() as p:
        browser = await p.chromium.launch(headless=True)
        page = await browser.new_page(viewport={"width": 1920, "height": 1080})
        
        # 1. 访问登录页
        print("正在访问抓词GEO...")
        await page.goto("https://www.zhuaci.com/app/articles", timeout=30000)
        await page.wait_for_timeout(2000)
        
        # 2. 尝试登录
        print("尝试登录...")
        
        # 检查是否有登录表单
        phone_input = await page.query_selector("input[name='phone']")
        if phone_input:
            print("找到手机号输入框")
            await phone_input.fill("18652915025")
            await page.wait_for_timeout(500)
            
            # 点击获取验证码按钮
            code_btn = await page.query_selector("button:has-text('获取验证码')")
            if code_btn:
                await code_btn.click()
                print("已点击获取验证码")
                await page.wait_for_timeout(2000)
                
                # 尝试密码登录
                pwd_tab = await page.query_selector("button:has-text('密码登录')")
                if pwd_tab:
                    await pwd_tab.click()
                    await page.wait_for_timeout(500)
                    
                    # 输入密码
                    pwd_input = await page.query_selector("input[name='password']")
                    if pwd_input:
                        await pwd_input.fill("Su001912")
                        print("已输入密码")
                        
                        # 点击登录
                        login_btn = await page.query_selector("button:has-text('登录')")
                        if login_btn:
                            await login_btn.click()
                            print("已点击登录按钮")
                            await page.wait_for_timeout(3000)
        
        # 截图登录后状态
        await page.screenshot(path="D:/workspace-java/lenscabin-platform/zhuaci_after_login.png", full_page=True)
        print("登录后截图已保存")
        
        # 获取当前页面URL
        url = page.url
        print(f"当前URL: {url}")
        
        # 获取页面文本
        body_text = await page.evaluate("() => document.body.innerText")
        lines = [l.strip() for l in body_text.split('\n') if l.strip()]
        print(f"\n页面内容（前80行）:")
        for i, line in enumerate(lines[:80]):
            print(f"  {i+1}. {line[:80]}")
        
        # 尝试导航到其他页面
        pages_to_visit = [
            "/app/keywords",
            "/app/topics", 
            "/app/content",
            "/app/monitor",
            "/app/automation",
            "/app/config",
            "/app/members",
            "/app/publish",
            "/app/settings/account",
            "/app/settings/team",
            "/app/settings/api",
        ]
        
        for path in pages_to_visit:
            try:
                print(f"\n{'='*50}")
                print(f"访问: {path}")
                await page.goto(f"https://www.zhuaci.com{path}", timeout=15000)
                await page.wait_for_timeout(2000)
                
                current_url = page.url
                body_text = await page.evaluate("() => document.body.innerText")
                lines = [l.strip() for l in body_text.split('\n') if l.strip()]
                
                if "404" in body_text or "This page could not be found" in body_text:
                    print(f"  状态: 404 Not Found")
                else:
                    print(f"  状态: OK")
                    print(f"  内容（前30行）:")
                    for line in lines[:30]:
                        if line.strip():
                            print(f"    {line[:70]}")
                
                # 截图
                name = path.replace("/app/", "").replace("/", "_")
                await page.screenshot(path=f"D:/workspace-java/lenscabin-platform/zhuaci_{name}.png", full_page=True)
                
            except Exception as e:
                print(f"  错误: {e}")
        
        await browser.close()
        print("\n分析完成!")

asyncio.run(login_and_analyze())

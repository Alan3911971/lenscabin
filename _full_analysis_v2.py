import asyncio
from playwright.async_api import async_playwright

async def full_analysis():
    async with async_playwright() as p:
        browser = await p.chromium.launch(headless=True)
        context = await browser.new_context(viewport={"width": 1920, "height": 1080})
        page = await context.new_page()
        
        # 登录
        print("登录中...")
        await page.goto("https://www.zhuaci.com/app/login", timeout=30000)
        await page.wait_for_timeout(1000)
        
        # 切换到密码登录
        await page.click("text=密码登录")
        await page.wait_for_timeout(500)
        
        # 填写表单
        await page.fill("input[name='phone']", "18652915025")
        await page.fill("input[name='password']", "Su001912")
        await page.click("button[type='submit']")
        
        # 等待登录成功 - 检查URL变化或内容变化
        print("等待登录...")
        for i in range(10):
            await page.wait_for_timeout(1000)
            url = page.url
            print(f"  {i+1}s: {url}")
            if "/login" not in url:
                print("  -> 登录成功!")
                break
        
        # 验证登录
        if "/login" in page.url:
            print("登录失败，尝试其他方式...")
            await page.screenshot(path="D:/workspace-java/lenscabin-platform/login_status.png")
            
            # 获取页面内容
            body = await page.evaluate("() => document.body.innerText")
            print(body[:300])
        else:
            # 登录成功，开始分析
            print("\n开始分析页面...")
            
            # 1. 创作/关键词页面
            print("\n" + "="*60)
            print("【创作/关键词分组页面】")
            print("="*60)
            
            body = await page.evaluate("() => document.body.innerText")
            lines = [l.strip() for l in body.split('\n') if l.strip()]
            for line in lines[:120]:
                print(f"  {line[:80]}")
            
            await page.screenshot(path="D:/workspace-java/lenscabin-platform/zhuaci_create.png", full_page=True)
            
            # 2. 点击监测
            print("\n\n点击监测菜单...")
            monitor_link = await page.query_selector("text=监测")
            if monitor_link:
                await monitor_link.click()
                await page.wait_for_timeout(2000)
                
                print("\n" + "="*60)
                print("【监测页面】")
                print("="*60)
                
                body = await page.evaluate("() => document.body.innerText")
                lines = [l.strip() for l in body.split('\n') if l.strip()]
                for line in lines[:100]:
                    print(f"  {line[:80]}")
                
                await page.screenshot(path="D:/workspace-java/lenscabin-platform/zhuaci_monitor.png", full_page=True)
            
            # 3. 点击自动化
            print("\n\n点击自动化菜单...")
            auto_link = await page.query_selector("text=自动化")
            if auto_link:
                await auto_link.click()
                await page.wait_for_timeout(2000)
                
                print("\n" + "="*60)
                print("【自动化页面】")
                print("="*60)
                
                body = await page.evaluate("() => document.body.innerText")
                lines = [l.strip() for l in body.split('\n') if l.strip()]
                for line in lines[:100]:
                    print(f"  {line[:80]}")
                
                await page.screenshot(path="D:/workspace-java/lenscabin-platform/zhuaci_automation.png", full_page=True)
            
            # 4. 点击配置
            print("\n\n点击配置菜单...")
            config_link = await page.query_selector("text=配置")
            if config_link:
                await config_link.click()
                await page.wait_for_timeout(2000)
                
                print("\n" + "="*60)
                print("【配置页面】")
                print("="*60)
                
                body = await page.evaluate("() => document.body.innerText")
                lines = [l.strip() for l in body.split('\n') if l.strip()]
                for line in lines[:100]:
                    print(f"  {line[:80]}")
                
                await page.screenshot(path="D:/workspace-java/lenscabin-platform/zhuaci_config.png", full_page=True)
            
            # 5. 点击成员
            print("\n\n点击成员菜单...")
            member_link = await page.query_selector("text=成员")
            if member_link:
                await member_link.click()
                await page.wait_for_timeout(2000)
                
                print("\n" + "="*60)
                print("【成员页面】")
                print("="*60)
                
                body = await page.evaluate("() => document.body.innerText")
                lines = [l.strip() for l in body.split('\n') if l.strip()]
                for line in lines[:100]:
                    print(f"  {line[:80]}")
                
                await page.screenshot(path="D:/workspace-java/lenscabin-platform/zhuaci_members.png", full_page=True)
            
            # 6. 点击分发
            print("\n\n点击分发菜单...")
            pub_link = await page.query_selector("text=分发")
            if pub_link:
                await pub_link.click()
                await page.wait_for_timeout(2000)
                
                print("\n" + "="*60)
                print("【分发页面】")
                print("="*60)
                
                body = await page.evaluate("() => document.body.innerText")
                lines = [l.strip() for l in body.split('\n') if l.strip()]
                for line in lines[:100]:
                    print(f"  {line[:80]}")
                
                await page.screenshot(path="D:/workspace-java/lenscabin-platform/zhuaci_publish.png", full_page=True)
        
        await browser.close()
        print("\n\n分析完成!")

asyncio.run(full_analysis())

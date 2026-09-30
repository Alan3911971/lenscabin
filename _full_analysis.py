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
        await page.click("button:has-text('登录')")
        await page.wait_for_timeout(3000)
        
        print(f"登录后URL: {page.url}\n")
        
        # 获取当前页面完整内容
        print("=" * 60)
        print("【创作页面 - 关键词分组】")
        print("=" * 60)
        await page.wait_for_timeout(1000)
        
        # 侧边栏
        sidebar_items = await page.query_selector_all("[class*='sidebar'] [class*='item'], nav a, [class*='nav'] a")
        print("\n侧边栏菜单:")
        for item in sidebar_items[:20]:
            try:
                text = (await item.inner_text()).strip()[:20]
                if text:
                    print(f"  - {text}")
            except:
                pass
        
        # 主要内容
        body = await page.evaluate("() => document.body.innerText")
        print("\n页面主要内容:")
        lines = [l.strip() for l in body.split('\n') if l.strip()]
        for line in lines[:100]:
            if line.strip():
                print(f"  {line[:80]}")
        
        # 截图
        await page.screenshot(path="D:/workspace-java/lenscabin-platform/zhuaci_create.png", full_page=True)
        print("\n截图已保存: zhuaci_create.png")
        
        # 访问其他页面
        pages = [
            ("/app/monitor", "监测"),
            ("/app/automation", "自动化"),
            ("/app/config", "配置"),
            ("/app/members", "成员"),
            ("/app/publish", "分发"),
        ]
        
        for path, name in pages:
            print(f"\n{'=' * 60}")
            print(f"【{name}页面】")
            print('=' * 60)
            
            await page.goto(f"https://www.zhuaci.com{path}", timeout=15000)
            await page.wait_for_timeout(2000)
            
            body = await page.evaluate("() => document.body.innerText")
            lines = [l.strip() for l in body.split('\n') if l.strip()]
            
            print("\n页面内容:")
            for line in lines[:80]:
                if line.strip():
                    print(f"  {line[:80]}")
            
            # 截图
            fname = name
            await page.screenshot(path=f"D:/workspace-java/lenscabin-platform/zhuaci_{fname}.png", full_page=True)
            print(f"\n截图已保存: zhuaci_{fname}.png")
        
        await browser.close()
        print("\n分析完成!")

asyncio.run(full_analysis())

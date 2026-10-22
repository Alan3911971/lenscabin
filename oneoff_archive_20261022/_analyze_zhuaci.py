import asyncio
from playwright.async_api import async_playwright

async def analyze_page(url):
    async with async_playwright() as p:
        browser = await p.chromium.launch(headless=True)
        page = await browser.new_page(viewport={"width": 1920, "height": 1080})
        
        print(f"=== 访问页面: {url} ===\n")
        
        # 获取页面内容
        content = await page.content()
        
        # 获取主要元素信息
        title = await page.title()
        print(f"页面标题: {title}\n")
        
        # 获取侧边栏结构
        sidebar = await page.query_selector_all(".sidebar-item, .nav-item, [class*='nav'], [class*='menu'], [class*='sidebar']")
        print(f"=== 侧边栏菜单 ({len(sidebar)} 个) ===")
        for item in sidebar[:20]:
            try:
                text = await item.inner_text()
                tag = await item.evaluate("el => el.tagName")
                href = await item.evaluate("el => el.getAttribute('href') or el.getAttribute('onclick')")
                if text.strip():
                    print(f"  [{tag}] {text.strip()[:50]} -> {href}")
            except:
                pass
        
        # 获取主要内容区域
        print(f"\n=== 主要内容区域 ===")
        
        # 获取卡片/列表项
        cards = await page.query_selector_all(".card, .item, [class*='card'], [class*='list-item']")
        print(f"卡片/列表项数量: {len(cards)}")
        
        # 获取按钮
        buttons = await page.query_selector_all("button, .btn, [class*='btn']")
        print(f"按钮数量: {len(buttons)}")
        
        # 获取输入框
        inputs = await page.query_selector_all("input, textarea, select")
        print(f"输入控件数量: {len(inputs)}")
        
        # 获取图表容器
        charts = await page.query_selector_all("canvas, svg, [class*='chart'], [class*='graph']")
        print(f"图表数量: {len(charts)}")
        
        # 截取页面截图
        await page.screenshot(path="D:/workspace-java/lenscabin-platform/zhuaci_full_analysis.png", full_page=True)
        print(f"\n完整截图已保存: zhuaci_full_analysis.png")
        
        await browser.close()

async def main():
    await analyze_page("https://www.zhuaci.com/app/articles")

asyncio.run(main())

import asyncio
from playwright.async_api import async_playwright

async def screenshot_page(url, path):
    async with async_playwright() as p:
        browser = await p.chromium.launch(headless=True)
        page = await browser.new_page(viewport={"width": 1920, "height": 1080})
        await page.goto(url, timeout=30000)
        await page.wait_for_load_state("networkidle")
        await asyncio.sleep(2)  # 等待动态内容加载
        await page.screenshot(path=path, full_page=True)
        print(f"截图已保存: {path}")
        await browser.close()

async def main():
    base_url = "https://www.zhuaci.com"
    pages = [
        ("/app/articles", "D:/workspace-java/lenscabin-platform/zhuaci_articles.png"),
        ("/app/keywords", "D:/workspace-java/lenscabin-platform/zhuaci_keywords.png"),
        ("/app/topics", "D:/workspace-java/lenscabin-platform/zhuaci_topics.png"),
        ("/app/content", "D:/workspace-java/lenscabin-platform/zhuaci_content.png"),
        ("/app/monitor", "D:/workspace-java/lenscabin-platform/zhuaci_monitor.png"),
        ("/app/automation", "D:/workspace-java/lenscabin-platform/zhuaci_automation.png"),
        ("/app/config", "D:/workspace-java/lenscabin-platform/zhuaci_config.png"),
        ("/app/members", "D:/workspace-java/lenscabin-platform/zhuaci_members.png"),
        ("/app/publish", "D:/workspace-java/lenscabin-platform/zhuaci_publish.png"),
    ]
    
    for path, file_path in pages:
        try:
            await screenshot_page(base_url + path, file_path)
        except Exception as e:
            print(f"截图失败 {path}: {e}")

asyncio.run(main())

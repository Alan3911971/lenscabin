import asyncio
from playwright.async_api import async_playwright

async def analyze_page_detailed(url, name):
    async with async_playwright() as p:
        browser = await p.chromium.launch(headless=True)
        page = await browser.new_page(viewport={"width": 1920, "height": 1080})
        
        print(f"\n{'='*60}")
        print(f"=== 分析页面: {name} - {url} ===")
        print(f"{'='*60}\n")
        
        try:
            await page.goto(url, timeout=30000, wait_until="networkidle")
            await asyncio.sleep(3)  # 等待动态内容渲染
            
            title = await page.title()
            print(f"[页面标题] {title}\n")
            
            # 等待主要内容加载
            await page.wait_for_timeout(2000)
            
            # 获取 body 文本内容（用于了解页面结构）
            body_text = await page.evaluate("() => document.body.innerText")
            lines = [l.strip() for l in body_text.split('\n') if l.strip()]
            print(f"[页面文本内容 - 前50行]")
            for i, line in enumerate(lines[:50]):
                print(f"  {i+1}. {line[:80]}")
            
            # 获取所有链接
            print(f"\n[页面链接]")
            links = await page.query_selector_all("a[href]")
            for link in links[:15]:
                try:
                    text = (await link.inner_text()).strip()[:30]
                    href = await link.get_attribute("href")
                    if text and href:
                        print(f"  {text} -> {href}")
                except:
                    pass
            
            # 获取所有按钮
            print(f"\n[页面按钮]")
            buttons = await page.query_selector_all("button")
            for btn in buttons[:20]:
                try:
                    text = (await btn.inner_text()).strip()[:30]
                    if text:
                        print(f"  [按钮] {text}")
                except:
                    pass
            
            # 获取输入框
            print(f"\n[输入框]")
            inputs = await page.query_selector_all("input, textarea, select")
            for inp in inputs[:15]:
                try:
                    inp_type = await inp.get_attribute("type") or await inp.evaluate("el => el.tagName")
                    placeholder = await inp.get_attribute("placeholder") or ""
                    name_attr = await inp.get_attribute("name") or ""
                    print(f"  [{inp_type}] name={name_attr}, placeholder={placeholder}")
                except:
                    pass
            
            # 获取所有 div class（了解CSS框架）
            print(f"\n[主要CSS类]")
            classes = await page.evaluate("""
                () => {
                    const classes = new Set();
                    document.querySelectorAll('*').forEach(el => {
                        el.classList.forEach(c => {
                            if (c.length > 3 && c.length < 30) classes.add(c);
                        });
                    });
                    return Array.from(classes).slice(0, 30);
                }
            """)
            print(f"  {', '.join(classes[:30])}")
            
        except Exception as e:
            print(f"[错误] {e}")
        
        # 截图
        screenshot_path = f"D:/workspace-java/lenscabin-platform/zhuaci_{name}.png"
        await page.screenshot(path=screenshot_path, full_page=True)
        print(f"\n[截图已保存] {screenshot_path}")
        
        await browser.close()

async def main():
    pages = [
        ("https://www.zhuaci.com/app/articles", "articles"),
        ("https://www.zhuaci.com/app/keywords", "keywords"),
        ("https://www.zhuaci.com/app/topics", "topics"),
        ("https://www.zhuaci.com/app/content", "content"),
        ("https://www.zhuaci.com/app/monitor", "monitor"),
        ("https://www.zhuaci.com/app/automation", "automation"),
        ("https://www.zhuaci.com/app/config", "config"),
        ("https://www.zhuaci.com/app/members", "members"),
        ("https://www.zhuaci.com/app/publish", "publish"),
    ]
    
    for url, name in pages:
        await analyze_page_detailed(url, name)
        await asyncio.sleep(1)

asyncio.run(main())

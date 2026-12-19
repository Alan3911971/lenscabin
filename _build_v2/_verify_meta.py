from playwright.sync_api import sync_playwright
import json

with sync_playwright() as p:
    b = p.chromium.launch(args=["--no-sandbox", "--no-zygote"])
    ctx = b.new_context(
        viewport={"width": 1440, "height": 900},
        device_scale_factor=2,
        ignore_https_errors=True,
    )
    page = ctx.new_page()
    page.goto("https://lenscabin.com/", wait_until="networkidle", timeout=60000)
    page.wait_for_timeout(3500)
    info = page.evaluate(
        """() => {
        const cards = Array.from(document.querySelectorAll('.pcard'));
        return cards.slice(0, 10).map(c => {
            const pn = c.querySelector('.pname');
            const pm = c.querySelector('.pmeta');
            return {
                name: pn ? pn.textContent.trim().slice(0, 16) : null,
                meta: pm ? pm.textContent.trim() : null,
                metaColor: pm ? getComputedStyle(pm).color : null,
                metaSize: pm ? getComputedStyle(pm).fontSize : null,
            };
        });
    }"""
    )
    print(json.dumps(info, indent=2, ensure_ascii=False))
    print("TOTAL_CARDS_WITH_META:", sum(1 for x in info if x["meta"]))
    card = page.query_selector(".pcard")
    if card:
        card.screenshot(path="/tmp/meta_card.png")
    b.close()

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
        const pact = document.querySelector('.pcard .pact');
        if (!pact) return 'NO_PACT';
        const kids = Array.from(pact.children).map(el => ({
            tag: el.tagName, cls: el.className,
            text: el.textContent.trim(),
            bg: getComputedStyle(el).backgroundColor,
            color: getComputedStyle(el).color,
            w: Math.round(el.getBoundingClientRect().width),
            h: Math.round(el.getBoundingClientRect().height),
        }));
        const bn = pact.querySelector('.btn-buy-now');
        const pr = pact.querySelector('.pactrow');
        const rowKids = pr ? Array.from(pr.children).map(el => ({
            cls: el.className, text: el.textContent.trim(),
            bg: getComputedStyle(el).backgroundColor,
            w: Math.round(el.getBoundingClientRect().width),
        })) : null;
        return {
            pact_flexDirection: getComputedStyle(pact).flexDirection,
            pact_children: kids,
            pactrow_exists: !!pr,
            pactrow_children: rowKids,
            buynow_visible: bn ? (bn.offsetParent !== null && !bn.hasAttribute('hidden')) : false,
        };
    }"""
    )
    print(json.dumps(info, indent=2, ensure_ascii=False))
    card = page.query_selector(".pcard")
    if card:
        card.screenshot(path="/tmp/pact_card.png")
    grid = page.query_selector(".product-grid, .pgrid")
    if grid:
        grid.screenshot(path="/tmp/pact_grid.png")
    b.close()

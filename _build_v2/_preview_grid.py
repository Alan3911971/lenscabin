from playwright.sync_api import sync_playwright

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
    page.add_style_tag(
        content=(
            ".pcard .pimg{aspect-ratio:3/2!important}"
            ".pcard .pimg img{padding:32px!important}"
        )
    )
    page.wait_for_timeout(1000)
    grid = page.query_selector(".product-grid, .pgrid")
    if grid:
        grid.screenshot(path="/tmp/grid_32p32.png")
    page.screenshot(path="/tmp/full_32p32.png", full_page=False)
    card = page.query_selector(".pcard")
    if card:
        card.screenshot(path="/tmp/card_32p32.png")
    b.close()
print("OK")

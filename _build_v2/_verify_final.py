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
    page.screenshot(path="/tmp/final_full.png")
    card = page.query_selector(".pcard")
    if card:
        card.screenshot(path="/tmp/final_card.png")
    grid = page.query_selector(".product-grid, .pgrid")
    if grid:
        grid.screenshot(path="/tmp/final_grid.png")
    b.close()
print("OK")

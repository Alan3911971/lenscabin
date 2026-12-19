from playwright.sync_api import sync_playwright

combos = [
    ("32_p16", ".pcard .pimg{aspect-ratio:3/2!important}.pcard .pimg img{padding:16px!important}"),
    ("32_p24", ".pcard .pimg img{padding:24px!important}"),
    ("43_p20", ".pcard .pimg{aspect-ratio:4/3!important}.pcard .pimg img{padding:20px!important}"),
    ("32_p32", ".pcard .pimg{aspect-ratio:3/2!important}.pcard .pimg img{padding:32px!important}"),
]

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
    card = page.query_selector(".pcard")
    for name, css in combos:
        page.add_style_tag(content=css)
        page.wait_for_timeout(800)
        if card:
            card.screenshot(path=f"/tmp/c_{name}.png")
    b.close()
print("OK")

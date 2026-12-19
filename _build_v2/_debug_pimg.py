from playwright.sync_api import sync_playwright
import json

with sync_playwright() as p:
    b = p.chromium.launch(args=["--no-sandbox", "--no-zygote"])
    ctx = b.new_context(viewport={"width": 1440, "height": 900}, ignore_https_errors=True)
    page = ctx.new_page()
    page.goto("https://lenscabin.com/", wait_until="networkidle", timeout=60000)
    page.wait_for_timeout(3000)
    info = page.evaluate(
        """() => {
        const el = document.querySelector('.pcard .pimg');
        if (!el) return 'NO_PIMG';
        const cs = getComputedStyle(el);
        const img = el.querySelector('img');
        const ics = img ? getComputedStyle(img) : null;
        const r = el.getBoundingClientRect();
        const ir = img ? img.getBoundingClientRect() : null;
        return {
            pimg_aspectRatio: cs.aspectRatio,
            pimg_width: Math.round(r.width),
            pimg_height: Math.round(r.height),
            pimg_ratio: (r.width / r.height).toFixed(3),
            img_padding: ics ? ics.padding : null,
            img_objectFit: ics ? ics.objectFit : null,
            img_w: ir ? Math.round(ir.width) : null,
            img_h: ir ? Math.round(ir.height) : null,
        };
    }"""
    )
    print(json.dumps(info, indent=2, ensure_ascii=False))
    b.close()

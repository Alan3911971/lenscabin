# -*- coding: utf-8 -*-
"""开源中国：勾选协议 → dump 第三方图标区 → 依次鼠标点击三个图标，看是否跳转到扫码页。"""
import os
import time

from playwright.sync_api import sync_playwright

UA = ('Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 '
      '(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36')
CHROME = '/root/.cache/ms-playwright/chromium-1223/chrome-linux64/chrome'
OUT = '/tmp/wbos'
os.makedirs(OUT, exist_ok=True)

JS_DUMP = """
() => {
  const r = { boxes: [], cbs: [] };
  document.querySelectorAll('*').forEach(el => {
    const b = el.getBoundingClientRect();
    if (b.y > 570 && b.y < 670 && b.width >= 18 && b.width <= 80 && b.height >= 18 && b.height <= 80) {
      r.boxes.push({ tag: el.tagName, cls: (el.getAttribute('class')||'').slice(0,70),
                     href: (el.getAttribute('href')||'').slice(0,110),
                     x: Math.round(b.x), y: Math.round(b.y), w: Math.round(b.width), h: Math.round(b.height),
                     html: (el.outerHTML||'').slice(0, 260) });
    }
  });
  document.querySelectorAll('input[type=checkbox]').forEach(el => {
    const b = el.getBoundingClientRect();
    r.cbs.push({ checked: el.checked, x: Math.round(b.x), y: Math.round(b.y) });
  });
  return r;
}
"""

JS_CHECK = """
() => { let n = 0; document.querySelectorAll('input[type=checkbox]').forEach(c => { if (!c.checked) { c.click(); n++; } }); return n; }
"""


def decode(path):
    import cv2
    img = cv2.imread(path)
    if img is None:
        return None
    det = cv2.QRCodeDetector()
    g = cv2.cvtColor(img, cv2.COLOR_BGR2GRAY)
    for pn, im in (('raw', g), ('otsu', cv2.threshold(g, 0, 255, cv2.THRESH_BINARY + cv2.THRESH_OTSU)[1])):
        for s in (1, 2, 3, 4, 6, 8):
            x = im if s == 1 else cv2.resize(im, None, fx=s, fy=s, interpolation=cv2.INTER_CUBIC)
            try:
                t, _, _ = det.detectAndDecode(x)
                if t:
                    return '%s x%d %s' % (pn, s, t[:80])
            except Exception:
                pass
    return None


def main():
    with sync_playwright() as pw:
        ctx = pw.chromium.launch_persistent_context(
            user_data_dir='/tmp/osc_ud2', headless=False, executable_path=CHROME,
            args=['--no-sandbox', '--disable-dev-shm-usage', '--disable-gpu'],
            user_agent=UA, viewport={'width': 1280, 'height': 900})
        page = ctx.pages[0]
        page.goto('https://www.oschina.net/home/login', timeout=45000, wait_until='domcontentloaded')
        time.sleep(7)
        d = page.evaluate(JS_DUMP)
        print('=== BOXES y570-670 ===')
        for b in d['boxes']:
            print(b['tag'], b['cls'][:45], 'href=', b['href'], 'box=', b['x'], b['y'], b['w'], b['h'])
            print('    html:', b['html'][:200].replace('\n', ' '))
        print('=== CHECKBOXES ===', d['cbs'])
        n = page.evaluate(JS_CHECK)
        print('CHECKED', n)
        time.sleep(1)
        # 依次鼠标点击三个候选中心
        cands = []
        for b in d['boxes']:
            if b['w'] >= 24 and b['w'] <= 50 and b['h'] >= 24 and b['h'] <= 50:
                cands.append((b['x'] + b['w'] // 2, b['y'] + b['h'] // 2, b['tag'], b['cls'][:30]))
        # 去重
        seen, uniq = set(), []
        for c in cands:
            if (c[0], c[1]) in seen:
                continue
            seen.add((c[0], c[1]))
            uniq.append(c)
        print('=== CANDIDATES ===', uniq)
        for cx, cy, tag, cls in uniq:
            print('--- click %d,%d (%s %s) ---' % (cx, cy, tag, cls), flush=True)
            try:
                page.mouse.click(cx, cy)
            except Exception as e:
                print('  CLICK_ERR', str(e)[:60])
                continue
            time.sleep(6)
            pages_now = page.context.pages
            print('  pages=', len(pages_now), 'urls=', [p.url[:70] for p in pages_now])
            cur = pages_now[-1]
            shot = '%s/osc_c%d_%d.png' % (OUT, cx, cy)
            try:
                cur.screenshot(path=shot, timeout=15000, animations='disabled')
                print('  DECODE=', decode(shot) or 'NONE')
            except Exception as e:
                print('  SHOT_ERR', str(e)[:60])
            if len(pages_now) > 1:
                try:
                    pages_now[-1].close()
                except Exception:
                    pass
            time.sleep(1)
        ctx.close()


if __name__ == '__main__':
    main()

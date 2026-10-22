# -*- coding: utf-8 -*-
"""飞书专项：截图机制卡死 → 试三条绕开路径。

三条候选：
  A. canvas.toDataURL() 直接从 DOM 取像素（完全不碰 Playwright 截图）
  B. CDP Page.captureScreenshot（绕开 Playwright 的"等稳定帧/等字体"逻辑）
  C. 现有 _safe_shot（animations='disabled'），确认是否仍 timeout

判定：cv2 放大序列 (1,2,3,4,6,8) + otsu 二值化，解出 {"qrlogin":...} 才算成功。
"""
import base64
import os
import time

from playwright.sync_api import sync_playwright

UA = ('Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 '
      '(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36')
CHROME = '/root/.cache/ms-playwright/chromium-1223/chrome-linux64/chrome'
URL = 'https://accounts.feishu.cn/'
OUT = '/tmp/fsdiag'
os.makedirs(OUT, exist_ok=True)

# 枚举主 frame + 所有同源 iframe 里的 canvas
JS_CANVAS = """
() => {
  const out = [];
  const walk = (doc, tag) => {
    let cs;
    try { cs = doc.querySelectorAll('canvas'); } catch (e) { return; }
    cs.forEach((c, i) => {
      const b = c.getBoundingClientRect();
      let data = null;
      try { data = c.toDataURL('image/png'); } catch (e) { data = 'ERR:' + String(e).slice(0, 60); }
      out.push({ where: tag, idx: i, cw: c.width, ch: c.height,
                 bx: Math.round(b.x), by: Math.round(b.y),
                 bw: Math.round(b.width), bh: Math.round(b.height),
                 cls: (c.getAttribute('class') || '').slice(0, 60),
                 id: (c.getAttribute('id') || '').slice(0, 40),
                 data: data });
    });
  };
  walk(document, 'main');
  document.querySelectorAll('iframe').forEach((f, i) => {
    try { walk(f.contentDocument, 'iframe' + i); } catch (e) { out.push({ where: 'iframe' + i, err: String(e).slice(0, 60) }); }
  });
  return out;
}
"""

JS_IMG = """
() => {
  const out = [];
  document.querySelectorAll('img').forEach(im => {
    const b = im.getBoundingClientRect();
    if (b.width < 40 || b.height < 40) return;
    out.push({ src: (im.getAttribute('src') || '').slice(0, 120),
               bx: Math.round(b.x), by: Math.round(b.y),
               bw: Math.round(b.width), bh: Math.round(b.height) });
  });
  return out;
}
"""


def decode(path):
    import cv2
    img = cv2.imread(path)
    if img is None:
        return None
    det = cv2.QRCodeDetector()
    g = cv2.cvtColor(img, cv2.COLOR_BGR2GRAY)
    for pn, im in (('raw', g),
                   ('otsu', cv2.threshold(g, 0, 255, cv2.THRESH_BINARY + cv2.THRESH_OTSU)[1])):
        for s in (1, 2, 3, 4, 6, 8):
            x = im if s == 1 else cv2.resize(im, None, fx=s, fy=s, interpolation=cv2.INTER_CUBIC)
            try:
                t, _, _ = det.detectAndDecode(x)
                if t:
                    return '%s x%d %s' % (pn, s, t[:100])
            except Exception:
                pass
    return None


def main():
    with sync_playwright() as pw:
        ctx = pw.chromium.launch_persistent_context(
            user_data_dir='/tmp/fs_ud2', headless=True, executable_path=CHROME,
            args=['--no-sandbox', '--disable-dev-shm-usage', '--disable-gpu'],
            user_agent=UA, viewport={'width': 1280, 'height': 900})
        page = ctx.pages[0]
        print('--- goto', URL, flush=True)
        try:
            page.goto(URL, timeout=45000, wait_until='domcontentloaded')
        except Exception as e:
            print('GOTO_ERR', str(e)[:120])
        time.sleep(8)
        print('URL NOW:', page.url[:120], flush=True)

        # ---- A. canvas.toDataURL ----
        print('=== A. CANVAS ===', flush=True)
        cs = page.evaluate(JS_CANVAS)
        print('canvas count =', len(cs))
        for c in cs:
            print('  [%s#%d] canvas=%dx%d box=(%d,%d %dx%d) cls=%s id=%s' % (
                c.get('where'), c.get('idx', -1), c.get('cw', 0), c.get('ch', 0),
                c.get('bx', 0), c.get('by', 0), c.get('bw', 0), c.get('bh', 0),
                c.get('cls', ''), c.get('id', '')), flush=True)
            d = c.get('data')
            if not d:
                print('     no data (err=%s)' % c.get('err', '?'))
                continue
            if not d.startswith('data:image'):
                print('     toDataURL FAIL:', str(d)[:80])
                continue
            p = '%s/canvas_%s_%d.png' % (OUT, c.get('where'), c.get('idx', 0))
            try:
                raw = base64.b64decode(d.split(',', 1)[1])
                open(p, 'wb').write(raw)
                print('     saved %d bytes -> %s' % (len(raw), p))
                print('     DECODE =', decode(p) or 'NONE')
            except Exception as e:
                print('     SAVE_ERR', str(e)[:80])

        # ---- IMG 型码（对照）----
        print('=== IMGS ===', flush=True)
        for im in page.evaluate(JS_IMG):
            print('  ', im)

        # ---- B. CDP captureScreenshot ----
        print('=== B. CDP ===', flush=True)
        try:
            cdp = ctx.new_cdp_session(page)
            res = cdp.send('Page.captureScreenshot', {'format': 'png', 'fromSurface': False})
            p = '%s/cdp.png' % OUT
            open(p, 'wb').write(base64.b64decode(res['data']))
            print('  cdp saved', os.path.getsize(p), 'bytes')
            print('  CDP DECODE(full) =', decode(p) or 'NONE')
            # 按裁剪区裁一块再解
            try:
                from PIL import Image
                im2 = Image.open(p)
                w, h = im2.size
                x1, y1, x2, y2 = (0.19, 0.39, 0.41, 0.66)
                crop = im2.crop((int(w * x1), int(h * y1), int(w * x2), int(h * y2)))
                crop = crop.resize((crop.width * 3, crop.height * 3), Image.LANCZOS)
                pc = '%s/cdp_crop.png' % OUT
                crop.save(pc)
                print('  CDP DECODE(crop) =', decode(pc) or 'NONE')
            except Exception as e:
                print('  CROP_ERR', str(e)[:80])
        except Exception as e:
            print('  CDP_ERR', str(e)[:120])

        # ---- C. 现有 _safe_shot ----
        print('=== C. PLAYWRIGHT SCREENSHOT ===', flush=True)
        for kw in ({}, {'animations': 'disabled'}):
            t0 = time.time()
            p = '%s/pw_%s.png' % (OUT, 'plain' if not kw else 'anim')
            try:
                page.screenshot(path=p, timeout=20000, **kw)
                print('  OK %s %.1fs %d bytes' % (kw, time.time() - t0, os.path.getsize(p)))
                print('  DECODE =', decode(p) or 'NONE')
            except Exception as e:
                print('  TIMEOUT/ERR %s after %.1fs: %s' % (kw, time.time() - t0, str(e)[:100]))
        ctx.close()


if __name__ == '__main__':
    main()

# -*- coding: utf-8 -*-
"""飞书专项 v2：复现生产环境（有头 + DISPLAY=:55）验证三条取图路径。

v1（headless）结论：
  - Playwright screenshot 两种都 Timeout 在 "waiting for font"
  - CDP Page.captureScreenshot 成功，整页 raw x1 即解出 {"qrlogin":{"token":...}}
  - canvas.toDataURL 拿到 3244B 但解不出（疑 RGBA 透明底 → cv2 读成全黑）

v2 必须验证：生产是有头模式，CDP 的 fromSurface 行为在有无 surface 时不同，
所以 fromSurface=True/False 都要试；canvas 图必须白底合成后再解。
"""
import base64
import os
import time

from playwright.sync_api import sync_playwright

UA = ('Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 '
      '(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36')
CHROME = '/root/.cache/ms-playwright/chromium-1223/chrome-linux64/chrome'
URL = 'https://accounts.feishu.cn/'
OUT = '/tmp/fsdiag2'
os.makedirs(OUT, exist_ok=True)

JS_CANVAS = """
() => {
  const out = [];
  document.querySelectorAll('canvas').forEach((c, i) => {
    const b = c.getBoundingClientRect();
    let data = null;
    try { data = c.toDataURL('image/png'); } catch (e) { data = 'ERR:' + String(e).slice(0, 60); }
    out.push({ idx: i, cw: c.width, ch: c.height,
               bx: Math.round(b.x), by: Math.round(b.y),
               bw: Math.round(b.width), bh: Math.round(b.height), data: data });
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


def flatten_white(src, dst):
    """RGBA 透明底合成到白底（canvas.toDataURL 常见透明背景，cv2 直读=全黑）"""
    from PIL import Image
    im = Image.open(src)
    if im.mode in ('RGBA', 'LA', 'P'):
        im = im.convert('RGBA')
        bg = Image.new('RGBA', im.size, (255, 255, 255, 255))
        bg.alpha_composite(im)
        im = bg.convert('RGB')
    else:
        im = im.convert('RGB')
    im.save(dst)
    return dst


def main():
    with sync_playwright() as pw:
        ctx = pw.chromium.launch_persistent_context(
            user_data_dir='/tmp/fs_ud3', headless=False, executable_path=CHROME,
            args=['--no-sandbox', '--disable-dev-shm-usage', '--disable-gpu'],
            user_agent=UA, viewport={'width': 1280, 'height': 900})
        page = ctx.pages[0]
        print('--- goto (headed, DISPLAY=%s)' % os.environ.get('DISPLAY'), flush=True)
        try:
            page.goto(URL, timeout=45000, wait_until='domcontentloaded')
        except Exception as e:
            print('GOTO_ERR', str(e)[:120])
        time.sleep(8)
        print('URL NOW:', page.url[:120], flush=True)

        # A. canvas（含白底合成）
        print('=== A. CANVAS (flatten) ===', flush=True)
        for c in page.evaluate(JS_CANVAS):
            print('  [#%d] canvas=%dx%d box=(%d,%d %dx%d)' % (
                c['idx'], c['cw'], c['ch'], c['bx'], c['by'], c['bw'], c['bh']))
            d = c.get('data')
            if not d or not d.startswith('data:image'):
                print('     toDataURL FAIL:', str(d)[:80])
                continue
            p = '%s/canvas_%d.png' % (OUT, c['idx'])
            open(p, 'wb').write(base64.b64decode(d.split(',', 1)[1]))
            print('     raw(%d B) DECODE =' % os.path.getsize(p), decode(p) or 'NONE')
            pf = '%s/canvas_%d_flat.png' % (OUT, c['idx'])
            flatten_white(p, pf)
            print('     white-flatten DECODE =', decode(pf) or 'NONE')

        # B. CDP（两种 fromSurface）
        print('=== B. CDP (headed) ===', flush=True)
        for fs in (False, True):
            p = '%s/cdp_fs%s.png' % (OUT, int(fs))
            t0 = time.time()
            try:
                cdp = ctx.new_cdp_session(page)
                res = cdp.send('Page.captureScreenshot',
                               {'format': 'png', 'fromSurface': fs})
                open(p, 'wb').write(base64.b64decode(res['data']))
                sz = os.path.getsize(p)
                print('  fromSurface=%s OK %.1fs %d B' % (fs, time.time() - t0, sz))
                print('     DECODE =', decode(p) or 'NONE')
            except Exception as e:
                print('  fromSurface=%s ERR %.1fs %s' % (fs, time.time() - t0, str(e)[:110]))

        # C. Playwright 原路（确认复现超时）
        print('=== C. PLAYWRIGHT (headed) ===', flush=True)
        for kw in ({}, {'animations': 'disabled'}):
            t0 = time.time()
            p = '%s/pw_%s.png' % (OUT, 'plain' if not kw else 'anim')
            try:
                page.screenshot(path=p, timeout=15000, **kw)
                print('  %s OK %.1fs' % (kw, time.time() - t0), 'DECODE=', decode(p) or 'NONE')
            except Exception as e:
                print('  %s FAIL %.1fs: %s' % (kw, time.time() - t0, str(e)[:90]))
        ctx.close()


if __name__ == '__main__':
    main()

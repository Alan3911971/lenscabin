# -*- coding: utf-8 -*-
"""微博 / 开源中国 专项诊断：找出二维码到底藏在哪（iframe? 点击后? 备用入口?）

用法: python3 _diag_wb_os.py <平台名> [url...]
输出: URL/PAGE/FRAME/EL/CAND/FULL/DECODE 行
"""
import os
import sys
import time

from playwright.sync_api import sync_playwright

UA = ('Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 '
      '(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36')
CHROME = '/root/.cache/ms-playwright/chromium-1223/chrome-linux64/chrome'

JS_LIST = """
() => {
  const out = { imgs: [], iframes: [], canvas: [], svg: [], clicks: [] };
  const vis = el => {
    const r = el.getBoundingClientRect();
    if (r.width < 8 || r.height < 8 || r.top < 0 || r.left < 0) return false;
    if (r.top > 900 || r.left > 1280) return false;
    const st = getComputedStyle(el);
    return st.visibility !== 'hidden' && st.display !== 'none' && st.opacity !== '0';
  };
  document.querySelectorAll('img').forEach(el => {
    if (!vis(el)) return;
    const r = el.getBoundingClientRect();
    const s = ((el.getAttribute('src')||'') + ' ' + (el.className||'') + ' ' + (el.getAttribute('alt')||'')).toLowerCase();
    out.imgs.push({ src: (el.getAttribute('src')||'').slice(0,110), cls: (el.className||'').toString().slice(0,60),
                    box: [Math.round(r.x), Math.round(r.y), Math.round(r.width), Math.round(r.height)], kw: s });
  });
  document.querySelectorAll('iframe').forEach(el => {
    out.iframes.push({ src: (el.getAttribute('src')||'').slice(0,130),
                       box: (()=>{const r=el.getBoundingClientRect();return [Math.round(r.x),Math.round(r.y),Math.round(r.width),Math.round(r.height)];})() });
  });
  document.querySelectorAll('canvas').forEach(el => {
    if (!vis(el)) return;
    const r = el.getBoundingClientRect();
    out.canvas.push({ cls: (el.className||'').toString().slice(0,60),
                      box: [Math.round(r.x), Math.round(r.y), Math.round(r.width), Math.round(r.height)] });
  });
  document.querySelectorAll('svg').forEach(el => {
    if (!vis(el)) return;
    const r = el.getBoundingClientRect();
    const s = ((el.className||'').toString() + ' ' + (el.getAttribute('class')||'') + ' ' +
               (el.parentElement ? (el.parentElement.getAttribute('href')||'')+' '+(el.parentElement.className||'') : '')).toLowerCase();
    out.svg.push({ cls: (el.className||'').toString().slice(0,50),
                   box: [Math.round(r.x), Math.round(r.y), Math.round(r.width), Math.round(r.height)], kw: s });
  });
  // 可点击的登录/扫码相关元素（含 svg 的父级 a/button）
  const kw2 = ['扫码', '二维码', 'wechat', 'weixin', '微信', 'qq', '安全登录', '登录'];
  document.querySelectorAll('a,button,li,span,div,img,i').forEach(el => {
    if (!vis(el)) return;
    const r = el.getBoundingClientRect();
    if (r.width > 400 || r.height > 300) return;
    const t = ((el.innerText||'') + ' ' + (el.getAttribute('href')||'') + ' ' +
               (el.className||'').toString() + ' ' + (el.getAttribute('title')||'')).toLowerCase();
    if (!kw2.some(k => t.includes(k))) return;
    if ((el.innerText||'').trim().length > 14) return;
    out.clicks.push({ tag: el.tagName, txt: (el.innerText||'').trim().slice(0,20),
                      cls: (el.className||'').toString().slice(0,50),
                      box: [Math.round(r.x), Math.round(r.y), Math.round(r.width), Math.round(r.height)],
                      cx: Math.round(r.x + r.width/2), cy: Math.round(r.y + r.height/2) });
  });
  return out;
}
"""


def decode_full(path):
    import cv2
    img = cv2.imread(path)
    if img is None:
        return None
    det = cv2.QRCodeDetector()
    gray = cv2.cvtColor(img, cv2.COLOR_BGR2GRAY)

    def try_one(im):
        try:
            t, _, _ = det.detectAndDecode(im)
            if t:
                return t
        except Exception:
            pass
        try:
            ok, ds, _, _ = det.detectAndDecodeMulti(im)
            if ok:
                for d in (ds or []):
                    if d:
                        return d
        except Exception:
            pass
        return None

    for pn, base in (('raw', gray), ('otsu', cv2.threshold(gray, 0, 255, cv2.THRESH_BINARY + cv2.THRESH_OTSU)[1])):
        for s in (1, 2, 3, 4, 6, 8):
            x = base if s == 1 else cv2.resize(base, None, fx=s, fy=s, interpolation=cv2.INTER_CUBIC)
            r = try_one(x)
            if r:
                return '%s x%d %s' % (pn, s, r[:80])
    h, w = gray.shape[:2]
    for rows, cols in ((2, 2), (3, 3), (4, 4)):
        for ri in range(rows):
            for ci in range(cols):
                sub = gray[int(h * ri / rows):int(h * (ri + 1) / rows),
                           int(w * ci / cols):int(w * (ci + 1) / cols)]
                for s in (3, 6):
                    x = cv2.resize(sub, None, fx=s, fy=s, interpolation=cv2.INTER_CUBIC)
                    r = try_one(x)
                    if r:
                        return 'tile %dx%d@%d,%d x%d %s' % (rows, cols, ri, ci, s, r[:70])
    return None


def run(name, urls, clicks):
    outdir = '/tmp/wbos'
    os.makedirs(outdir, exist_ok=True)
    with sync_playwright() as pw:
        ctx = pw.chromium.launch_persistent_context(
            user_data_dir='/tmp/wbos_ud_%s' % abs(hash(name)), headless=False,
            executable_path=CHROME,
            args=['--no-sandbox', '--disable-dev-shm-usage', '--disable-gpu'],
            user_agent=UA, viewport={'width': 1280, 'height': 900})
        page = ctx.pages[0]
        for url in urls:
            print('URL|%s|%s' % (name, url), flush=True)
            try:
                page.goto(url, timeout=45000, wait_until='domcontentloaded')
            except Exception as e:
                try:
                    page.goto(url, timeout=30000, wait_until='commit')
                except Exception as e2:
                    print('GOTO_ERR|%s|%s' % (name, str(e2)[:80]), flush=True)
                    continue
            time.sleep(7)
            print('PAGE|%s|%s|%s' % (name, page.url[:110], page.title()[:50]), flush=True)
            try:
                body = page.evaluate('document.body?document.body.innerText.slice(0,400):""')
                print('BODY|%s' % (body or '').replace('\n', ' | ')[:330], flush=True)
            except Exception:
                pass
            info = page.evaluate(JS_LIST)
            for it in info['iframes'][:8]:
                print('FRAME|%s|%s|%s' % (name, it['src'], it['box']), flush=True)
            for it in info['imgs'][:14]:
                print('IMG|%s|%s|%s|%s' % (name, it['box'], it['src'][:80], it['cls'][:35]), flush=True)
            for it in info['canvas'][:6]:
                print('CANVAS|%s|%s|%s' % (name, it['box'], it['cls'][:35]), flush=True)
            for it in info['svg'][:10]:
                print('SVG|%s|%s|%s|%s' % (name, it['box'], it['cls'][:30], it['kw'][:45]), flush=True)
            for it in info['clicks'][:16]:
                print('CLICK|%s|%s|%s|%s|cx=%s,cy=%s' % (name, it['tag'], it['txt'], it['cls'][:30], it['cx'], it['cy']), flush=True)
            # 整页截图 + 解码
            shot = '%s/%s.png' % (outdir, name)
            try:
                page.screenshot(path=shot, timeout=15000, animations='disabled')
                print('FULL|%s|%s' % (name, shot), flush=True)
                d = decode_full(shot)
                print('DECODE|%s|%s' % (name, d or 'NONE'), flush=True)
            except Exception as e:
                print('SHOT_ERR|%s|%s' % (name, str(e)[:70]), flush=True)
            # 逐个点击候选
            for cx, cy in clicks:
                try:
                    p2 = page
                    p2.mouse.click(cx, cy)
                    time.sleep(5)
                    if len(p2.context.pages) > 1:
                        p2 = p2.context.pages[-1]
                    shot2 = '%s/%s_c%s_%s.png' % (outdir, name, cx, cy)
                    try:
                        p2.screenshot(path=shot2, timeout=15000, animations='disabled')
                        d2 = decode_full(shot2)
                    except Exception as e:
                        d2 = None
                        print('SHOT2_ERR|%s' % str(e)[:50], flush=True)
                    print('AFTER_CLICK|%s|%s,%s|url=%s|%s' % (name, cx, cy, p2.url[:80], d2 or 'NONE'), flush=True)
                    try:
                        p2.keyboard.press('Escape')
                        time.sleep(1)
                    except Exception:
                        pass
                    if p2 is not page:
                        try:
                            p2.close()
                        except Exception:
                            pass
                except Exception as e:
                    print('CLICK_ERR|%s|%s,%s|%s' % (name, cx, cy, str(e)[:60]), flush=True)
        ctx.close()


if __name__ == '__main__':
    args = sys.argv[1:]
    if not args:
        print('need platform name')
        sys.exit(1)
    nm = args[0]
    rest = args[1:]
    # 解析：rest 里数字对视为点击坐标，其余视为 URL
    urls, clicks, pending = [], [], []
    for a in rest:
        if ',' in a and a.replace(',', '').replace('.', '').isdigit():
            x, y = a.split(',')
            clicks.append((int(float(x)), int(float(y))))
        elif a.startswith('@'):
            pending.append(a)
        else:
            urls.append(a)
    if not urls:
        urls = ['https://weibo.com/newlogin?tabtype=weibo&openLoginLayer=1&url=' if nm == '微博'
                else 'https://www.oschina.net/home/login']
    run(nm, urls, clicks)

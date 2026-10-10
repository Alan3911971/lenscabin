# -*- coding: utf-8 -*-
"""验证 live.pinduoduo.com 各登录身份是否真能出二维码。
判定用「截图 + cv2 离线解码」双重确认（比只看 DOM 元素可靠）。"""
import json
import os
import re

import cv2
from playwright.sync_api import sync_playwright

SHOT = '/tmp/pdd2'
os.makedirs(SHOT, exist_ok=True)
LOGIN = 'https://live.pinduoduo.com/creator/index'


def decode(path):
    img = cv2.imread(path)
    if img is None:
        return None
    det = cv2.QRCodeDetector()
    for scale in (1, 2, 3):
        im = img if scale == 1 else cv2.resize(img, None, fx=scale, fy=scale,
                                               interpolation=cv2.INTER_CUBIC)
        try:
            data, pts, _ = det.detectAndDecode(im)
        except Exception:
            data = None
        if data:
            return data
    return None


def qr_elems(pg):
    """抓页面上可能是二维码的元素（含 canvas 的 base64 直取）"""
    return pg.evaluate("""() => {
        const out = {imgs: [], canvas: [], svg: 0, texts: []};
        document.querySelectorAll('img').forEach(e => {
            const s = (e.src || '');
            if (s.startsWith('data:image') || /qr|code|scan/i.test(s)) out.imgs.push(s.slice(0, 80));
        });
        document.querySelectorAll('canvas').forEach(e => {
            try { out.canvas.push(e.toDataURL('image/png').slice(0, 60)); }
            catch (err) { out.canvas.push('tainted'); }
        });
        out.svg = document.querySelectorAll('svg').length;
        const t = document.body ? document.body.innerText : '';
        out.texts = (t.match(/[^\\n]*(扫码|掃碼|二维码|过期|失效|刷新)[^\\n]*/g) || []).slice(0, 8);
        return out;
    }""")


def dump_canvas(pg, tag):
    """把页面上所有 canvas 导出为 png，供离线解码"""
    data = pg.evaluate("""() => {
        const r = [];
        document.querySelectorAll('canvas').forEach((e, i) => {
            try { r.push([i, e.toDataURL('image/png')]); } catch (err) { r.push([i, '']); }
        });
        return r;
    }""")
    saved = []
    for i, url in data:
        if url and url.startswith('data:image'):
            import base64
            raw = base64.b64decode(url.split(',', 1)[1])
            p = '%s/%s_canvas%d.png' % (SHOT, tag, i)
            with open(p, 'wb') as f:
                f.write(raw)
            saved.append(p)
    return saved


def main():
    res = []
    with sync_playwright() as p:
        b = p.chromium.launch(headless=True, args=['--no-sandbox', '--disable-dev-shm-usage'])
        pg = b.new_page(viewport={'width': 1440, 'height': 900})
        for ident in ['我是达人', '我是商家', '我是机构']:
            rec = {'ident': ident}
            try:
                pg.goto(LOGIN, wait_until='domcontentloaded', timeout=45000)
                pg.wait_for_timeout(4000)
                loc = pg.locator('text=%s' % ident).first
                cnt = loc.count()
                rec['click_count'] = cnt
                if cnt:
                    loc.click(timeout=5000)
                    pg.wait_for_timeout(9000)
                rec['url'] = pg.url
                shot = '%s/%s.png' % (SHOT, re.sub(r'\W', '', ident))
                pg.screenshot(path=shot)
                rec['shot'] = shot
                rec['qr_decoded'] = decode(shot)
                rec['elems'] = qr_elems(pg)
                for cp in dump_canvas(pg, re.sub(r'\W', '', ident)):
                    dd = decode(cp)
                    if dd:
                        rec['qr_decoded'] = dd
                        rec['qr_from'] = cp
            except Exception as e:
                rec['err'] = str(e)[:200]
            res.append(rec)
            print('=== %s ===' % ident)
            print('  url:', rec.get('url'))
            print('  decoded:', repr(rec.get('qr_decoded')))
            print('  err:', rec.get('err'))
        b.close()
    with open('/tmp/probe_pdd2.json', 'w', encoding='utf-8') as f:
        json.dump(res, f, ensure_ascii=False, indent=2)
    print('done')


if __name__ == '__main__':
    main()

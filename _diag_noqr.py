# -*- coding: utf-8 -*-
"""无码平台专项诊断（只读探测，不改任何业务配置）

背景：2026-10-11 出码体检 24 平台，8 OK / 16 BAD。BAD 里混着三类情况：
  A 真无扫码入口（应置灰）
  B 登录页默认是密码/短信 tab，需要点「扫码登录」才出码（可修）
  C 入口 URL 不对 / 页面超时（可修）
本脚本不做判定猜测，只采集证据：
  ① 打开配置页 → 等渲染 → 整页截图 → cv2 全页+分块多尺度扫二维码
  ② 若首屏无码，依次点候选「扫码登录 / 二维码登录 / 微信登录 …」文本，
     每次点完再整页扫一次，直到解出真码
  ③ 记录最终 URL / title / 所有可见的登录相关可点击文本（供人工判断有没有入口）
输出逐平台 JSON 行 + 汇总，截图落 /tmp/diag/<平台>_a.png（首屏）_b.png（点击后）
"""
import os
import sys
import time
import json
import cv2
from PIL import Image

BASE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, BASE)
import scan_bind as sb  # noqa: E402  只为取 PLATFORM_PAGES，不调用其 main

from playwright.sync_api import sync_playwright  # noqa: E402

OUT = '/tmp/diag'
UD_ROOT = '/tmp/diag_ud'
os.makedirs(OUT, exist_ok=True)
os.makedirs(UD_ROOT, exist_ok=True)

TARGETS = sys.argv[1].split(',') if len(sys.argv) > 1 else []
CHROME = '/root/.cache/ms-playwright/chromium-1223/chrome-linux64/chrome'
UA = ('Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 '
      '(KHTML, like Gecko) Chrome/120.0 Safari/537.36')

# 候选「切到扫码」点击文本，按命中把握排序
CLICK_TEXTS = ['扫码登录', '二维码登录', '扫码', '二维码', '微信登录', '微信扫码',
               '安全登录', 'App登录', '手机扫码']


def scan_qr(path):
    """整页 + 分块 + 放大，多尺度扫二维码；返回解出的文本或 None"""
    img = cv2.imread(path)
    if img is None:
        return None
    det = cv2.QRCodeDetector()
    try:
        t, _, _ = det.detectAndDecode(img)
        if t:
            return t
    except Exception:
        pass
    h, w = img.shape[:2]
    for rows, cols in ((2, 2), (3, 3), (4, 4)):
        for r in range(rows):
            for c in range(cols):
                sub = img[int(h * r / rows):int(h * (r + 1) / rows),
                          int(w * c / cols):int(w * (c + 1) / cols)]
                sub = cv2.resize(sub, None, fx=2, fy=2, interpolation=cv2.INTER_CUBIC)
                try:
                    t, _, _ = det.detectAndDecode(sub)
                    if t:
                        return t
                except Exception:
                    continue
    return None


def visible_login_texts(page):
    """收集页面上可见的、与登录方式相关的短文本（<=12 字），去重最多 25 个"""
    js = """
    () => {
      const kw = ['扫码','二维码','登录','注册','验证码','微信','QQ','微博','手机'];
      const out = [];
      const seen = new Set();
      document.querySelectorAll('a,button,span,div,li,label,em,i,p').forEach(el => {
        const t = (el.innerText || el.textContent || '').trim();
        if (!t || t.length > 12) return;
        if (!kw.some(k => t.includes(k))) return;
        const r = el.getBoundingClientRect();
        if (r.width < 8 || r.height < 8) return;
        if (r.top < 0 || r.top > 900 || r.left < 0 || r.left > 1280) return;
        const st = getComputedStyle(el);
        if (st.visibility === 'hidden' || st.display === 'none') return;
        if (seen.has(t)) return;
        seen.add(t);
        out.push(t);
      });
      return out.slice(0, 25);
    }
    """
    try:
        return page.evaluate(js)
    except Exception:
        return []


def diag(p, name):
    url = sb.PLATFORM_PAGES.get(name)
    res = {'name': name, 'url': url}
    if not url:
        res['verdict'] = 'NO_URL'
        return res
    ud = os.path.join(UD_ROOT, 'ud_' + name)
    os.makedirs(ud, exist_ok=True)
    with sync_playwright() as pw:
        try:
            ctx = pw.chromium.launch_persistent_context(
                user_data_dir=ud, headless=False, executable_path=CHROME,
                args=['--no-sandbox', '--disable-dev-shm-usage', '--disable-gpu',
                      '--disable-features=ExternalProtocolDialog'],
                user_agent=UA, viewport={'width': 1280, 'height': 900},
            )
        except Exception as e:
            res['verdict'] = 'LAUNCH_FAIL'
            res['err'] = str(e)[:120]
            return res
        page = ctx.pages[0] if ctx.pages else ctx.new_page()
        try:
            try:
                page.goto(url, timeout=60000, wait_until='domcontentloaded')
            except Exception as e:
                res['goto_err'] = str(e)[:100]
            time.sleep(8)
            res['final_url'] = page.url
            try:
                res['title'] = page.title()[:80]
            except Exception:
                res['title'] = ''
            shot_a = os.path.join(OUT, name + '_a.png')
            try:
                page.screenshot(path=shot_a)
            except Exception:
                shot_a = None
            res['shot_a'] = shot_a
            if shot_a:
                t = scan_qr(shot_a)
                res['qr_first'] = (t[:120] if t else None)
            res['texts'] = visible_login_texts(page)

            # 首屏无码 → 逐个点候选入口再扫
            if not res.get('qr_first'):
                hit = None
                for txt in CLICK_TEXTS:
                    try:
                        locs = page.get_by_text(txt, exact=False)
                        cnt = min(locs.count(), 6)
                    except Exception:
                        cnt = 0
                    for i in range(cnt):
                        try:
                            l = locs.nth(i)
                            if not l.is_visible():
                                continue
                            l.click(timeout=2500)
                        except Exception:
                            continue
                        time.sleep(4)
                        shot_b = os.path.join(OUT, '%s_b_%s.png' % (name, i))
                        try:
                            page.screenshot(path=shot_b)
                        except Exception:
                            continue
                        t = scan_qr(shot_b)
                        if t:
                            hit = {'click': txt, 'idx': i, 'qr': t[:120],
                                   'shot': shot_b, 'url': page.url}
                            break
                    if hit:
                        break
                res['qr_after_click'] = hit
        finally:
            try:
                ctx.close()
            except Exception:
                pass
    res['verdict'] = ('QR' if res.get('qr_first') else
                      ('QR_AFTER_CLICK' if res.get('qr_after_click') else 'NO_QR'))
    return res


def main():
    rows = []
    for name in TARGETS:
        try:
            r = diag(None, name)
        except Exception as e:
            r = {'name': name, 'verdict': 'EXC', 'err': str(e)[:150]}
        rows.append(r)
        print('DIAG|' + json.dumps(r, ensure_ascii=False), flush=True)
    print('\n==== DIAG SUMMARY ====')
    for r in rows:
        v = r['verdict']
        extra = ''
        if v == 'QR':
            extra = str(r.get('qr_first'))[:60]
        elif v == 'QR_AFTER_CLICK':
            extra = 'click=%s -> %s' % (r['qr_after_click']['click'],
                                        r['qr_after_click']['qr'][:60])
        else:
            extra = (r.get('goto_err') or r.get('err') or
                     ','.join((r.get('texts') or [])[:6]))
        print('%-8s %-14s %s' % (r['name'], v, extra))


if __name__ == '__main__':
    main()

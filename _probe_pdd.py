# -*- coding: utf-8 -*-
"""探测「多多视频号」(拼多多创作者服务平台) 的真实登录页与二维码可用性。
只做探测，不改任何线上配置。"""
import json
import os
import re
import time

from playwright.sync_api import sync_playwright

CANDS = [
    ('创作者服务平台', 'https://live.pinduoduo.com/creator/index'),
    ('多多视频多多直播', 'https://live.pinduoduo.com/'),
    ('多多视频官网', 'https://video.duoduo.com/'),
    ('拼多多商家后台', 'https://mms.pinduoduo.com/'),
    ('拼多多官网(对照)', 'https://www.pinduoduo.com/'),
]

OUT = '/tmp/probe_pdd.json'
SHOT = '/tmp/pdd_shots'
os.makedirs(SHOT, exist_ok=True)


def scan_qr(pg):
    """返回页面上能识别为二维码的元素线索"""
    q = pg.evaluate("""() => {
        const out = {img: [], iframe: [], canvas: 0, text: []};
        document.querySelectorAll('img').forEach(e => {
            const s = (e.src || '') + ' ' + (e.getAttribute('data-src') || '');
            if (/qr|二维码|scan|login/i.test(s)) out.img.push(s.slice(0, 160));
        });
        document.querySelectorAll('iframe').forEach(e => {
            const s = (e.src || '');
            if (/qr|login|scan|passport/i.test(s)) out.iframe.push(s.slice(0, 160));
        });
        out.canvas = document.querySelectorAll('canvas').length;
        const t = (document.body.innerText || '');
        out.text = (t.match(/[^\n]*(扫码|掃碼|二维码|掃一掃|扫一扫)[^\n]*/g) || []).slice(0, 6);
        return out;
    }""")
    return q


def probe(pg, url, tag):
    rec = {'tag': tag, 'url': url}
    try:
        pg.goto(url, wait_until='domcontentloaded', timeout=45000)
    except Exception as e:
        rec['goto_err'] = str(e)[:120]
    pg.wait_for_timeout(6000)
    rec['final_url'] = pg.url
    try:
        rec['title'] = pg.title()
    except Exception:
        rec['title'] = ''
    try:
        rec['body'] = (pg.evaluate('() => document.body.innerText') or '')[:400]
    except Exception:
        rec['body'] = ''
    try:
        rec['qr'] = scan_qr(pg)
    except Exception as e:
        rec['qr'] = {'err': str(e)[:100]}
    try:
        pg.screenshot(path='%s/%s.png' % (SHOT, re.sub(r'\W', '', tag)), full_page=False)
        rec['shot'] = '%s/%s.png' % (SHOT, re.sub(r'\W', '', tag))
    except Exception as e:
        rec['shot'] = 'err:' + str(e)[:80]
    return rec


def main():
    results = []
    with sync_playwright() as p:
        b = p.chromium.launch(headless=True,
                              args=['--no-sandbox', '--disable-dev-shm-usage'])
        pg = b.new_page(viewport={'width': 1440, 'height': 900})
        for tag, url in CANDS:
            print('--- %s : %s' % (tag, url))
            r = probe(pg, url, tag)
            results.append(r)
            print('    final=%s' % r.get('final_url'))
            print('    qr.img=%d iframe=%d canvas=%d text=%s' % (
                len(r.get('qr', {}).get('img', [])),
                len(r.get('qr', {}).get('iframe', [])),
                r.get('qr', {}).get('canvas', 0),
                r.get('qr', {}).get('text', [])))
            print('    body[:150]=%s' % (r.get('body', '')[:150].replace('\n', ' | ')))

        # 额外：在 live.pinduoduo.com 上试着点身份入口
        extra = []
        for tag, url in [('登录身份页', 'https://live.pinduoduo.com/')]:
            try:
                pg.goto(url, wait_until='domcontentloaded', timeout=45000)
                pg.wait_for_timeout(4000)
                for label in ['我是商家', '我是达人', '登录', '立即登录', '扫码登录']:
                    try:
                        loc = pg.locator('text=%s' % label).first
                        if loc.count() > 0:
                            loc.click(timeout=4000)
                            pg.wait_for_timeout(5000)
                            q = scan_qr(pg)
                            extra.append({'label': label, 'url': pg.url, 'qr': q})
                            print('    click %s -> %s  img=%d iframe=%d' % (
                                label, pg.url[:80], len(q.get('img', [])), len(q.get('iframe', []))))
                            pg.screenshot(path='%s/click_%s.png' % (SHOT, re.sub(r'\W', '', label)))
                            pg.goto(url, wait_until='domcontentloaded', timeout=30000)
                            pg.wait_for_timeout(3000)
                    except Exception as e:
                        extra.append({'label': label, 'err': str(e)[:100]})
            except Exception as e:
                extra.append({'tag': tag, 'err': str(e)[:120]})
        results.append({'tag': '身份点击探测', 'extra': extra})
        b.close()

    with open(OUT, 'w', encoding='utf-8') as f:
        json.dump(results, f, ensure_ascii=False, indent=2)
    print('written', OUT)


if __name__ == '__main__':
    main()

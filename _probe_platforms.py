# -*- coding: utf-8 -*-
"""批量探测：各平台 PC 端登录页是否可用（只读探测，不改任何配置）。

做法：headless Playwright 逐个打开已配置的平台地址，判断
  ① 是否落在登录页（URL / 页面文案）
  ② 有没有「扫码登录」入口
  ③ 页面上有没有二维码（data:image 的 img / 含 qr 的 img / canvas / 二维码 iframe）
第一遍没拿到二维码的，再自动试常见登录页路径（/login、/passport/login、/signin、/user/login）。
结果写 /tmp/probe_platforms.json，并打印表格。
"""
import json
import re
import sys
import time
from urllib.parse import urlparse

from playwright.sync_api import sync_playwright

# 平台名 -> 已配置的起始地址（来自 scan_bind.py 的 PLATFORM_PAGES，已去重）
PAGES = [
    ('抖音', 'https://creator.douyin.com/creator-micro/content/upload'),
    ('快手', 'https://passport.kuaishou.com/pc/account/login/?sid=kuaishou.web.cp.api'),
    ('小红书', 'https://creator.xiaohongshu.com/new/home'),
    ('哔哩哔哩', 'https://member.bilibili.com/platform/home'),
    ('头条号', 'https://mp.toutiao.com/profile_v4/'),
    ('视频号', 'https://channels.weixin.qq.com/'),
    ('微博', 'https://weibo.com/login.php'),
    ('知乎', 'https://www.zhihu.com/signin'),
    ('百家号', 'https://baijiahao.baidu.com/'),
    ('西瓜视频', 'https://studio.ixigua.com/'),
    ('微信公众号', 'https://mp.weixin.qq.com/'),
    ('火山引擎', 'https://www.volcengine.com/'),
    ('企鹅号', 'https://om.qq.com/'),
    ('大鱼号', 'https://mp.dayu.com/'),
    ('网易号', 'https://mp.163.com/'),
    ('搜狐号', 'https://mp.sohu.com/'),
    ('简书', 'https://www.jianshu.com/'),
    ('豆瓣', 'https://www.douban.com/'),
    ('大众点评', 'https://www.dianping.com/'),
    ('美团', 'https://www.meituan.com/'),
    ('淘宝直播', 'https://live.taobao.com/'),
    ('京东直播', 'https://live.jd.com/'),
    ('得物', 'https://www.dewu.com/'),
    ('闲鱼', 'https://www.goofish.com/'),
    ('虎牙直播', 'https://www.huya.com/'),
    ('斗鱼直播', 'https://www.douyu.com/'),
    ('企鹅直播', 'https://live.qq.com/'),
    ('YY直播', 'https://www.yy.com/'),
    ('花椒直播', 'https://www.huajiao.com/'),
    ('陌陌', 'https://www.immomo.com/'),
    ('探探', 'https://www.tantanapp.com/'),
    ('Soul', 'https://www.soulapp.cn/'),
    ('贴吧', 'https://tieba.baidu.com/'),
    ('天涯社区', 'https://www.tianya.cn/'),
    ('CSDN', 'https://www.csdn.net/'),
    ('掘金', 'https://juejin.cn/'),
    ('SegmentFault', 'https://segmentfault.com/'),
    ('InfoQ', 'https://www.infoq.cn/'),
    ('开源中国', 'https://www.oschina.net/'),
    ('抖音火山版', 'https://www.huoshan.com/'),
    ('飞书', 'https://www.feishu.cn/'),
    ('企业微信', 'https://work.weixin.qq.com/'),
    ('钉钉', 'https://www.dingtalk.com/'),
    ('拼多多', 'https://www.pinduoduo.com/'),
    ('唯品会', 'https://passport.vip.com/login'),
    ('喜马拉雅', 'https://passport.ximalaya.com/login'),
    ('QQ空间', 'https://qzone.qq.com/'),
    ('QQ看点', 'https://kandian.qq.com/'),
    ('梨视频', 'https://www.pearvideo.com/'),
    ('秒拍', 'https://www.miaopai.com/'),
    ('美拍', 'https://www.meipai.com/'),
    ('微信小程序', 'https://mp.weixin.qq.com/'),
    ('抖音小程序', 'https://developer.open-douyin.com/'),
    ('抖音小店', 'https://fxg.jinritemai.com/'),
    ('快手小店', 'https://s.kwaixiaodian.com/'),
    ('小红书商家', 'https://ark.xiaohongshu.com/'),
    ('B站商家', 'https://member.bilibili.com/'),
]

QR_JS = """() => {
  const out = {dataimg:0, qrimg:0, canvas:0, iframe:0, srcs:[]};
  document.querySelectorAll('img').forEach(e => {
    const s = (e.getAttribute('src')||'');
    if (s.indexOf('data:image') === 0) { out.dataimg++; out.srcs.push('data-img'); }
    if (/qr|QR|qrcode|qrCode|qr-img/.test(s)) { out.qrimg++; out.srcs.push(s.slice(0,90)); }
  });
  out.canvas = document.querySelectorAll('canvas').length;
  document.querySelectorAll('iframe').forEach(e => {
    const s = (e.getAttribute('src')||'');
    if (/qr|login|passport|scan/i.test(s)) { out.iframe++; out.srcs.push('iframe:'+s.slice(0,90)); }
  });
  out.srcs = out.srcs.slice(0, 4);
  return out;
}"""

TEXT_JS = "document.body ? document.body.innerText.slice(0,1500) : ''"

LOGIN_URL_RE = re.compile(r'login|passport|signin|sign_in|auth', re.I)


def judge(pg, r):
    r['final'] = pg.url
    try:
        r['title'] = (pg.title() or '')[:60]
    except Exception:
        r['title'] = ''
    try:
        r['qr'] = pg.evaluate(QR_JS)
    except Exception:
        r['qr'] = None
    try:
        t = pg.evaluate(TEXT_JS) or ''
    except Exception:
        t = ''
    q = r.get('qr') or {}
    r['has_scan_tab'] = ('扫码' in t) or ('掃碼' in t)
    r['has_login_txt'] = ('登录' in t) or ('登陆' in t) or ('登录' in (r.get('title') or ''))
    r['login_url'] = bool(LOGIN_URL_RE.search(pg.url or ''))
    r['has_qr'] = bool(q.get('dataimg') or q.get('qrimg') or q.get('iframe'))
    r['usable'] = bool(r['has_qr'] or (r['has_scan_tab'] and r['login_url']))
    return r


def try_url(pg, url, timeout=22000, wait=3500):
    r = {'url': url, 'ok': False}
    try:
        pg.goto(url, wait_until='domcontentloaded', timeout=timeout)
    except Exception as e:
        r['err'] = 'goto: ' + str(e)[:70]
        return r
    time.sleep(wait / 1000.0)
    r['ok'] = True
    judge(pg, r)
    return r


def login_candidates(url):
    p = urlparse(url)
    base = p.scheme + '://' + p.netloc
    return [
        base + '/login',
        base + '/passport/login',
        base + '/signin',
        base + '/user/login',
        base + '/account/login',
    ]


def main():
    limit = int(sys.argv[1]) if len(sys.argv) > 1 else 0
    items = PAGES[:limit] if limit else PAGES
    results = []
    with sync_playwright() as pw:
        b = pw.chromium.launch(headless=True,
                               args=['--no-sandbox', '--disable-dev-shm-usage',
                                     '--disable-gpu', '--lang=zh-CN'])
        ctx = b.new_context(locale='zh-CN', viewport={'width': 1440, 'height': 900})
        for name, url in items:
            pg = ctx.new_page()
            rec = {'name': name}
            r = try_url(pg, url)
            rec['first'] = r
            rec['tried'] = [url]
            if not r.get('usable'):
                # 没拿到二维码：再试常见登录页路径
                for cand in login_candidates(url):
                    if cand in rec['tried']:
                        continue
                    r2 = try_url(pg, cand, timeout=15000, wait=2500)
                    rec['tried'].append(cand)
                    if r2.get('usable'):
                        rec['first'] = r2
                        rec['better'] = cand
                        break
                else:
                    rec['better'] = None
            else:
                rec['better'] = None
            best = rec['first']
            rec['verdict'] = ('OK' if best.get('usable')
                              else ('LOGIN_PAGE' if best.get('login_url') or best.get('has_login_txt')
                                    else 'NO'))
            rec['final_url'] = best.get('final')
            rec['title'] = best.get('title')
            rec['has_qr'] = best.get('has_qr')
            rec['has_scan_tab'] = best.get('has_scan_tab')
            results.append(rec)
            flag = {'OK': '✅', 'LOGIN_PAGE': '⚠️', 'NO': '❌'}[rec['verdict']]
            print('%s %-10s qr=%s scan=%s  %s' % (flag, name, rec['has_qr'],
                                                  rec['has_scan_tab'], rec['final_url'] or ''),
                  flush=True)
            try:
                pg.close()
            except Exception:
                pass
        b.close()
    with open('/tmp/probe_platforms.json', 'w', encoding='utf-8') as f:
        json.dump(results, f, ensure_ascii=False, indent=1)
    print('\n=== 汇总 ===')
    for v in ('OK', 'LOGIN_PAGE', 'NO'):
        names = [r['name'] for r in results if r['verdict'] == v]
        print('%-11s %2d 个: %s' % (v, len(names), '、'.join(names)))


if __name__ == '__main__':
    main()

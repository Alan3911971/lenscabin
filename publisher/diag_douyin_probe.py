# -*- coding: utf-8 -*-
"""探查抖音创作者平台上传播放页 DOM 结构"""
import os
import time

from playwright.sync_api import sync_playwright

BASE = '/opt/lenscabin-ai-publisher'
PROF = os.path.join(BASE, 'profiles', '抖音.json')
VIDEO = '/opt/lenscabin/uploads/ai/videos/1/20260917/ca3b38db0efe46cf8848d744308b9a01.mp4'

with sync_playwright() as p:
    browser = p.chromium.launch(
        headless=False,
        executable_path='/root/.cache/ms-playwright/chromium-1223/chrome-linux64/chrome',
        args=['--disable-blink-features=AutomationControlled', '--no-sandbox', '--disable-dev-shm-usage'])
    ctx = browser.new_context(
        storage_state=PROF if os.path.exists(PROF) else None,
        user_agent='Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36',
        viewport={'width': 1440, 'height': 900})
    page = ctx.new_page()
    page.goto('https://creator.douyin.com/creator-micro/content/upload', timeout=60000)
    time.sleep(12)
    u = page.url
    print('URL:', u)
    body = page.evaluate("document.body ? document.body.innerText.slice(0, 800) : ''")
    print('BODY:', body.replace(chr(10), ' | ')[:400])
    # 登录检测
    login = any(k in u.lower() for k in ['login', 'passport']) or '扫码登录' in body or '登录后' in body
    print('NEED_LOGIN:', login)
    # 文件输入
    inputs = page.evaluate("""
      () => [...document.querySelectorAll('input[type=file]')].map(i => ({
        accept: i.getAttribute('accept'), multiple: i.multiple,
        w: Math.round(i.getBoundingClientRect().width), h: Math.round(i.getBoundingClientRect().height),
        vis: i.offsetParent !== null
      }))
    """)
    print('FILE_INPUTS:', inputs)
    # 若未登录则停止
    if login:
        print('LOGIN REQUIRED - stop')
        browser.close()
        raise SystemExit
    # 尝试上传
    if inputs:
        page.locator('input[type=file]').first.set_input_files(VIDEO)
        print('VIDEO INJECTED')
    time.sleep(10)
    body2 = page.evaluate("document.body ? document.body.innerText.slice(0, 1500) : ''")
    print('AFTER_UPLOAD:', body2.replace(chr(10), ' | ')[:600])
    # 标题框
    textareas = page.evaluate("""
      () => [...document.querySelectorAll('textarea, input[type=text]')].map(i => ({
        tag: i.tagName, ph: (i.getAttribute('placeholder')||'').slice(0, 40),
        w: Math.round(i.getBoundingClientRect().width), vis: i.offsetParent !== null
      })).slice(0, 15)
    """)
    print('TEXTAREAS:', textareas)
    # 发布按钮
    btns = page.evaluate("""
      () => [...document.querySelectorAll('button, [class*="btn"]')].filter(e => {
        const t = (e.innerText||'').trim();
        return (t === '发布' || t.includes('发布')) && e.offsetParent !== null;
      }).map(e => {
        const r = e.getBoundingClientRect();
        return {t: (e.innerText||'').trim().slice(0,12), cls: (e.className||'').toString().slice(0,60),
                x: Math.round(r.x+r.width/2), y: Math.round(r.y+r.height/2), w: Math.round(r.width)};
      }).slice(0, 10)
    """)
    print('PUBLISH_BTNS:', btns)
    page.screenshot(path='/tmp/dbg_douyin_upload.png')
    browser.close()

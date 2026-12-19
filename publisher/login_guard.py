# -*- coding: utf-8 -*-
"""登录态检测：发布执行前打开平台创作者页，检测浏览器是否已登录。
未登录的平台自动跳过（SKIPPED），不阻塞其它平台发布。"""
import os
import sys
import logging

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
from db import update_status

log = logging.getLogger('agent.login_guard')

# 各平台创作者页 URL（打开后检测是否跳转登录）
PLATFORM_URLS = {
    '抖音': 'https://creator.douyin.com/creator-micro/content/manage',
    '快手': 'https://cp.kuaishou.com/profile',
    '小红书': 'https://creator.xiaohongshu.com/new/home',
    '哔哩哔哩': 'https://member.bilibili.com/platform/home',
    '头条号': 'https://mp.toutiao.com/profile_v4/',
    '视频号': 'https://channels.weixin.qq.com/',
}

# URL 命中即视为未登录
LOGIN_MARKERS = ['login', 'passport', 'sso', 'signin', 'account/login', 'cas/login', 'verify']

# 页面出现这些登录元素文本也视为未登录
LOGIN_TEXTS = ['登录', '扫码登录', '立即登录', '手机号登录', '账号登录']


def check_platform_login(platform, page, wait_ms=6000):
    """打开平台创作者页并检测登录态。返回 True=已登录，False=未登录/异常。"""
    url = PLATFORM_URLS.get(platform)
    if not url:
        return False
    try:
        page.goto(url, timeout=30000)
        page.wait_for_timeout(wait_ms)
        current = page.url.lower()
        for marker in LOGIN_MARKERS:
            if marker in current:
                log.info('[%s] 未登录：URL=%s', platform, current[:120])
                return False
        # 检查页面登录元素（避免误判：仅当 URL 无登录标记且页面有明显登录框）
        try:
            body_text = page.evaluate('document.body ? document.body.innerText.slice(0, 3000) : ""') or ''
            for t in LOGIN_TEXTS:
                # 抖音登录页常见按钮
                if t in body_text and page.locator('button:has-text("%s")' % t).count() > 0:
                    log.info('[%s] 未登录：页面出现登录元素 %s', platform, t)
                    return False
        except Exception:
            pass
        log.info('[%s] 已登录', platform)
        return True
    except Exception as e:
        log.warning('[%s] 登录检测异常: %s', platform, str(e)[:120])
        return False


def guard_skip(task, playwright_page_factory=None):
    """登录态检测并跳过：未登录 → SKIPPED；已登录 → 返回 True（可继续执行）。
    返回：True 已登录可继续；False 未登录已跳过（或检测失败已跳过）。"""
    platform = task.get('platform')
    task_id = task['id']
    try:
        if playwright_page_factory is None:
            from playwright.sync_api import sync_playwright
            with sync_playwright() as p:
                browser = p.chromium.launch(headless=True, args=['--no-sandbox'])
                page = browser.new_page()
                try:
                    ok = check_platform_login(platform, page)
                finally:
                    browser.close()
        else:
            page = playwright_page_factory()
            ok = check_platform_login(platform, page)
        if not ok:
            update_status(task_id, 'SKIPPED',
                          '浏览器未登录「%s」，已自动跳过（可在数字员工中心确认账号后重新创建任务）' % platform)
            log.info('[%s] 任务 %s 未登录已跳过', platform, task_id)
            return False
        return True
    except Exception as e:
        log.exception('[%s] 登录检测异常，任务 %s 已跳过', platform, task_id)
        update_status(task_id, 'SKIPPED', '登录检测失败，已跳过：%s' % str(e)[:150])
        return False

# -*- coding: utf-8 -*-
"""
头条号 Agent（mp.toutiao.com）
流程：下载视频 → 打开上传页(user_data_dir 登录态) → 上传视频(file input)
     → 填标题 → 填简介 → 等上传完成 → 点发布 → PUBLISHED
"""
import os
import sys
import time
import shutil
import logging
import urllib.request

from playwright.sync_api import sync_playwright

BASE_DIR = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
if BASE_DIR not in sys.path:
    sys.path.insert(0, BASE_DIR)

from db import update_status, get_video_abs_url

if not logging.getLogger().handlers:
    logging.basicConfig(level=logging.INFO,
                        format='%(asctime)s %(name)s %(levelname)s %(message)s')
log = logging.getLogger('agent.toutiao')

WORK_DIR = os.path.join(BASE_DIR, 'work')

UPLOAD_URL = 'https://mp.toutiao.com/upload_media'
MANAGE_URL = 'https://mp.toutiao.com/c/user/article'

TITLE_MAX = 30


def clean_title(title):
    """头条号标题清洗：≤30字、去竖线"""
    out = []
    for ch in (title or ''):
        if ch == '|' or ch == '｜':
            out.append(' ')
            continue
        if ch.isalnum() or ch.isspace() or '\u4e00' <= ch <= '\u9fff':
            out.append(ch)
    cleaned = ' '.join(''.join(out).split())
    return cleaned[:TITLE_MAX] or '眼镜好物推荐'


class ToutiaoAccountAgent:
    def __init__(self, task):
        self.task = task
        self.task_id = task['id']
        self.title = task.get('title') or ''
        self.description = task.get('description') or ''
        self.video_url = get_video_abs_url(task.get('video_url') or '')
        self.video_path = None
        self.context = None
        self.page = None
        self.pw = None

    # ---------- 通用工具 ----------
    def _download_video(self):
        os.makedirs(WORK_DIR, exist_ok=True)
        self.video_path = os.path.join(WORK_DIR, f"toutiao_task{self.task_id}.mp4")
        idx = self.video_url.find('/merchant/ai-files/')
        local_candidate = None
        if idx >= 0:
            local_candidate = '/opt/lenscabin/uploads/ai/' + self.video_url[idx + len('/merchant/ai-files/'):]
        if local_candidate and os.path.exists(local_candidate):
            shutil.copy(local_candidate, self.video_path)
            log.info(f"[头条号] 视频本地复制: {local_candidate} ({os.path.getsize(self.video_path)}B)")
            return self.video_path
        log.info(f"[头条号] 下载视频: {self.video_url}")
        urllib.request.urlretrieve(self.video_url, self.video_path)
        sz = os.path.getsize(self.video_path)
        if sz < 10000:
            raise RuntimeError(f"视频下载失败或过小: {sz}B")
        log.info(f"[头条号] 视频就绪: {sz}B")
        return self.video_path

    def _launch(self, headless=False):
        from .browser_utils import launch_browser
        self.pw, self.context, self.page = launch_browser('头条号', headless=headless)
        return self.page

    def _close(self):
        try:
            if self.context:
                self.context.close()
        except Exception:
            pass
        self.context = None
        if self.pw:
            try:
                self.pw.stop()
            except Exception:
                pass
        self.pw = None

    # ---------- 主流程 ----------
    def prepare(self):
        """阶段1：上传视频 + 填写信息"""
        try:
            self._download_video()
            self._launch(headless=False)
            self._upload_and_fill()
            # 自动发布
            self._auto_publish()
            update_status(self.task_id, 'PUBLISHED', '头条号已自动发布')
            log.info(f"[头条号] 任务 {self.task_id} 已自动发布成功")
        except Exception as e:
            log.exception(f"[头条号] 任务 {self.task_id} 执行失败")
            update_status(self.task_id, 'FAILED', f'执行失败: {str(e)[:200]}')
        finally:
            self._close()

    def publish(self):
        """阶段2：人工确认后发布"""
        # 头条号是自动发布，不需要人工确认阶段
        pass

    def _upload_and_fill(self):
        """上传视频并填写信息"""
        page = self.page
        # 先打开首页
        page.goto('https://mp.toutiao.com/profile_v4/index', wait_until='domcontentloaded', timeout=120000)
        time.sleep(10)
        
        # 点击"创作"菜单展开
        try:
            page.locator('div:has-text("创作")').first.click()
            time.sleep(2)
        except:
            pass
        
        # 点击"视频"菜单
        try:
            page.locator('div.menu-item:has-text("视频")').first.click()
            time.sleep(5)
        except:
            # 直接打开上传页面
            page.goto('https://mp.toutiao.com/upload_media', wait_until='domcontentloaded', timeout=120000)
            time.sleep(10)
        
        # 上传视频 - 多种选择器兜底
        file_input = None
        for sel in [
            'input[type=file]',
            'input[accept*="video"]',
            'input[accept*="mp4"]',
            'input.upload-input',
            'div.upload-container input',
            'div.drag-file-input input',
        ]:
            loc = page.locator(sel).first
            if loc.count() > 0:
                file_input = loc
                log.info(f"[头条号] 找到上传输入框: {sel}")
                break

        if not file_input:
            raise RuntimeError("未找到上传文件输入框")

        file_input.set_input_files(self.video_path)
        log.info(f"[头条号] 视频已注入上传: {os.path.basename(self.video_path)}")

        # 等待上传完成
        time.sleep(60)

        # 填标题
        title_input = page.locator('input[placeholder*="标题"], textarea[placeholder*="标题"]').first
        if title_input.count() > 0:
            clean_t = clean_title(self.title)
            title_input.fill(clean_t)
            log.info(f"[头条号] 标题: {clean_t}")

        # 填简介
        if self.description:
            desc_input = page.locator('textarea[placeholder*="简介"], textarea[placeholder*="描述"]').first
            if desc_input.count() > 0:
                desc_input.fill(self.description[:200])
                log.info(f"[头条号] 简介已填写")

    def _auto_publish(self):
        """自动点击发布按钮"""
        page = self.page

        # 滚动到页面底部找发布按钮
        page.evaluate("window.scrollTo(0, document.body.scrollHeight)")
        time.sleep(2)

        clicked = False
        # 先用 Playwright 选择器
        for sel in [
            'button:has-text("发布"):not(:has-text("视频")):not(:has-text("图文"))',
            'button.publish-btn:has-text("发布")',
            'div.publish-btn:has-text("发布")',
        ]:
            try:
                loc = page.locator(sel).first
                if loc.count() > 0 and loc.is_visible():
                    loc.click(timeout=8000)
                    clicked = True
                    log.info(f"[头条号] 已点击发布按钮 (选择器: {sel})")
                    break
            except Exception:
                continue

        # 兜底：JS 查找页面最底部的发布按钮
        if not clicked:
            try:
                btn_info = page.evaluate("""() => {
                    const all = [...document.querySelectorAll('button, div, span, a, input')];
                    const btns = all.filter(el => {
                        const txt = (el.innerText || el.value || '').trim();
                        return txt === '发布' && el.offsetParent !== null && el.getBoundingClientRect().width > 0;
                    });
                    if (btns.length === 0) return null;
                    let btn = btns[0];
                    let maxY = btn.getBoundingClientRect().y;
                    for (const b of btns) {
                        const y = b.getBoundingClientRect().y;
                        if (y > maxY) {
                            maxY = y;
                            btn = b;
                        }
                    }
                    const r = btn.getBoundingClientRect();
                    return {x: r.x + r.width/2, y: r.y + r.height/2, tag: btn.tagName, text: btn.innerText};
                }""")
                if btn_info:
                    page.mouse.click(btn_info['x'], btn_info['y'])
                    clicked = True
                    log.info(f"[头条号] JS兜底点击发布按钮 ({btn_info['tag']}: {btn_info['text']})")
            except Exception as e:
                log.warning(f"[头条号] JS兜底点击失败: {str(e)[:80]}")

        if not clicked:
            raise RuntimeError("未找到发布按钮")

        # 等待发布成功
        time.sleep(10)
        current_url = page.url
        if 'manage' in current_url or 'list' in current_url:
            log.info(f"[头条号] 发布成功: {current_url}")
        else:
            log.warning(f"[头条号] 发布后URL: {current_url}，可能仍在发布中")

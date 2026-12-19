# -*- coding: utf-8 -*-
"""
小红书 Agent（creator.xiaohongshu.com 创作者中心）
流程：下载视频 → 打开上传页(user_data_dir 登录态) → 上传视频(file input)
     → 填标题 → 填正文 → 等上传完成 → 点发布 → PUBLISHED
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
log = logging.getLogger('agent.xiaohongshu')

WORK_DIR = os.path.join(BASE_DIR, 'work')

UPLOAD_URL = 'https://creator.xiaohongshu.com/publish/publish'
MANAGE_URL = 'https://creator.xiaohongshu.com/publish/manage'

TITLE_MAX = 20


def clean_title(title):
    """小红书标题清洗：≤20字、去竖线"""
    out = []
    for ch in (title or ''):
        if ch == '|' or ch == '｜':
            out.append(' ')
            continue
        if ch.isalnum() or ch.isspace() or '\u4e00' <= ch <= '\u9fff':
            out.append(ch)
    cleaned = ' '.join(''.join(out).split())
    return cleaned[:TITLE_MAX] or '眼镜好物推荐'


class XiaohongshuAccountAgent:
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
        self.video_path = os.path.join(WORK_DIR, f"xhs_task{self.task_id}.mp4")
        idx = self.video_url.find('/merchant/ai-files/')
        local_candidate = None
        if idx >= 0:
            local_candidate = '/opt/lenscabin/uploads/ai/' + self.video_url[idx + len('/merchant/ai-files/'):]
        if local_candidate and os.path.exists(local_candidate):
            shutil.copy(local_candidate, self.video_path)
            log.info(f"[小红书] 视频本地复制: {local_candidate} ({os.path.getsize(self.video_path)}B)")
            return self.video_path
        log.info(f"[小红书] 下载视频: {self.video_url}")
        urllib.request.urlretrieve(self.video_url, self.video_path)
        sz = os.path.getsize(self.video_path)
        if sz < 10000:
            raise RuntimeError(f"视频下载失败或过小: {sz}B")
        log.info(f"[小红书] 视频就绪: {sz}B")
        return self.video_path

    def _launch(self, headless=False):
        from .browser_utils import launch_browser
        self.pw, self.context, self.page = launch_browser('小红书', headless=headless)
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
            update_status(self.task_id, 'PUBLISHED', '小红书已自动发布')
            log.info(f"[小红书] 任务 {self.task_id} 已自动发布成功")
        except Exception as e:
            log.exception(f"[小红书] 任务 {self.task_id} 执行失败")
            update_status(self.task_id, 'FAILED', f'执行失败: {str(e)[:200]}')
        finally:
            self._close()

    def publish(self):
        """阶段2：人工确认后发布"""
        # 小红书是自动发布，不需要人工确认阶段
        pass

    def _upload_and_fill(self):
        """上传视频并填写信息"""
        page = self.page
        page.goto(UPLOAD_URL, wait_until='domcontentloaded', timeout=120000)
        time.sleep(10)

        # 上传视频
        file_input = page.locator('input[type=file]').first
        file_input.wait_for(state='attached', timeout=60000)
        file_input.set_input_files(self.video_path)
        log.info(f"[小红书] 视频已注入上传: {os.path.basename(self.video_path)}")

        # 等待上传完成
        time.sleep(60)

        # 填标题
        title_input = page.locator('input[placeholder*="标题"], textarea[placeholder*="标题"]').first
        if title_input.count() > 0:
            clean_t = clean_title(self.title)
            title_input.fill(clean_t)
            log.info(f"[小红书] 标题: {clean_t}")

        # 填正文
        if self.description:
            desc_input = page.locator('textarea[placeholder*="正文"], div[contenteditable=true]').first
            if desc_input.count() > 0:
                desc_input.fill(self.description[:500])
                log.info(f"[小红书] 正文已填写")

    def _auto_publish(self):
        """自动点击发布按钮"""
        page = self.page

        # 截图留档
        screenshot_path = os.path.join(WORK_DIR, f'xhs_before_publish_{self.task_id}.png')
        page.screenshot(path=screenshot_path, full_page=True)
        log.info(f"[小红书] 点击发布前截图已保存: {screenshot_path}")

        # 滚动到页面底部找发布按钮
        page.evaluate("window.scrollTo(0, document.body.scrollHeight)")
        time.sleep(2)

        clicked = False
        # 先用 Playwright 选择器
        for sel in [
            'button:has-text("发布"):not(:has-text("视频")):not(:has-text("图文"))',
            'button.publish-btn:has-text("发布")',
            'div.publish-btn:has-text("发布")',
            'button.submit:has-text("发布")',
            'div.submit:has-text("发布")',
            'button[class*="publish"]:has-text("发布")',
        ]:
            try:
                loc = page.locator(sel).first
                if loc.count() > 0 and loc.is_visible():
                    loc.click(timeout=8000)
                    clicked = True
                    log.info(f"[小红书] 已点击发布按钮 (选择器: {sel})")
                    break
            except Exception:
                continue

        # 兜底：JS 查找页面最底部的红色发布按钮
        if not clicked:
            try:
                # 先打印调试信息
                debug_info = page.evaluate("""() => {
                    const all = [...document.querySelectorAll('button, div, span, a, input')];
                    const btns = all.filter(el => {
                        const txt = (el.innerText || el.value || '').trim();
                        return txt.includes('发布') && el.offsetParent !== null && el.getBoundingClientRect().width > 0;
                    });
                    return btns.map(el => ({
                        tag: el.tagName,
                        text: el.innerText.trim(),
                        x: el.getBoundingClientRect().x,
                        y: el.getBoundingClientRect().y,
                        width: el.getBoundingClientRect().width,
                        height: el.getBoundingClientRect().height,
                        className: el.className
                    }));
                }""")
                log.info(f"[小红书] 调试：找到 {len(debug_info)} 个包含'发布'的元素: {debug_info}")

                btn_info = page.evaluate("""() => {
                    const all = [...document.querySelectorAll('button, div, span, a, input')];
                    // 找所有包含"发布"的按钮元素
                    const btns = all.filter(el => {
                        const txt = (el.innerText || el.value || '').trim();
                        const style = window.getComputedStyle(el);
                        // 找红色背景的按钮（小红书发布按钮是红色）
                        const bgColor = style.backgroundColor;
                        const isRed = bgColor.includes('255') && bgColor.includes('0, 0') || bgColor.includes('255, 0, 0');
                        return txt.includes('发布') 
                            && !txt.includes('笔记') 
                            && !txt.includes('定时')
                            && !txt.includes('服务')
                            && el.offsetParent !== null 
                            && el.getBoundingClientRect().width > 50
                            && el.getBoundingClientRect().height > 30
                            // 优先找红色背景的按钮
                            && (isRed || el.tagName === 'BUTTON');
                    });
                    if (btns.length === 0) return null;
                    // 找最靠底部的那个（y坐标最大）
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
                    return {x: r.x + r.width/2, y: r.y + r.height/2, tag: btn.tagName, text: btn.innerText, y: maxY};
                }""")
                if btn_info:
                    page.mouse.click(btn_info['x'], btn_info['y'])
                    clicked = True
                    log.info(f"[小红书] JS兜底点击底部发布按钮 ({btn_info['tag']}: {btn_info['text']}, y={btn_info['y']})")
            except Exception as e:
                log.warning(f"[小红书] JS兜底点击失败: {str(e)[:80]}")

        if not clicked:
            # 最终兜底：直接点击页面底部中间位置（红色发布按钮）
            try:
                # 先滚动到最底部
                page.evaluate("window.scrollTo(0, document.body.scrollHeight)")
                time.sleep(2)
                
                # 获取视口大小
                viewport = page.evaluate("() => ({width: window.innerWidth, height: window.innerHeight})")
                # 发布按钮在页面底部中间，红色背景
                # 从截图看，按钮大约在视口宽度的70%，高度的90%位置
                click_x = viewport['width'] * 0.7
                click_y = viewport['height'] * 0.9
                
                log.info(f"[小红书] 最终兜底：点击坐标 ({click_x:.0f}, {click_y:.0f})")
                page.mouse.click(click_x, click_y)
                clicked = True
            except Exception as e:
                log.warning(f"[小红书] 坐标点击失败: {str(e)[:80]}")

        if not clicked:
            raise RuntimeError("未找到发布按钮")

        # 等待发布成功
        time.sleep(10)
        current_url = page.url
        if 'manage' in current_url or 'list' in current_url:
            log.info(f"[小红书] 发布成功: {current_url}")
        else:
            log.warning(f"[小红书] 发布后URL: {current_url}，可能仍在发布中")

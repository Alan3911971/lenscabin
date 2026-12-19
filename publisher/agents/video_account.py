# -*- coding: utf-8 -*-
"""
视频号 Agent（channels.weixin.qq.com）
流程：下载视频 → 打开视频号助手(profile持久化登录态) → 上传视频(wujie shadow DOM穿透)
     → 填短标题(16字+字符清洗) → 填描述 → 保存草稿 → AWAIT_CONFIRM
     → 人工确认后 → 打开草稿箱 → 编辑 → 点发表 → PUBLISHED
"""
import os
import time
import shutil
import logging
import urllib.request

from playwright.sync_api import sync_playwright, TimeoutError as PWTimeout

from db import update_status, get_video_abs_url

log = logging.getLogger('agent.video_account')

BASE_DIR = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
PROFILE_DIR = os.path.join(BASE_DIR, 'profiles', 'video_account')
WORK_DIR = os.path.join(BASE_DIR, 'work')
QR_DIR = os.path.join(BASE_DIR, 'qr')
QR_PUBLIC_DIR = '/merchant/ai-files/qr'   # 二维码经商家静态目录对外展示

# 短标题清洗：视频号只允许 书名号、引号、冒号、加号、问号、百分号、摄氏度；逗号用空格
ALLOWED_EXTRA = set('《》「」『』“”‘’：:＋+？?％%℃°,，')
SHORT_TITLE_MAX = 16


def clean_short_title(title):
    """清洗短标题：≤16字、去除不允许的符号"""
    out = []
    for ch in (title or ''):
        if ch == '|' or ch == '｜':
            out.append(' ')
            continue
        if ch.isalnum() or ch.isspace() or ch in ALLOWED_EXTRA or '\u4e00' <= ch <= '\u9fff':
            out.append(ch)
    cleaned = ''.join(out).strip()
    # 压缩连续空格
    cleaned = ' '.join(cleaned.split())
    return cleaned[:SHORT_TITLE_MAX] or '眼镜好物推荐'


class VideoAccountAgent:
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
        self.video_path = os.path.join(WORK_DIR, f"task{self.task_id}.mp4")
        # 优先：视频已在生产本地静态目录（/opt/lenscabin/uploads/ai/ 对应 /merchant/ai-files/）
        local_candidate = None
        idx = self.video_url.find('/merchant/ai-files/')
        if idx >= 0:
            local_candidate = '/opt/lenscabin/uploads/ai/' + self.video_url[idx + len('/merchant/ai-files/'):]
        if local_candidate and os.path.exists(local_candidate):
            shutil.copy(local_candidate, self.video_path)
            sz = os.path.getsize(self.video_path)
            log.info(f"视频从本地复制: {local_candidate} ({sz} 字节)")
            return self.video_path
        # 兜底：URL 下载
        log.info(f"下载视频: {self.video_url}")
        try:
            urllib.request.urlretrieve(self.video_url, self.video_path)
        except Exception as e:
            raise RuntimeError(f"视频下载失败: {e}")
        sz = os.path.getsize(self.video_path)
        if sz < 10000:
            raise RuntimeError(f"视频下载失败或过小: {sz}B")
        log.info(f"视频就绪: {sz} 字节")
        return self.video_path

    def _launch(self, headless=True):
        os.makedirs(PROFILE_DIR, exist_ok=True)
        if self.pw:
            try:
                self.pw.stop()
            except Exception:
                pass
        self.pw = sync_playwright().start()
        self.context = self.pw.chromium.launch_persistent_context(
            user_data_dir=PROFILE_DIR,
            executable_path='/root/.cache/ms-playwright/chromium-1223/chrome-linux64/chrome',  # 完整版 chromium（二维码/画布渲染正常）
            headless=headless,
            viewport={'width': 1440, 'height': 900},
            args=['--disable-blink-features=AutomationControlled', '--no-sandbox'],
        )
        self.page = self.context.pages[0] if self.context.pages else self.context.new_page()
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

    # ---------- shadow DOM 工具（wujie 微前端） ----------
    def _find_in_shadow(self, root, predicate, max_depth=14, depth=0):
        if not root or depth > max_depth:
            return None
        for el in root.query_selector_all('*'):
            try:
                if predicate(el):
                    return el
            except Exception:
                continue
            sr = el.evaluate_handle('e => e.shadowRoot')
            if sr:
                # 进入 shadow root 的 document
                inner = sr.as_element() if hasattr(sr, 'as_element') else None
                found = self._find_in_shadow(inner, predicate, max_depth, depth + 1) if inner else None
                if found:
                    return found
        return None

    # ---------- 阶段1：上传 + 填表 ----------
    def prepare(self):
        try:
            self._download_video()
            page = self._launch()

            # 1. 打开视频号助手（可能需登录）
            page.goto('https://channels.weixin.qq.com/', timeout=30000)
            page.wait_for_timeout(4000)

            # 2. 检查登录态（无登录会跳 login 或显示二维码）
            if 'login' in page.url or page.locator('text=登录视频号助手').count() > 0:
                ok = self._wait_for_scan(page)
                if not ok:
                    return

            # 3. 进入发表页（点击"发表视频"按钮，直接 goto 会被重定向回首页）
            page.goto('https://channels.weixin.qq.com/', timeout=30000)
            page.wait_for_timeout(4000)
            self._click_publish_entry(page)
            page.wait_for_timeout(6000)
            # 确认在发表页，否则再等
            if 'post/create' not in page.url:
                self._click_publish_entry(page)
                page.wait_for_timeout(6000)

            # 4. 上传视频（穿透 shadow DOM）
            self._upload_video(page)

            # 5. 等上传完成（进度文本消失）
            self._wait_upload_done(page)

            # 6. 填短标题
            self._fill_short_title(page)

            # 7. 填描述
            self._fill_description(page)

            # 8. 保存草稿
            self._save_draft(page)

            update_status(self.task_id, 'AWAIT_CONFIRM',
                          '视频号已上传+填表+存草稿，等待人工确认后自动发表')
            log.info(f"[视频号] 任务 {self.task_id} 已就绪等待确认")
        except Exception as e:
            log.exception(f"[视频号] prepare 异常")
            update_status(self.task_id, 'FAILED', f'视频号准备失败: {str(e)[:200]}')
        finally:
            self._close()

    def _wait_for_scan(self, page):
        """扫码登录：截图二维码 → 回写 WAIT_SCAN → 轮询等待（最长10分钟）"""
        log.info("[视频号] 检测到未登录，等待扫码")
        os.makedirs('/opt/lenscabin/uploads/ai/qr', exist_ok=True)
        qr_path = f'/opt/lenscabin/uploads/ai/qr/video_account_task{self.task_id}.png'
        qr_url = f'/merchant/ai-files/qr/video_account_task{self.task_id}.png'
        update_status(self.task_id, 'WAIT_SCAN', f'视频号需要扫码登录：{qr_url}')
        for i in range(120):  # 10分钟
            page.wait_for_timeout(3000)
            # 截取登录二维码（页面可能含二维码图片）
            try:
                page.screenshot(path=qr_path)
                update_status(self.task_id, 'WAIT_SCAN',
                              f'请扫码登录视频号：{qr_url}（扫码后自动继续）')
            except Exception:
                pass
            if 'login' not in page.url and page.locator('text=登录视频号助手').count() == 0:
                log.info("[视频号] 扫码成功")
                return True
        update_status(self.task_id, 'FAILED', '视频号扫码超时（10分钟），请重新创建任务')
        return False

    def _upload_video(self, page):
        """穿透 wujie shadow DOM 找到 file input，上传视频（放宽：任何 file input 都试）"""
        # 等上传区渲染（wujie 微前端加载慢，最多等 60 秒）
        page.wait_for_timeout(10000)
        # 截图调试：保存发表页当前状态
        try:
            os.makedirs('/opt/lenscabin/uploads/ai/qr', exist_ok=True)
            page.screenshot(path=f'/opt/lenscabin/uploads/ai/qr/debug_create_{self.task_id}.png')
        except Exception:
            pass
        uploaded = False
        for attempt in range(10):
            try:
                # 递归找任意 file input（不限定 accept）
                found = page.evaluate("""() => {
                    function walk(root, depth) {
                        if (!root || depth > 16) return null;
                        let nodes = root.querySelectorAll ? root.querySelectorAll('*') : [];
                        for (let i = 0; i < nodes.length; i++) {
                            let el = nodes[i];
                            if (el.tagName === 'INPUT' && el.type === 'file') return el;
                            if (el.shadowRoot) {
                                let f = walk(el.shadowRoot, depth + 1);
                                if (f) return f;
                            }
                        }
                        return null;
                    }
                    return walk(document, 0);
                }""")
                if not found:
                    # 尝试点击上传区触发渲染
                    self._click_upload_area(page)
                    page.wait_for_timeout(4000)
                    continue
                # 移到主文档并上传
                page.evaluate("""() => {
                    function walk(root, depth) {
                        if (!root || depth > 16) return null;
                        let nodes = root.querySelectorAll ? root.querySelectorAll('*') : [];
                        for (let i = 0; i < nodes.length; i++) {
                            let el = nodes[i];
                            if (el.tagName === 'INPUT' && el.type === 'file') return el;
                            if (el.shadowRoot) { let f = walk(el.shadowRoot, depth + 1); if (f) return f; }
                        }
                        return null;
                    }
                    let inp = walk(document, 0);
                    if (inp) {
                        document.body.appendChild(inp);
                        inp.style.cssText = 'display:block!important;opacity:1!important;position:fixed!important;top:100px!important;left:100px!important;width:300px!important;height:60px!important;z-index:999999!important;';
                    }
                }""")
                page.wait_for_timeout(500)
                page.set_input_files('input[type=file]', self.video_path)
                log.info("[视频号] 视频文件已注入上传")
                uploaded = True
                break
            except Exception as e:
                log.warning(f"[视频号] 上传尝试{attempt+1}失败: {e}")
                page.wait_for_timeout(4000)
        if not uploaded:
            raise RuntimeError('视频上传失败（多次尝试未找到上传入口）')

    def _cdp_click(self, page, x, y):
        """CDP 真实鼠标点击（穿透 wujie 微前端拦截）"""
        try:
            session = self.context.new_cdp_session(page)
            session.send('Input.dispatchMouseEvent', {
                'type': 'mousePressed', 'x': x, 'y': y, 'button': 'left', 'clickCount': 1})
            session.send('Input.dispatchMouseEvent', {
                'type': 'mouseReleased', 'x': x, 'y': y, 'button': 'left', 'clickCount': 1})
            return True
        except Exception as e:
            log.warning(f"[视频号] CDP 点击失败: {e}")
            return False

    def _click_publish_entry(self, page):
        """点击'发表视频'按钮进入发表页（Playwright locator 真实点击）"""
        clicked = False
        try:
            page.locator('text=发表视频').first.click(timeout=10000)
            clicked = True
        except Exception as e:
            log.warning(f"[视频号] locator 点击失败: {e}")
        if not clicked:
            try:
                # 兜底：JS 穿透 shadow DOM 查找
                clicked = page.evaluate("""() => {
                    function walk(root, depth) {
                        if (!root || depth > 14) return false;
                        let nodes = root.querySelectorAll ? root.querySelectorAll('button, a, div, span') : [];
                        for (let i = 0; i < nodes.length; i++) {
                            let el = nodes[i];
                            let t = (el.innerText || '').trim();
                            if (t.indexOf('发表视频') >= 0 && t.length < 20 && el.offsetParent !== null) {
                                let r = el.getBoundingClientRect();
                                if (r.width > 0 && r.height > 0) {
                                    el.dispatchEvent(new MouseEvent('click', {bubbles: true, clientX: r.x + r.width/2, clientY: r.y + r.height/2}));
                                    return true;
                                }
                            }
                            if (el.shadowRoot && walk(el.shadowRoot, depth + 1)) return true;
                        }
                        return false;
                    }
                    return walk(document, 0);
                }""")
            except Exception as e:
                log.warning(f"[视频号] JS 点击失败: {e}")
        page.wait_for_timeout(4000)
        log.info(f"[视频号] 发表视频入口: clicked={clicked} url={page.url}")
        return clicked

    def _click_upload_area(self, page):
        """找不到 file input 时，点击上传区域（含'拖拽'或'上传'文本）"""
        try:
            page.evaluate("""() => {
                function walk(root, depth) {
                    if (!root || depth > 14) return;
                    let nodes = root.querySelectorAll ? root.querySelectorAll('*') : [];
                    for (let i = 0; i < nodes.length; i++) {
                        let el = nodes[i];
                        let t = (el.innerText || '').trim();
                        if (t && (t.indexOf('上传') >= 0 || t.indexOf('拖拽') >= 0) && t.length < 30 && el.children.length <= 1) {
                            let r = el.getBoundingClientRect();
                            if (r.width > 0 && r.height > 0) {
                                el.dispatchEvent(new MouseEvent('click', {bubbles: true, clientX: r.x + r.width/2, clientY: r.y + r.height/2}));
                                return;
                            }
                        }
                        if (el.shadowRoot) walk(el.shadowRoot, depth + 1);
                    }
                }
                walk(document, 0);
            }""")
        except Exception as e:
            log.warning(f"点击上传区失败: {e}")

    def _wait_upload_done(self, page):
        """等待上传完成：'取消上传'/'%' 文本消失"""
        for i in range(60):  # 最长5分钟
            page.wait_for_timeout(5000)
            has_progress = page.evaluate("""() => {
                function walk(root, depth) {
                    if (!root || depth > 14) return false;
                    let nodes = root.querySelectorAll ? root.querySelectorAll('*') : [];
                    for (let i = 0; i < nodes.length; i++) {
                        let el = nodes[i];
                        let t = (el.innerText || '').trim();
                        if (t.indexOf('取消上传') >= 0 || (t.indexOf('%') >= 0 && t.length < 10)) return true;
                        if (el.shadowRoot && walk(el.shadowRoot, depth + 1)) return true;
                    }
                    return false;
                }
                return walk(document, 0);
            }""")
            if not has_progress:
                log.info("[视频号] 上传完成")
                return
        log.warning("[视频号] 上传进度超时，继续尝试")

    def _fill_short_title(self, page):
        title = clean_short_title(self.title)
        ok = page.evaluate("""(val) => {
            function walk(root, depth) {
                if (!root || depth > 14) return null;
                let nodes = root.querySelectorAll ? root.querySelectorAll('input') : [];
                for (let i = 0; i < nodes.length; i++) {
                    if (nodes[i].placeholder && nodes[i].placeholder.indexOf('短标题') >= 0) return nodes[i];
                }
                let all = root.querySelectorAll ? root.querySelectorAll('*') : [];
                for (let j = 0; j < all.length; j++) {
                    if (all[j].shadowRoot) { let f = walk(all[j].shadowRoot, depth + 1); if (f) return f; }
                }
                return null;
            }
            let inp = walk(document, 0);
            if (!inp) return false;
            let setter = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set;
            setter.call(inp, val);
            inp.dispatchEvent(new Event('input', {bubbles: true}));
            inp.dispatchEvent(new Event('change', {bubbles: true}));
            return true;
        }""", title)
        if not ok:
            raise RuntimeError('短标题输入框未找到')
        page.wait_for_timeout(1000)
        # 检查字符限制提示
        warn = page.evaluate("""() => {
            function walk(root, depth) {
                if (!root || depth > 14) return null;
                let nodes = root.querySelectorAll ? root.querySelectorAll('*') : [];
                for (let i = 0; i < nodes.length; i++) {
                    let el = nodes[i];
                    let t = (el.innerText || '').trim();
                    if (t.indexOf('限制') >= 0 || t.indexOf('特殊字符') >= 0) return t.slice(0, 60);
                    if (el.shadowRoot) { let f = walk(el.shadowRoot, depth + 1); if (f) return f; }
                }
                return null;
            }
            return walk(document, 0);
        }""")
        if warn:
            log.warning(f"[视频号] 标题提示: {warn}，继续（标题已清洗）")
        log.info(f"[视频号] 短标题: {title}")

    def _fill_description(self, page):
        ok = page.evaluate("""(desc) => {
            function walk(root, depth) {
                if (!root || depth > 14) return null;
                let nodes = root.querySelectorAll ? root.querySelectorAll('*') : [];
                for (let i = 0; i < nodes.length; i++) {
                    let el = nodes[i];
                    if (el.isContentEditable && el.offsetParent !== null) {
                        let r = el.getBoundingClientRect();
                        if (r.width > 100 && r.height > 30) return el;
                    }
                }
                let all = root.querySelectorAll ? root.querySelectorAll('*') : [];
                for (let j = 0; j < all.length; j++) {
                    if (all[j].shadowRoot) { let f = walk(all[j].shadowRoot, depth + 1); if (f) return f; }
                }
                return null;
            }
            let ed = walk(document, 0);
            if (!ed) return false;
            ed.focus();
            ed.innerText = desc;
            ed.dispatchEvent(new Event('input', {bubbles: true}));
            return true;
        }""", self.description[:1000])
        if not ok:
            raise RuntimeError('描述输入框未找到')
        log.info(f"[视频号] 描述已填 ({len(self.description)} 字)")

    def _save_draft(self, page):
        """滚动到底部，点'保存草稿'"""
        clicked = page.evaluate("""() => {
            function walk(root, depth) {
                if (!root || depth > 14) return false;
                let nodes = root.querySelectorAll ? root.querySelectorAll('button, span, div') : [];
                for (let i = 0; i < nodes.length; i++) {
                    let el = nodes[i];
                    let t = (el.innerText || '').trim();
                    if (t === '保存草稿' && el.offsetParent !== null && el.children.length <= 2) {
                        let r = el.getBoundingClientRect();
                        el.scrollIntoView({block: 'center'});
                        el.dispatchEvent(new MouseEvent('click', {bubbles: true, clientX: r.x + r.width/2, clientY: r.y + r.height/2}));
                        return true;
                    }
                    if (el.shadowRoot && walk(el.shadowRoot, depth + 1)) return true;
                }
                return false;
            }
            return walk(document, 0);
        }""")
        if not clicked:
            # 坐标兜底：滚动到底部找按钮
            page.mouse.wheel(0, 3000)
            page.wait_for_timeout(1500)
            page.evaluate("""() => {
                function walk(root, depth) {
                    if (!root || depth > 14) return false;
                    let nodes = root.querySelectorAll ? root.querySelectorAll('button') : [];
                    for (let i = 0; i < nodes.length; i++) {
                        let el = nodes[i];
                        let t = (el.innerText || '').trim();
                        if (t === '保存草稿' && el.offsetParent !== null) {
                            let r = el.getBoundingClientRect();
                            el.dispatchEvent(new MouseEvent('click', {bubbles: true, clientX: r.x + r.width/2, clientY: r.y + r.height/2}));
                            return true;
                        }
                    }
                    let all = root.querySelectorAll ? root.querySelectorAll('*') : [];
                    for (let j = 0; j < all.length; j++) {
                        if (all[j].shadowRoot && walk(all[j].shadowRoot, depth + 1)) return true;
                    }
                    return false;
                }
                return walk(document, 0);
            }""")
        page.wait_for_timeout(3000)
        log.info("[视频号] 草稿已保存")

    # ---------- 阶段2：确认后发表 ----------
    def publish(self):
        try:
            page = self._launch()
            # 1. 打开首页 → 内容管理 → 草稿箱（左侧菜单，post/list 会被重定向）
            page.goto('https://channels.weixin.qq.com/', timeout=30000)
            page.wait_for_timeout(4000)
            try:
                page.locator('text=内容管理').first.click(timeout=8000)
                log.info("[视频号] 已点开内容管理")
            except Exception as e:
                log.warning(f"[视频号] 内容管理点击失败: {e}")
            page.wait_for_timeout(3000)
            # 2. 点左侧"草稿箱"子菜单
            clicked = page.evaluate("""() => {
                function walk(root, depth) {
                    if (!root || depth > 14) return false;
                    let nodes = root.querySelectorAll ? root.querySelectorAll('*') : [];
                    for (let i = 0; i < nodes.length; i++) {
                        let el = nodes[i];
                        let t = (el.innerText || '').trim();
                        if (t === '草稿箱' && el.offsetParent !== null && el.children.length <= 2) {
                            let r = el.getBoundingClientRect();
                            el.dispatchEvent(new MouseEvent('click', {bubbles: true, clientX: r.x + r.width/2, clientY: r.y + r.height/2}));
                            return true;
                        }
                        if (el.shadowRoot && walk(el.shadowRoot, depth + 1)) return true;
                    }
                    return false;
                }
                return walk(document, 0);
            }""")
            log.info(f"[视频号] 草稿箱菜单点击: {clicked}")
            page.wait_for_timeout(5000)
            # 3. 打开最新草稿（hover 卡片 → 点编辑图标）
            opened = self._open_draft_edit(page)
            if not opened:
                raise RuntimeError('未找到草稿')
            page.wait_for_timeout(8000)
            # 4. 点发表（滚动到按钮）
            published = self._click_publish(page)
            if not published:
                raise RuntimeError('发表按钮点击失败')
            # 5. 验证跳转（发表成功后跳回列表页）
            page.wait_for_timeout(6000)
            if '/post/list' in page.url or 'platform' in page.url:
                update_status(self.task_id, 'PUBLISHED', '已发布到视频号成功（审核中）')
                log.info(f"[视频号] 任务 {self.task_id} 发布成功")
            else:
                raise RuntimeError(f'发布后页面未跳转: {page.url}')
        except Exception as e:
            log.exception(f"[视频号] publish 异常")
            update_status(self.task_id, 'FAILED', f'视频号发表失败: {str(e)[:200]}')
        finally:
            self._close()

    def _open_draft_edit(self, page):
        """草稿箱中 hover 最新草稿卡片 → 点编辑图标 → 打开草稿发稿页"""
        try:
            card = page.locator('.post-draft-item').first
            count = page.locator('.post-draft-item').count()
            log.info(f"[视频号] 草稿卡片数: {count}")
            if count == 0:
                return False
            card.hover(timeout=8000)
            page.wait_for_timeout(1000)
            page.locator('.post-draft-item .opr-item').first.click(timeout=8000)
            page.wait_for_timeout(3000)
            return '/post/create' in page.url
        except Exception as e:
            log.warning(f"[视频号] 打开草稿失败: {e}")
            return False

    def _click_publish(self, page):
        """滚动到底部找'发表'按钮并点击"""
        page.mouse.wheel(0, 4000)
        page.wait_for_timeout(2000)
        page.mouse.wheel(0, 4000)
        page.wait_for_timeout(2000)
        return page.evaluate("""() => {
            function walk(root, depth) {
                if (!root || depth > 14) return false;
                let nodes = root.querySelectorAll ? root.querySelectorAll('button, [class*="btn"], [role="button"], div, span') : [];
                for (let i = 0; i < nodes.length; i++) {
                    let el = nodes[i];
                    let t = (el.innerText || '').trim();
                    if (t === '发表' && el.offsetParent !== null && el.children.length <= 3 && el.getBoundingClientRect().width > 40) {
                        let r = el.getBoundingClientRect();
                        el.dispatchEvent(new MouseEvent('click', {bubbles: true, clientX: r.x + r.width/2, clientY: r.y + r.height/2}));
                        return true;
                    }
                }
                let all = root.querySelectorAll ? root.querySelectorAll('*') : [];
                for (let j = 0; j < all.length; j++) {
                    if (all[j].shadowRoot && walk(all[j].shadowRoot, depth + 1)) return true;
                }
                return false;
            }
            return walk(document, 0);
        }""")

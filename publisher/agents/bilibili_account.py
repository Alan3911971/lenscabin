# -*- coding: utf-8 -*-
"""
B站 Agent（member.bilibili.com）
流程：下载视频 → 打开投稿页(storage_state 登录态) → 上传视频(file input)
     → 填标题(80字) → 填简介(Quill contenteditable) → 选创作声明(AI声明体系)
     → 存草稿 → AWAIT_CONFIRM
     → 人工确认后 → 打开稿件管理草稿箱 → 编辑草稿 → 立即投稿 → PUBLISHED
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
log = logging.getLogger('agent.bilibili')

PROFILE_FILE = os.path.join(BASE_DIR, 'profiles', '哔哩哔哩.json')
WORK_DIR = os.path.join(BASE_DIR, 'work')

UPLOAD_URL = 'https://member.bilibili.com/platform/upload/video/frame'
DRAFT_URL = 'https://member.bilibili.com/platform/upload-manager/article'

TITLE_MAX = 80
# 创作声明（B站 2024 AI 声明体系）：内容无需标注 / 含AI生成内容 / 含虚构演绎内容 /
# 内容含营销信息 / 个人观点仅供参考 / 内容为转载
# 默认"内容无需标注"；如需标注 AI 生成改为 DECLARE_DEFAULT = '含AI生成内容'
DECLARE_DEFAULT = '内容无需标注'


def clean_title(title):
    """B站标题清洗：≤80字、去竖线，保留常用符号"""
    out = []
    for ch in (title or ''):
        if ch == '|' or ch == '｜':
            out.append(' ')
            continue
        if ch.isalnum() or ch.isspace() or '\u4e00' <= ch <= '\u9fff':
            out.append(ch)
    cleaned = ' '.join(''.join(out).split())
    return cleaned[:TITLE_MAX] or '眼镜好物推荐'


class BilibiliAccountAgent:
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
        self.video_path = os.path.join(WORK_DIR, f"bili_task{self.task_id}.mp4")
        idx = self.video_url.find('/merchant/ai-files/')
        local_candidate = None
        if idx >= 0:
            local_candidate = '/opt/lenscabin/uploads/ai/' + self.video_url[idx + len('/merchant/ai-files/'):]
        if local_candidate and os.path.exists(local_candidate):
            shutil.copy(local_candidate, self.video_path)
            log.info(f"[B站] 视频本地复制: {local_candidate} ({os.path.getsize(self.video_path)}B)")
            return self.video_path
        log.info(f"[B站] 下载视频: {self.video_url}")
        urllib.request.urlretrieve(self.video_url, self.video_path)
        sz = os.path.getsize(self.video_path)
        if sz < 10000:
            raise RuntimeError(f"视频下载失败或过小: {sz}B")
        log.info(f"[B站] 视频就绪: {sz}B")
        return self.video_path

    def _launch(self, headless=False):
        """B站用 storage_state json 登录态（非 persistent context）。
        ⚠️ headless 必须为 False：B站上传在 headless chromium 下卡 0%，
        需在有头模式（xvfb-run -a）下运行，实测 Xvfb 下上传正常。
        """
        if self.pw:
            try:
                self.pw.stop()
            except Exception:
                pass
        self.pw = sync_playwright().start()
        self.browser = self.pw.chromium.launch(
            headless=headless,
            executable_path='/root/.cache/ms-playwright/chromium-1223/chrome-linux64/chrome',
            args=['--disable-blink-features=AutomationControlled', '--no-sandbox', '--disable-dev-shm-usage'],
        )
        ctx_kwargs = dict(
            storage_state=PROFILE_FILE if os.path.exists(PROFILE_FILE) else None,
            user_agent='Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36',
            viewport={'width': 1440, 'height': 900},
        )
        self.context = self.browser.new_context(**ctx_kwargs)
        self.page = self.context.new_page()
        return self.page

    def _close(self):
        try:
            if self.context:
                self.context.close()
        except Exception:
            pass
        self.context = None
        try:
            if self.browser:
                self.browser.close()
        except Exception:
            pass
        self.browser = None
        if self.pw:
            try:
                self.pw.stop()
            except Exception:
                pass
            self.pw = None

    def _extract_cover(self):
        """用 cv2 从视频抽帧生成封面图（取 1/2 处帧，宽 640，jpg）"""
        try:
            import cv2
            cap = cv2.VideoCapture(self.video_path)
            if not cap.isOpened():
                log.warning("[B站] 视频无法打开，跳过封面生成")
                return None
            total = int(cap.get(cv2.CAP_PROP_FRAME_COUNT)) or 0
            fps = cap.get(cv2.CAP_PROP_FPS) or 25
            target = int((total / 2) if total > 0 else fps * 1.5)
            cap.set(cv2.CAP_PROP_POS_FRAMES, max(target - 1, 0))
            ok, frame = cap.read()
            cap.release()
            if not ok:
                return None
            h, w = frame.shape[:2]
            if w > 640:
                frame = cv2.resize(frame, (640, int(h * 640 / w)))
            cover = os.path.join(WORK_DIR, f'bili_task{self.task_id}_cover.jpg')
            cv2.imwrite(cover, frame, [cv2.IMWRITE_JPEG_QUALITY, 85])
            log.info(f"[B站] 封面已抽帧: {cover} ({os.path.getsize(cover)}B)")
            return cover
        except Exception as e:
            log.warning(f"[B站] 封面抽帧失败: {str(e)[:100]}")
            return None

    def _cover_is_empty(self, page):
        """检测编辑页封面是否已设置：.cover-empty 存在（无封面）→ True"""
        try:
            page.wait_for_timeout(2000)
            empty_n = page.locator('.cover-empty').count()
            cover_imgs = page.evaluate("""
              () => {
                const els = document.querySelectorAll('.cover img');
                return [...els].filter(i => i.offsetParent !== null && (i.src || '').length > 0).length;
              }
            """)
            log.info(f"[B站] 封面检测: cover_empty={empty_n} cover_imgs={cover_imgs}")
            if empty_n > 0:
                return True
            return cover_imgs == 0
        except Exception as e:
            log.warning(f"[B站] 封面检测异常(视为空): {str(e)[:80]}")
            return True

    def _set_cover(self, page, cover_path):
        """编辑页上传封面（已实测验证的完整流程）：
        点添加封面 → 上传 4:3 图 → 勾选'双比例同步'（不勾选时完成按钮无效）
        → 点'完成'（div.button.submit 非 button 标签，需 JS 触发）→ 验证弹窗关闭
        """
        try:
            page.locator('text=添加封面').first.click(timeout=8000)
            page.wait_for_timeout(4000)
            # 上传 4:3 封面（弹窗内第一个 image file input）
            finput = page.locator('.bcc-dialog input[type=file][accept*="image"]').first
            finput.set_input_files(cover_path)
            log.info(f"[B站] 封面图片已注入: {os.path.basename(cover_path)}")
            time.sleep(8)
            # 勾选双比例同步
            page.evaluate("""() => {
                const sw = document.querySelector('.sync-checkbox-wrapper, .sync-checkbox');
                if (sw) sw.click();
            }""")
            page.wait_for_timeout(2500)
            # 点完成（JS 触发，元素是 div 非 button）
            ok = page.evaluate("""() => {
                const all = [...document.querySelectorAll('.bcc-dialog *')];
                const el = all.find(e => (e.innerText || '').trim() === '完成'
                                       && e.offsetParent !== null
                                       && e.getBoundingClientRect().width > 30);
                if (!el) return false;
                el.click();
                return true;
            }""")
            if not ok:
                log.warning("[B站] 封面完成按钮未找到")
                return False
            # 验证弹窗关闭（可见性，DOM 中 .bcc-dialog 可能常驻）
            for i in range(10):
                page.wait_for_timeout(2000)
                vis = page.evaluate("""() => {
                    const d = document.querySelector('.bcc-dialog');
                    return d ? d.offsetParent !== null : 'gone';
                }""")
                if vis is False or vis == 'gone':
                    log.info("[B站] 封面弹窗已关闭")
                    return True
            log.warning("[B站] 封面弹窗关闭超时")
            return False
        except Exception as e:
            log.warning(f"[B站] 封面设置失败: {str(e)[:120]}")
            return False

    def _need_login(self, page):
        """判断是否落在登录页（B站 passport）"""
        u = page.url.lower()
        for m in ['passport', 'login', 'sso']:
            if m in u:
                return True
        try:
            body = page.evaluate('document.body ? document.body.innerText.slice(0,1500) : ""') or ''
            for t in ['扫码登录', '账号密码登录', '短信登录']:
                if t in body and page.locator('button:has-text("%s")' % t).count() > 0:
                    return True
        except Exception:
            pass
        return False

    # ---------- 阶段1：上传 + 填表 ----------
    def prepare(self):
        try:
            self._download_video()
            page = self._launch()

            page.goto(UPLOAD_URL, timeout=45000)
            page.wait_for_timeout(6000)

            if self._need_login(page):
                self._wait_for_scan(page)
                # 扫码后再进入投稿页
                page.goto(UPLOAD_URL, timeout=45000)
                page.wait_for_timeout(6000)

            # 上传视频（B站投稿页第一个 mp4 file input）
            finput = page.locator('input[type=file][accept*="mp4"]').first
            finput.set_input_files(self.video_path)
            log.info(f"[B站] 视频已注入上传: {os.path.basename(self.video_path)}")

            # 等待表单渲染（标题框出现）
            page.wait_for_selector('input[placeholder="请输入稿件标题"]', timeout=90000)
            page.wait_for_timeout(4000)

            # 等待上传真正完成（'上传完成' 且无 '上传中'；文案可能提前出现，需等 100%）
            self._wait_upload_done(page)

            # 填标题
            self._fill_title(page)

            # 填简介（Quill contenteditable）
            self._fill_description(page)

            # 选创作声明
            self._select_declare(page)

            # 存草稿
            self._save_draft(page)

            update_status(self.task_id, 'AWAIT_CONFIRM',
                          'B站已上传+填表+存草稿，等待人工确认后自动投稿')
            log.info(f"[B站] 任务 {self.task_id} 已就绪等待确认")
        except Exception as e:
            log.exception(f"[B站] prepare 异常")
            update_status(self.task_id, 'FAILED', f'B站准备失败: {str(e)[:200]}')
        finally:
            self._close()

    def _wait_for_scan(self, page):
        """B站登录态失效时等待扫码（最长10分钟）"""
        log.info("[B站] 检测到未登录，等待扫码")
        os.makedirs('/opt/lenscabin/uploads/ai/qr', exist_ok=True)
        qr_path = f'/opt/lenscabin/uploads/ai/qr/bilibili_task{self.task_id}.png'
        qr_url = f'/merchant/ai-files/qr/bilibili_task{self.task_id}.png'
        update_status(self.task_id, 'WAIT_SCAN', f'B站需要扫码登录：{qr_url}')
        for i in range(120):
            page.wait_for_timeout(3000)
            try:
                page.screenshot(path=qr_path)
                update_status(self.task_id, 'WAIT_SCAN', f'请扫码登录B站：{qr_url}（扫码后自动继续）')
            except Exception:
                pass
            if not self._need_login(page):
                log.info("[B站] 扫码成功")
                return True
        update_status(self.task_id, 'FAILED', 'B站扫码超时（10分钟），请重新创建任务')
        return False

    def _wait_upload_done(self, page, timeout=180):
        """等待上传真正完成：'上传完成' 文本出现且无 '上传中'。
        注意：B站"上传完成"文案可能提前出现（上传仍在进行），
        必须等 '上传中' 字样消失（100%）再操作，否则存草稿静默失败。
        """
        for i in range(int(timeout / 5)):
            page.wait_for_timeout(5000)
            try:
                st = page.evaluate("document.body ? document.body.innerText : ''")
            except Exception:
                st = ''
            if '上传完成' in st and '上传中' not in st:
                log.info(f"[B站] 上传完成（等待 {i + 1} * 5s）")
                return True
        log.warning("[B站] 等待上传完成超时，继续尝试存草稿")
        return False

    def _fill_title(self, page):
        title = clean_title(self.title)
        ok = page.evaluate("""(val) => {
            const inp = document.querySelector('input[placeholder="请输入稿件标题"]');
            if (!inp) return false;
            const setter = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set;
            setter.call(inp, val);
            inp.dispatchEvent(new Event('input', {bubbles: true}));
            inp.dispatchEvent(new Event('change', {bubbles: true}));
            return true;
        }""", title)
        if not ok:
            raise RuntimeError('B站标题输入框未找到')
        page.wait_for_timeout(800)
        log.info(f"[B站] 标题: {title}")

    def _fill_description(self, page):
        """简介：Quill 编辑器 contenteditable div"""
        desc = (self.description or '').strip()[:1900]
        ok = page.evaluate("""(val) => {
            const els = document.querySelectorAll('div.ql-editor');
            let target = null;
            for (const el of els) {
                if (el.offsetParent !== null) { target = el; break; }
            }
            if (!target) return false;
            target.focus();
            // 清空
            target.innerHTML = '';
            document.execCommand('insertText', false, val);
            target.dispatchEvent(new Event('input', {bubbles: true}));
            target.dispatchEvent(new Event('change', {bubbles: true}));
            return true;
        }""", desc)
        if not ok:
            log.warning("[B站] 简介编辑器未找到，跳过简介")
        else:
            log.info(f"[B站] 简介已填 ({len(desc)}字)")
        page.wait_for_timeout(500)

    def _select_declare(self, page):
        """创作声明（AI声明体系），默认选 DECLARE_DEFAULT"""
        try:
            page.locator('input[placeholder="请选择符合您视频内容的创作声明"]').click(timeout=8000)
            page.wait_for_timeout(1500)
            opt = page.locator('.bcc-option:has-text("%s")' % DECLARE_DEFAULT).first
            opt.click(timeout=6000)
            page.wait_for_timeout(800)
            val = page.evaluate("""() => {
                const el = document.querySelector('input[placeholder="请选择符合您视频内容的创作声明"]');
                return el ? el.value : '';
            }""")
            log.info(f"[B站] 创作声明已选: {val or DECLARE_DEFAULT}")
        except Exception as e:
            log.warning(f"[B站] 创作声明选择失败(存草稿可能仍可继续): {str(e)[:120]}")
            # 点空白处收起下拉
            try:
                page.mouse.click(200, 300)
            except Exception:
                pass

    def _save_draft(self, page):
        """点存草稿"""
        # 滚动到底部确保按钮可见
        page.evaluate('window.scrollTo(0, document.body.scrollHeight)')
        page.wait_for_timeout(1000)
        clicked = False
        try:
            page.locator('.submit-draft, button:has-text("存草稿")').first.click(timeout=10000)
            clicked = True
        except Exception as e:
            log.warning(f"[B站] 存草稿点击失败: {str(e)[:100]}")
        if not clicked:
            raise RuntimeError('B站存草稿按钮未找到')
        # 验证存草稿成功：跳转到稿件管理页（草稿箱出现草稿）或弹成功提示
        saved = False
        for i in range(8):
            page.wait_for_timeout(2000)
            try:
                u = page.url
                b = page.evaluate("document.body ? document.body.innerText.slice(0, 600) : ''")
            except Exception:
                u, b = '', ''
            if 'upload-manager' in u or ('草稿' in b and '当前无草稿' not in b):
                saved = True
                break
        if not saved:
            log.warning(f"[B站] 存草稿后未检测到跳转/草稿，请人工检查任务 {self.task_id}")
        # 截图留档
        try:
            os.makedirs('/opt/lenscabin/uploads/ai/qr', exist_ok=True)
            page.screenshot(path=f'/opt/lenscabin/uploads/ai/qr/bili_draft_{self.task_id}.png')
        except Exception:
            pass
        log.info(f"[B站] 存草稿完成（verified={saved}），任务 {self.task_id}")

    # ---------- 阶段2：确认后发布 ----------
    def publish(self):
        try:
            page = self._launch()
            # publish 阶段也需要本地视频（用于抽帧封面）
            try:
                if not self.video_path or not os.path.exists(self.video_path):
                    self._download_video()
            except Exception:
                pass
            page.goto(DRAFT_URL + '?group=draft&page=1', timeout=45000)
            page.wait_for_timeout(8000)

            # 提取草稿卡片的编辑链接（a[href*="type=draft"]），直接进入编辑页
            edit_url = self._get_draft_edit_url(page)
            if not edit_url:
                raise RuntimeError('未找到草稿（草稿箱为空或标题不匹配）')
            page.goto(edit_url, timeout=45000)
            # 等编辑页加载完成（标题框出现）
            page.wait_for_selector('input[placeholder="请输入稿件标题"]', timeout=60000)
            page.wait_for_timeout(5000)

            # 检测封面：为空则抽帧上传封面（B站发布强制要求封面）
            if self._cover_is_empty(page):
                cover = self._extract_cover()
                if cover and self._set_cover(page, cover):
                    log.info("[B站] 封面已设置")
                else:
                    log.warning("[B站] 封面设置未完成，继续尝试投稿")

            # 编辑页点"立即投稿"（先滚动到底，等待弹窗遮罩消失）
            page.evaluate('window.scrollTo(0, document.body.scrollHeight)')
            page.wait_for_timeout(2500)
            submitted = False
            for sel in ['.submit-add', 'button:has-text("立即投稿")']:
                try:
                    loc = page.locator(sel).first
                    if loc.count() > 0:
                        loc.scroll_into_view_if_needed(timeout=5000)
                        loc.click(timeout=10000)
                        submitted = True
                        break
                except Exception as e:
                    log.warning(f"[B站] 立即投稿点击失败: {str(e)[:80]}")
            if not submitted:
                # 截图留档 + JS 坐标兜底点击
                try:
                    page.screenshot(path=f'/opt/lenscabin/uploads/ai/qr/bili_btn_{self.task_id}.png')
                except Exception:
                    pass
                try:
                    btn = page.evaluate("""() => {
                        const bs = [...document.querySelectorAll('button, [class*="submit"]')];
                        const b = bs.find(x => (x.innerText || '').trim() === '立即投稿' || (x.className || '').includes('submit-add'));
                        if (!b) return null;
                        const r = b.getBoundingClientRect();
                        return {x: r.x + r.width / 2, y: r.y + r.height / 2};
                    }""")
                    if btn:
                        page.mouse.click(btn['x'], btn['y'])
                        submitted = True
                        log.info(f"[B站] 兜底坐标点击立即投稿: {btn}")
                except Exception as e:
                    log.warning(f"[B站] 兜底点击失败: {str(e)[:80]}")
            if not submitted:
                raise RuntimeError('立即投稿按钮未找到（编辑页未加载或页面结构变化）')

            # 验证投稿成功：等待弹窗提示/页面跳转/草稿消失
            published = self._verify_published(page)
            if not published:
                try:
                    os.makedirs('/opt/lenscabin/uploads/ai/qr', exist_ok=True)
                    page.screenshot(path=f'/opt/lenscabin/uploads/ai/qr/bili_fail_{self.task_id}.png')
                    log.info(f"[B站] 投稿未确认，截图留档 bili_fail_{self.task_id}.png")
                except Exception:
                    pass
                raise RuntimeError('投稿未确认成功（可能弹出必填提示，请人工检查）')
            update_status(self.task_id, 'PUBLISHED', 'B站已投稿成功')
            log.info(f"[B站] 任务 {self.task_id} 已投稿")
        except Exception as e:
            log.exception(f"[B站] publish 异常")
            update_status(self.task_id, 'FAILED', f'B站投稿失败: {str(e)[:200]}')
        finally:
            self._close()

    def _get_draft_edit_url(self, page):
        """从草稿箱列表提取草稿卡片的编辑链接（href 直连，绕过 hover 按钮）"""
        # 优先按任务标题匹配
        try:
            title_part = clean_title(self.title)[:20]
            if title_part:
                card = page.locator('.bcc-cmad-card:has-text("%s")' % title_part).first
                if card.count() > 0:
                    href = card.locator('a[href*="draft"], a.bcc-cmadc-btn.edit').first.get_attribute('href')
                    if href:
                        log.info(f"[B站] 按标题定位草稿: {title_part}")
                        return href if href.startswith('http') else 'https://member.bilibili.com' + href
        except Exception:
            pass
        # 兜底：第一张草稿卡片
        try:
            href = page.locator('.bcc-cmad-card a[href*="draft"], .bcc-cmad-card a.bcc-cmadc-btn.edit').first.get_attribute('href')
            if href:
                log.info("[B站] 兜底定位第一张草稿")
                return href if href.startswith('http') else 'https://member.bilibili.com' + href
        except Exception as e:
            log.warning(f"[B站] 草稿链接提取失败: {str(e)[:80]}")
        return None

    def _verify_published(self, page, timeout=40):
        """投稿后验证成功信号：toast 提示/跳转稿件管理/URL 变化"""
        for i in range(int(timeout / 2)):
            page.wait_for_timeout(2000)
            try:
                b = page.evaluate("document.body ? document.body.innerText.slice(0, 1200) : ''")
                u = page.url
            except Exception:
                b, u = '', ''
            # 成功信号：提示"稿件投递成功/发布成功/投稿成功" 或 跳回稿件管理
            if any(k in b for k in ['稿件投递成功', '发布成功', '投稿成功', '已发布', '发布完成']):
                return True
            if 'upload-manager' in u or 'content/manage' in u:
                return True
        return False


if __name__ == '__main__':
    # 独立自测：python3 bilibili_account.py <task_id>
    import sys
    import json
    from db import get_task
    tid = int(sys.argv[1]) if len(sys.argv) > 1 else 0
    task = get_task(tid)
    if not task:
        print('task not found')
        sys.exit(1)
    agent = BilibiliAccountAgent(task)
    if len(sys.argv) > 2 and sys.argv[2] == 'publish':
        agent.publish()
    else:
        agent.prepare()

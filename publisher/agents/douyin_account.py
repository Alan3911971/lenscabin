# -*- coding: utf-8 -*-
"""
抖音 Agent（creator.douyin.com 创作者中心）
流程：下载视频 → 打开上传页(storage_state 登录态，失效则扫码) → 上传视频(file input)
     → 填标题 → 等上传完成 → 存草稿 → AWAIT_CONFIRM
     → 人工确认后 → 打开草稿箱 → 进入草稿发布页 → 点发布 → PUBLISHED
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
log = logging.getLogger('agent.douyin')

PROFILE_FILE = os.path.join(BASE_DIR, 'profiles', '抖音.json')
WORK_DIR = os.path.join(BASE_DIR, 'work')

UPLOAD_URL = 'https://creator.douyin.com/creator-micro/content/upload'
MANAGE_URL = 'https://creator.douyin.com/creator-micro/content/manage'

TITLE_MAX = 30  # 抖音标题上限 30 字


def clean_title(title):
    """抖音标题清洗：≤55字、去竖线"""
    out = []
    for ch in (title or ''):
        if ch == '|' or ch == '｜':
            out.append(' ')
            continue
        if ch.isalnum() or ch.isspace() or '\u4e00' <= ch <= '\u9fff':
            out.append(ch)
    cleaned = ' '.join(''.join(out).split())
    return cleaned[:TITLE_MAX] or '眼镜好物推荐'


class DouyinAccountAgent:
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
        self.video_path = os.path.join(WORK_DIR, f"douyin_task{self.task_id}.mp4")
        idx = self.video_url.find('/merchant/ai-files/')
        local_candidate = None
        if idx >= 0:
            local_candidate = '/opt/lenscabin/uploads/ai/' + self.video_url[idx + len('/merchant/ai-files/'):]
        if local_candidate and os.path.exists(local_candidate):
            shutil.copy(local_candidate, self.video_path)
            log.info(f"[抖音] 视频本地复制: {local_candidate} ({os.path.getsize(self.video_path)}B)")
            return self.video_path
        log.info(f"[抖音] 下载视频: {self.video_url}")
        urllib.request.urlretrieve(self.video_url, self.video_path)
        sz = os.path.getsize(self.video_path)
        if sz < 10000:
            raise RuntimeError(f"视频下载失败或过小: {sz}B")
        log.info(f"[抖音] 视频就绪: {sz}B")
        return self.video_path

    def _launch(self, headless=False):
        from .browser_utils import launch_browser
        self.pw, self.context, self.page = launch_browser('抖音', headless=headless)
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

    def _need_login(self, page):
        """判断是否落在登录页（抖音 passport/扫码登录）"""
        u = page.url.lower()
        for m in ['login', 'passport', 'sso']:
            if m in u:
                return True
        try:
            body = page.evaluate('document.body ? document.body.innerText.slice(0,1500) : ""') or ''
            for t in ['扫码登录', '验证码登录', '身份验证']:
                if t in body:
                    return True
        except Exception:
            pass
        return False

    def _wait_for_scan(self, page):
        """登录态失效时等待扫码（最长20分钟），含抖音身份验证（短信验证码）交互，成功后保存新登录态"""
        log.info("[抖音] 检测到未登录，等待扫码")
        os.makedirs('/opt/lenscabin/uploads/ai/qr', exist_ok=True)
        os.makedirs('/tmp/scan_bind', exist_ok=True)
        qr_path = f'/opt/lenscabin/uploads/ai/qr/douyin_task{self.task_id}.png'
        qr_url = f'/merchant/ai-files/qr/douyin_task{self.task_id}.png'
        sms_file = '/tmp/scan_bind/sms_code_抖音.txt'
        if os.path.exists(sms_file):
            os.remove(sms_file)
        sms_sent = False
        code_filled = False
        update_status(self.task_id, 'WAIT_SCAN', f'抖音需要扫码登录：{qr_url}')
        for i in range(400):
            page.wait_for_timeout(3000)
            try:
                page.screenshot(path=qr_path)
                b = page.evaluate("document.body ? document.body.innerText.slice(0, 1500) : ''")
            except Exception:
                b = ''
            # 抖音身份验证交互：检测弹窗 → 点接收短信验证码
            if not sms_sent and '身份验证' in b and '短信验证码' in b:
                try:
                    page.locator('text=接收短信验证码').first.click(timeout=5000)
                    sms_sent = True
                    log.info("[抖音] 身份验证：已点接收短信验证码")
                    update_status(self.task_id, 'WAIT_SCAN', '请查收手机短信验证码，并在后台输入框提交')
                    page.wait_for_timeout(2000)
                except Exception as e:
                    log.warning(f"[抖音] 点接收短信失败: {str(e)[:80]}")
            # 读外部验证码文件填入
            if sms_sent and not code_filled and os.path.exists(sms_file):
                try:
                    code = open(sms_file, encoding='utf-8').read().strip()
                    if code:
                        log.info(f"[抖音] 收到验证码: {code}")
                        page.evaluate("""(val) => {
                            const ins = [...document.querySelectorAll('input')].filter(i => i.offsetParent !== null);
                            const t = ins.find(i => (i.getAttribute('placeholder')||'').includes('验证码')) || ins[0];
                            if (!t) return;
                            const s = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set;
                            s.call(t, val);
                            t.dispatchEvent(new Event('input', {bubbles: true}));
                            t.dispatchEvent(new Event('change', {bubbles: true}));
                        }""", code)
                        page.wait_for_timeout(1000)
                        for sel in ['text=确认', 'text=完成', 'button:has-text("验证")', 'text=提交']:
                            try:
                                loc = page.locator(sel).first
                                if loc.count() > 0:
                                    loc.click(timeout=4000)
                                    break
                            except Exception:
                                continue
                        code_filled = True
                        os.remove(sms_file)
                except Exception as e:
                    log.warning(f"[抖音] 验证码填入失败: {str(e)[:100]}")
            if i % 3 == 0:
                update_status(self.task_id, 'WAIT_SCAN', f'请用抖音APP扫码登录：{qr_url}（扫码后自动继续）')
            if not self._need_login(page):
                log.info("[抖音] 扫码成功")
                try:
                    self.context.storage_state(path=PROFILE_FILE)
                    log.info(f"[抖音] 登录态已保存: {PROFILE_FILE} ({os.path.getsize(PROFILE_FILE)}B)")
                except Exception as e:
                    log.warning(f"[抖音] 登录态保存失败: {str(e)[:80]}")
                return True
        update_status(self.task_id, 'FAILED', '抖音扫码超时（20分钟），请重新创建任务')
        return False

    # ---------- 阶段1：上传 + 填表 ----------
    def prepare(self):
        try:
            self._download_video()
            page = self._launch()

            page.goto(UPLOAD_URL, timeout=60000)
            page.wait_for_timeout(15000)

            if self._need_login(page):
                self._wait_for_scan(page)
                # 扫码成功后，重新启动浏览器，确保登录态已保存
                self._close()
                page = self._launch()
                page.goto(UPLOAD_URL, timeout=60000)
                page.wait_for_timeout(15000)

            # 上传视频（上传页第一个 file input）
            finput = page.locator('input[type=file]').first
            finput.wait_for(state='attached', timeout=60000)
            finput.set_input_files(self.video_path)
            log.info(f"[抖音] 视频已注入上传: {os.path.basename(self.video_path)}")

            # 等待上传完成
            self._wait_upload_done(page)

            # 填标题
            self._fill_title(page)

            # 等待视频真正上传完成（至少等60秒）
            log.info("[抖音] 等待视频上传完成（60秒）")
            page.wait_for_timeout(60000)

            # 滚动到页面底部找发布按钮
            page.evaluate("window.scrollTo(0, document.body.scrollHeight)")
            page.wait_for_timeout(2000)

            # 自动发布
            success = self._auto_publish(page)

            if success:
                update_status(self.task_id, 'PUBLISHED',
                              '抖音已自动发布')
                log.info(f"[抖音] 任务 {self.task_id} 已自动发布成功")
            else:
                update_status(self.task_id, 'AWAIT_CONFIRM',
                              '抖音已点击发布，请在内容管理页确认')
                log.warning(f"[抖音] 任务 {self.task_id} 发布状态待确认")
        except Exception as e:
            log.exception(f"[抖音] prepare 异常")
            update_status(self.task_id, 'FAILED', f'抖音准备失败: {str(e)[:200]}')
        finally:
            self._close()

    def _wait_upload_done(self, page, timeout=120):
        """等待上传完成：标题输入框出现 或 视频预览出现"""
        for i in range(int(timeout / 5)):
            page.wait_for_timeout(5000)
            try:
                b = page.evaluate("document.body ? document.body.innerText : ''")
                has_title_box = page.evaluate("""() => {
                    const els = [...document.querySelectorAll('textarea, input[type=text]')];
                    return els.some(el => (el.getAttribute('placeholder')||'').includes('标题') && el.offsetParent !== null);
                }""")
            except Exception:
                b = ''
                has_title_box = False
            # 上传完成信号：标题输入框出现 且 无"上传中"
            if has_title_box and '上传中' not in b:
                log.info(f"[抖音] 上传完成（等待 {i + 1} * 5s）")
                return True
        log.warning("[抖音] 等待上传完成超时，继续尝试填表")
        return False

    def _fill_title(self, page):
        title = clean_title(self.title)
        # 抖音标题框：textarea（placeholder 含"作品标题"）
        ok = page.evaluate("""(val) => {
            const els = [...document.querySelectorAll('textarea, input[type=text]')];
            let target = null;
            for (const el of els) {
                const ph = (el.getAttribute('placeholder') || '');
                if ((ph.includes('标题') || ph.includes('描述')) && el.offsetParent !== null) {
                    target = el; break;
                }
            }
            if (!target) return false;
            const proto = target.tagName === 'TEXTAREA' ? HTMLTextAreaElement.prototype : HTMLInputElement.prototype;
            const setter = Object.getOwnPropertyDescriptor(proto, 'value').set;
            setter.call(target, val);
            target.dispatchEvent(new Event('input', {bubbles: true}));
            target.dispatchEvent(new Event('change', {bubbles: true}));
            return true;
        }""", title)
        if not ok:
            raise RuntimeError('抖音标题输入框未找到')
        page.wait_for_timeout(800)
        log.info(f"[抖音] 标题: {title}")

    def _save_draft(self, page):
        """点存草稿（上传页左侧底部）"""
        clicked = False
        for sel in ['button:has-text("存草稿")', '.semi-button:has-text("存草稿")', 'text=存草稿']:
            try:
                loc = page.locator(sel).first
                if loc.count() > 0:
                    loc.click(timeout=8000)
                    clicked = True
                    break
            except Exception:
                continue
        if not clicked:
            log.warning("[抖音] 存草稿按钮未找到，任务停留在上传页")
            return
        # 验证：跳转/提示
        for i in range(8):
            page.wait_for_timeout(2000)
            try:
                u = page.url
            except Exception:
                u = ''
            if 'manage' in u or 'draft' in u:
                log.info("[抖音] 存草稿成功（跳转）")
                return
        log.info("[抖音] 存草稿点击完成，等待人工核对")

    def _auto_publish(self, page):
        """自动点击发布按钮（先滚动到底部，兼容多种按钮元素），返回是否发布成功"""
        # 滚动到页面底部
        page.evaluate("window.scrollTo(0, document.body.scrollHeight)")
        page.wait_for_timeout(2000)

        # 点击前截图留档
        try:
            page.screenshot(path=f'/opt/lenscabin-ai-publisher/profiles/douyin_before_publish_{self.task_id}.png')
            log.info("[抖音] 点击发布前截图已保存")
        except Exception:
            pass

        clicked = False
        # 先用 Playwright 选择器（精确匹配底部发布按钮，排除顶部导航）
        for sel in [
            'div.publish-container button:has-text("发布")',
            'div.bottom-bar button:has-text("发布")',
            'footer button:has-text("发布")',
            'div[class*="footer"] button:has-text("发布")',
            'div[class*="submit"] button:has-text("发布")',
        ]:
            try:
                loc = page.locator(sel).first
                if loc.count() > 0 and loc.is_visible():
                    loc.click(timeout=8000)
                    clicked = True
                    log.info(f"[抖音] 已点击发布按钮 (选择器: {sel})")
                    break
            except Exception:
                continue

        # 兜底：JS 查找页面底部的黑色发布按钮（排除单选按钮等）
        if not clicked:
            try:
                btn_info = page.evaluate("""() => {
                    const all = [...document.querySelectorAll('button, div, span, a, input')];
                    // 找所有文字为"发布"的元素
                    const btns = all.filter(el => {
                        const txt = (el.innerText || el.value || '').trim();
                        return txt === '发布' && el.offsetParent !== null && el.getBoundingClientRect().width > 0;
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
                    log.info(f"[抖音] JS兜底点击底部发布按钮 ({btn_info['tag']}: {btn_info['text']}, y={btn_info['y']})")
            except Exception as e:
                log.warning(f"[抖音] JS兜底点击失败: {str(e)[:80]}")

        # 点击后立即截图留档
        try:
            page.screenshot(path=f'/opt/lenscabin-ai-publisher/profiles/douyin_after_publish_{self.task_id}.png')
            log.info("[抖音] 点击发布后截图已保存")
        except Exception:
            pass

        if not clicked:
            log.warning("[抖音] 发布按钮未找到")
            # 截图留档
            try:
                page.screenshot(path='/opt/lenscabin-ai-publisher/profiles/douyin_no_publish_btn.png')
                log.info("[抖音] 已截图留档: douyin_no_publish_btn.png")
            except Exception:
                pass
            return False

        # 验证：跳转/提示（点击发布后视频还会继续上传，需要等5分钟）
        for i in range(100):  # 100次×3秒=5分钟
            page.wait_for_timeout(3000)
            try:
                u = page.url
                b = page.evaluate("document.body ? document.body.innerText : ''")
            except Exception:
                u = ''
                b = ''
            # 检测成功信号：必须跳转到manage页面 或 明确的成功提示
            if ('manage' in u or '发布成功' in b or '投递成功' in b or '已发布' in b) and 'upload' not in u:
                log.info(f"[抖音] 发布成功（等待 {i+1}*3s，URL: {u[:80]}）")
                # 截图留档
                try:
                    page.screenshot(path=f'/opt/lenscabin-ai-publisher/profiles/douyin_publish_success_{self.task_id}.png')
                    log.info("[抖音] 成功截图已保存")
                except Exception:
                    pass
                return True
            # 检测是否有确认对话框
            try:
                confirm_btn = page.evaluate("""() => {
                    const btns = [...document.querySelectorAll('button, div, span')];
                    const confirm = btns.find(b => {
                        const txt = (b.innerText || '').trim();
                        return (txt === '确认发布' || txt === '确定' || txt === '确认') && b.offsetParent !== null;
                    });
                    if (confirm) {
                        confirm.click();
                        return true;
                    }
                    return false;
                }""")
                if confirm_btn:
                    log.info("[抖音] 点击了确认发布对话框")
            except Exception:
                pass
            # 每30秒截图一次留档
            if i % 10 == 0:
                try:
                    page.screenshot(path=f'/opt/lenscabin-ai-publisher/profiles/douyin_publishing_{self.task_id}_{i}.png')
                    log.info(f"[抖音] 发布中截图已保存 ({i*3}秒)")
                except Exception:
                    pass

        log.warning("[抖音] 发布按钮已点击，但未检测到成功信号")
        # 截图留档
        try:
            page.screenshot(path=f'/opt/lenscabin-ai-publisher/profiles/douyin_publish_unknown_{self.task_id}.png')
            log.info("[抖音] 状态截图已保存")
        except Exception:
            pass
        return False

    # ---------- 阶段2：确认后发布 ----------
    def publish(self):
        try:
            page = self._launch()
            page.goto(MANAGE_URL, timeout=60000)
            page.wait_for_timeout(8000)

            if self._need_login(page):
                self._wait_for_scan(page)
                page.goto(MANAGE_URL, timeout=60000)
                page.wait_for_timeout(8000)

            # 切到草稿 tab
            self._open_draft_tab(page)

            # 定位草稿并进入发布页
            self._open_draft(page)

            # 点发布
            submitted = self._click_publish(page)
            if not submitted:
                raise RuntimeError('抖音发布按钮未找到（草稿发布页未加载或结构变化）')

            # 验证发布成功
            published = self._verify_published(page)
            if not published:
                try:
                    os.makedirs('/opt/lenscabin/uploads/ai/qr', exist_ok=True)
                    page.screenshot(path=f'/opt/lenscabin/uploads/ai/qr/douyin_fail_{self.task_id}.png')
                    log.info(f"[抖音] 发布未确认，截图留档 douyin_fail_{self.task_id}.png")
                except Exception:
                    pass
                raise RuntimeError('发布未确认成功（可能弹出必填提示，请人工检查）')
            update_status(self.task_id, 'PUBLISHED', '抖音已发布成功')
            log.info(f"[抖音] 任务 {self.task_id} 已发布")
        except Exception as e:
            log.exception(f"[抖音] publish 异常")
            update_status(self.task_id, 'FAILED', f'抖音发布失败: {str(e)[:200]}')
        finally:
            self._close()

    def _open_draft_tab(self, page):
        """内容管理页切换到'草稿'标签"""
        try:
            tab = page.locator('[role="tab"]:has-text("草稿"), div:has-text("草稿箱")').first
            if tab.count() > 0:
                tab.click(timeout=6000)
                page.wait_for_timeout(3000)
                log.info("[抖音] 已切到草稿标签")
        except Exception as e:
            log.warning(f"[抖音] 草稿标签切换失败: {str(e)[:80]}")

    def _open_draft(self, page):
        """定位草稿卡片（标题匹配），进入发布/编辑页"""
        title_part = clean_title(self.title)[:20]
        if title_part:
            try:
                card = page.locator('[class*="card"]:has-text("%s")' % title_part).first
                if card.count() > 0:
                    card.click(timeout=8000)
                    page.wait_for_timeout(6000)
                    log.info(f"[抖音] 按标题打开草稿: {title_part}")
                    return
            except Exception:
                pass
        # 兜底第一张草稿
        try:
            card = page.locator('[class*="card"]').first
            card.click(timeout=8000)
            page.wait_for_timeout(6000)
            log.info("[抖音] 兜底打开第一张草稿")
        except Exception as e:
            raise RuntimeError(f'抖音草稿定位失败: {str(e)[:100]}')

    def _click_publish(self, page):
        """草稿发布页点发布"""
        page.wait_for_timeout(2000)
        for sel in ['button:has-text("发布")', '[class*="publish"] button:has-text("发布")']:
            try:
                loc = page.locator(sel).first
                if loc.count() > 0:
                    loc.click(timeout=10000)
                    return True
            except Exception:
                continue
        # 兜底 JS 坐标
        try:
            btn = page.evaluate("""() => {
                const bs = [...document.querySelectorAll('button')];
                const b = bs.find(x => (x.innerText || '').trim() === '发布' && x.offsetParent !== null);
                if (!b) return null;
                const r = b.getBoundingClientRect();
                return {x: r.x + r.width / 2, y: r.y + r.height / 2};
            }""")
            if btn:
                page.mouse.click(btn['x'], btn['y'])
                return True
        except Exception:
            pass
        return False

    def _verify_published(self, page, timeout=40):
        """发布后验证成功信号"""
        for i in range(int(timeout / 2)):
            page.wait_for_timeout(2000)
            try:
                b = page.evaluate("document.body ? document.body.innerText.slice(0, 1200) : ''")
                u = page.url
            except Exception:
                b, u = '', ''
            if any(k in b for k in ['发布成功', '已发布', '发布完成', '作品已发布']):
                return True
            if 'manage' in u or 'success' in u.lower():
                return True
        return False


if __name__ == '__main__':
    # 独立自测：python3 douyin_account.py <task_id> [publish]
    import sys
    from db import get_task
    tid = int(sys.argv[1]) if len(sys.argv) > 1 else 0
    task = get_task(tid)
    if not task:
        print('task not found')
        sys.exit(1)
    agent = DouyinAccountAgent(task)
    if len(sys.argv) > 2 and sys.argv[2] == 'publish':
        agent.publish()
    else:
        agent.prepare()

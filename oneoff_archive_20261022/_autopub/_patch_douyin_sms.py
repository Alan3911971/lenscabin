# -*- coding: utf-8 -*-
"""给抖音 Agent 的「发布阶段」补上短信二次验证处理（幂等）。
背景 2026-10-12：账号已登录、视频已上传，点发布时抖音弹出「接收短信验证码」，
原代码只在 _wait_for_scan（扫码登录分支）处理，发布分支无逻辑 -> 全部 FAILED。
"""
import io, os, sys

P = '/opt/lenscabin-ai-publisher/agents/douyin_account.py'
s = io.open(P, encoding='utf-8').read()

if '_handle_sms_verify' in s:
    print('已存在 _handle_sms_verify，跳过（幂等）')
    sys.exit(0)

METHOD = '''
    def _handle_sms_verify(self, page, max_wait=240):
        """处理抖音「发布阶段」的短信二次验证（2026-10-12 新增）。

        抖音在点发布时会弹「接收短信验证码」（尾号可辨账号），必须输入短信码。
        返回 True 表示确实出现验证弹窗且已提交验证码；无弹窗时立即返回 False。
        """
        sms_file = '/tmp/scan_bind/sms_code_抖音.txt'
        os.makedirs('/tmp/scan_bind', exist_ok=True)
        try:
            if os.path.exists(sms_file):
                os.remove(sms_file)
        except Exception:
            pass
        sent = False
        filled = False
        appeared = False
        waited = 0
        while waited < max_wait:
            try:
                b = page.evaluate("document.body ? document.body.innerText.slice(0, 2000) : ''")
            except Exception:
                return filled
            if not b:
                return filled
            need = ('接收短信验证码' in b) or (
                '验证码' in b and ('本人操作' in b or '身份验证' in b or '安全验证' in b))
            if not need:
                # 没弹过窗 -> 快速返回；弹过又消失 -> 视为验证通过
                return True if appeared else filled
            appeared = True
            if not sent:
                try:
                    page.locator('text=接收短信验证码').first.click(timeout=5000)
                    sent = True
                    log.info('[抖音] 发布验证：已点「接收短信验证码」')
                    update_status(self.task_id, 'WAIT_SCAN',
                                  '抖音发布需短信二次验证：请在手机查收验证码，并在后台输入框提交')
                except Exception as e:
                    log.warning(f'[抖音] 点接收短信失败: {str(e)[:80]}')
            if sent and not filled and os.path.exists(sms_file):
                try:
                    code = open(sms_file, encoding='utf-8').read().strip()
                    if code:
                        log.info(f'[抖音] 发布验证收到验证码: {code}')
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
                        for sel in ['text=验证', 'text=确认', 'text=完成',
                                    'button:has-text("验证")', 'text=提交']:
                            try:
                                loc = page.locator(sel).first
                                if loc.count() > 0:
                                    loc.click(timeout=4000)
                                    break
                            except Exception:
                                continue
                        filled = True
                        try:
                            os.remove(sms_file)
                        except Exception:
                            pass
                        page.wait_for_timeout(2500)
                except Exception as e:
                    log.warning(f'[抖音] 发布验证码填入失败: {str(e)[:120]}')
            page.wait_for_timeout(3000)
            waited += 3
        return filled

'''

ANCHOR = '    # ---------- 阶段1：上传 + 填表 ----------'
if ANCHOR not in s:
    print('!! 未找到插入锚点')
    sys.exit(2)
if s.count(ANCHOR) != 1:
    print('!! 锚点数量异常: %d' % s.count(ANCHOR))
    sys.exit(2)
s = s.replace(ANCHOR, METHOD + ANCHOR)

OLD = """            # 自动发布
            success = self._auto_publish(page)"""
NEW = """            # 2026-10-12：发布阶段可能弹短信二次验证，先探测处理
            self._handle_sms_verify(page, max_wait=15)
            # 自动发布
            success = self._auto_publish(page)
            if not success:
                # 点发布后弹验证 -> 等用户提交短信码并填入，再点一次
                if self._handle_sms_verify(page, max_wait=240):
                    success = self._auto_publish(page)"""
if s.count(OLD) != 1:
    print('!! prepare 替换锚点数量异常: %d' % s.count(OLD))
    sys.exit(2)
s = s.replace(OLD, NEW)

io.open(P, 'w', encoding='utf-8').write(s)
print('补丁已应用: %s' % P)

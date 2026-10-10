# -*- coding: utf-8 -*-
"""scan_bind.py 补丁 6（2026-10-10）：短信验证码闭环 —— 让「填写验证码并登录」真的能用

背景（用户当天反馈）：抖音扫码绑定触发风控后，脚本点完「接收短信验证码」就干等一个
没人写入的 sms_code_文件，一直空转到 600s 超时，页面上也没有任何填码入口。

本次改造（三处，全部只做增量替换）：
1. 多账户隔离：验证码文件从 sms_code_<平台>.txt 改成 sms_code_<slot>.txt。
   原来按平台名命名，两个抖音账号同时绑定会互相串码（A 填的码被 B 用掉）。
2. 主动通知前端：点「接收短信验证码」成功后写 sms_req_<slot>（内容=页面上的手机号，
   如 188****8888）并把 state 置为 sms_required，后端 scan-status 读它，前端据此弹出填码窗口。
3. 可重发 / 可重填：
   - 前端点「重新发送」→ 后端写 sms_retry_<slot> → 脚本消费后重置并重点一次发送按钮；
   - 验证码填错时（提交 25s 后验证弹窗还在）自动清掉旧码、重写 sms_req，让用户再填一次。
   另外在等码期间自动延长超时，避免用户看手机找短信的时间被 600s 上限吃掉。
"""
import io
import os
import re
import shutil
import sys
import time

TARGET = '/opt/lenscabin-ai-publisher/scan_bind.py'


def read():
    with io.open(TARGET, 'r', encoding='utf-8') as f:
        return f.read()


def write(s):
    with io.open(TARGET, 'w', encoding='utf-8') as f:
        f.write(s)


def must(src, old, new, tag):
    if old not in src:
        print('FAIL 锚点未命中: %s' % tag)
        sys.exit(2)
    print('OK   %s' % tag)
    return src.replace(old, new, 1)


def replace_block(src, start_anchor, end_anchor, new_block, tag):
    """按起止锚点整体替换一段（比整段字符串匹配稳，缩进/空行差异不影响）"""
    i = src.find(start_anchor)
    if i < 0:
        print('FAIL 起始锚点未命中: %s' % tag)
        sys.exit(2)
    j = src.find(end_anchor, i)
    if j < 0:
        print('FAIL 结束锚点未命中: %s' % tag)
        sys.exit(2)
    j += len(end_anchor)
    print('OK   %s' % tag)
    return src[:i] + new_block + src[j:]


src = read()
orig = src

# ---------- 1) 验证码文件按 slot 隔离 + 清理旧标记 ----------
old1 = "        sms_file = os.path.join(MARK_DIR, 'sms_code_%s.txt' % platform)"
new1 = (
    "        # 2026-10-10：验证码文件必须按 slot 命名。原来按平台名命名，\n"
    "        # 同一平台绑第二个账号时，A 账号填的码会被 B 账号的脚本读走（多账户串码）。\n"
    "        sms_file = os.path.join(MARK_DIR, 'sms_code_%s.txt' % slot)\n"
    "        sms_req_mark = 'sms_req_%s' % slot\n"
    "        sms_retry_mark = 'sms_retry_%s' % slot\n"
    "        for _old in (sms_req_mark, sms_retry_mark):\n"
    "            try:\n"
    "                os.remove(os.path.join(MARK_DIR, _old))\n"
    "            except Exception:\n"
    "                pass"
)
src = must(src, old1, new1, '1-验证码文件按 slot 隔离')

# ---------- 2) douyin_verify 整体重写 ----------
START = "        def douyin_verify(page, sms_file, sms_sent, code_filled):"
END = "            return sms_sent, code_filled"
NEW_VERIFY = '''        def douyin_verify(page, sms_file, sms_sent, code_filled, sms_filled_at):
            """风控短信验证闭环。

            2026-10-10 重写（原来是个没人喂数据的死循环）：
            点「接收短信验证码」→ 写 sms_req_<slot> 告诉后端/前端该收码了 →
            读用户从后台填进来的验证码 → 填进页面 → 点确认 → 标记清空继续等登录。
            返回值增加 waiting_sms，供调用处延长超时（用户看手机、找短信要时间）。
            """
            import re  # scan_bind.py 顶部未导入 re，这里局部导入，避免动到模块头
            waiting_sms = False
            try:
                b = page.evaluate("document.body ? document.body.innerText.slice(0, 2500) : ''")
            except Exception:
                b = ''
            # 阶段0：用户在后台点了「重新发送验证码」
            if sms_sent and os.path.exists(os.path.join(MARK_DIR, sms_retry_mark)):
                try:
                    os.remove(os.path.join(MARK_DIR, sms_retry_mark))
                    sms_sent = False
                    log.info('sms resend requested, reset')
                except Exception:
                    pass
            # 阶段1：点「接收短信验证码」（文案/图标在不同版本抖音上不唯一，逐个试）
            _need = ('身份验证' in b or '安全验证' in b or '请完成验证' in b or '验证身份' in b)
            if not sms_sent and _need and ('验证码' in b or '短信' in b):
                for sel in ['text=接收短信验证码', 'text=获取验证码', 'text=发送验证码',
                            'text=接收验证码', 'button:has-text("短信验证码")',
                            'button:has-text("验证码")']:
                    try:
                        loc = page.locator(sel).first
                        if loc.count() > 0:
                            loc.click(timeout=5000)
                            sms_sent = True
                            log.info('sms sent via %s', sel)
                            break
                    except Exception as e:
                        log.warning('sms click fail[%s]: %s', sel, str(e)[:60])
                # 主 frame 点不到时，抖音常把风控弹窗放进 iframe，遍历一次 frames
                if not sms_sent:
                    for fr in page.frames:
                        try:
                            loc = fr.locator('text=接收短信验证码').first
                            if loc.count() > 0:
                                loc.click(timeout=4000)
                                sms_sent = True
                                log.info('sms sent via frame')
                                break
                        except Exception:
                            continue
                if sms_sent:
                    time.sleep(2)
                    # 把页面上显示的手机号抠出来给前端显示（抖音多为 188****8888）
                    try:
                        b2 = page.evaluate("document.body ? document.body.innerText.slice(0, 2500) : ''")
                    except Exception:
                        b2 = b
                    _m = re.search(r'1\\d{2}\\*{3,6}\\d{3,4}', b2) or re.search(r'1\\d{10}', b2)
                    mark(sms_req_mark, _m.group(0) if _m else '')
                    mark('state_%s' % slot, 'sms_required')
                    log.info('SMS_REQUIRED slot=%s phone=%s', slot, _m.group(0) if _m else '-')
                else:
                    log.warning('verify dialog detected but sms button not found')
            # 阶段2：读后台填进来的验证码，填进页面并点确认
            if sms_sent and not code_filled and os.path.exists(sms_file):
                try:
                    code = open(sms_file, encoding='utf-8').read().strip()
                    if code:
                        log.info('got sms code len=%d', len(code))
                        page.evaluate("""(val) => {
                            const ins = [...document.querySelectorAll('input')].filter(i => i.offsetParent !== null);
                            const t = ins.find(i => (i.getAttribute('placeholder')||'').includes('验证码')) || ins[0];
                            if (!t) return;
                            const s = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set;
                            s.call(t, val);
                            t.dispatchEvent(new Event('input', {bubbles: true}));
                            t.dispatchEvent(new Event('change', {bubbles: true}));
                        }""", code)
                        time.sleep(1)
                        for sel in ['text=确认', 'text=完成', 'button:has-text("验证")',
                                    'text=提交', 'text=登录', 'text=确定']:
                            try:
                                loc = page.locator(sel).first
                                if loc.count() > 0:
                                    loc.click(timeout=4000)
                                    log.info('sms confirm clicked via %s', sel)
                                    break
                            except Exception:
                                continue
                        code_filled = True
                        sms_filled_at = time.time()
                        try:
                            os.remove(sms_file)
                        except Exception:
                            pass
                        try:
                            os.remove(os.path.join(MARK_DIR, sms_req_mark))
                        except Exception:
                            pass
                        mark('state_%s' % slot, 'waiting_scan')
                        log.info('sms code submitted')
                except Exception as e:
                    log.warning('code fill err: %s', str(e)[:100])
            # 阶段3：验证码错了/过期了 —— 页面还挂着验证弹窗就让用户再填一次
            if code_filled and sms_filled_at and time.time() - sms_filled_at > 25:
                try:
                    b3 = page.evaluate("document.body ? document.body.innerText.slice(0, 2500) : ''")
                except Exception:
                    b3 = ''
                if ('身份验证' in b3 or '安全验证' in b3) and '验证码' in b3:
                    code_filled = False
                    sms_filled_at = 0.0
                    mark(sms_req_mark, 'RETRY')
                    mark('state_%s' % slot, 'sms_required')
                    log.info('sms verify still pending, ask user to input again')
            if sms_sent and not code_filled:
                waiting_sms = True
            return sms_sent, code_filled, sms_filled_at, waiting_sms
'''
src = replace_block(src, START, END, NEW_VERIFY, '2-douyin_verify 重写')

# ---------- 3) 调用处：接收新返回值 + 等码期间延长超时 ----------
old3 = "        sms_sent = False\n        code_filled = False\n"
new3 = "        sms_sent = False\n        code_filled = False\n        sms_filled_at = 0.0\n"
src = must(src, old3, new3, '3-新增 sms_filled_at 状态')

old4 = "            sms_sent, code_filled = douyin_verify(page, sms_file, sms_sent, code_filled)"
new4 = (
    "            sms_sent, code_filled, sms_filled_at, _wait = douyin_verify(\n"
    "                page, sms_file, sms_sent, code_filled, sms_filled_at)\n"
    "            # 等用户输入验证码的时间不算超时：用户要掏手机、看短信、回后台填，\n"
    "            # 不加这段会卡在 600s 上限上，码还没填就被判超时退出。\n"
    "            if _wait and deadline - time.time() < 300:\n"
    "                deadline = time.time() + 600\n"
    "                log.info('sms waiting: deadline extended +600s')"
)
src = must(src, old4, new4, '4-调用处适配 + 超时延长')

if src == orig:
    print('NO CHANGE')
    sys.exit(1)

bak = TARGET + '.bak-20261010-smscode'
shutil.copy2(TARGET, bak)
write(src)
print('BACKUP ->', bak)

# 语法自检
import py_compile
try:
    py_compile.compile(TARGET, doraise=True)
    print('SYNTAX OK')
except Exception as e:
    print('SYNTAX FAIL: %s' % e)
    shutil.copy2(bak, TARGET)
    print('ROLLBACK DONE')
    sys.exit(3)

print('PATCH6 APPLIED')

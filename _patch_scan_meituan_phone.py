# -*- coding: utf-8 -*-
"""LC-MEITUAN-PHONE-1010 服务端 scan_bind.py 改造：美团手机号登录模式。

美团创作者开放平台 https://czz.meituan.com/new/login 只有「手机号 + 短信验证码」登录，
没有二维码 —— 走扫码流程必然 no_qr。2026-10-10 实测该页无滑块 / 拼图 / 图形验证码风控，
可以全程自动化。

做法：在「已登录判定之后、抓二维码之前」插入一个**自包含**的美团分支，
自己走完 填号 → 勾协议 → 点发送验证码 → 等码 → 填码 → 点登录 → 判定，
成功后 notify_java 落库并 return，不进后面的抓码 / 轮询逻辑（那些都是为二维码设计的）。
对现有平台零影响。

契约（与抖音短信验证完全一致，前端无需区分）：
  读 /tmp/scan_bind/phone_<slot>.txt        （后端 scan-start 校验后写入）
  写 /tmp/scan_bind/sms_req_<slot>          （手机号掩码 → 后端置 state=sms_required → 前端弹填码框）
  读 /tmp/scan_bind/sms_code_<slot>.txt     （用户在后台填的验证码）
"""
import io

SRC = '_scan_bind_cur.py'
DST = '_scan_bind_meituan_phone.py'


def rd(p):
    return io.open(p, encoding='utf-8', newline='').read()


_raw = rd(SRC)
# 服务端脚本是 CRLF：统一成 LF 再改，写回时还原，避免整文件换行被改坏
_CRLF = _raw.count('\r\n') * 2 > _raw.count('\n')
s = _raw.replace('\r\n', '\n')
print('源文件 CRLF =', _CRLF)

# ---------------------------------------------------------------- 锚点
ANCHOR = ("        # 截图二维码（抖音有装饰 canvas 干扰，跳过元素截图直接裁剪；其他平台优先元素特写）\n"
          "        # 2026-10-10：抖音/微博已有专属 tab 处理，其余平台尝试通用「扫码登录」切换\n")
assert s.count(ANCHOR) == 1, '抓码锚点命中 %d 次' % s.count(ANCHOR)

BLOCK = '''        # ===== 美团：手机号登录模式（2026-10-10 新增）=====
        # 美团创作者开放平台登录页只有「手机号 + 短信验证码」，压根没有二维码，
        # 走扫码流程必然 no_qr。2026-10-10 实测无滑块风控，可全程自动化。
        # 这里自包含走完全流程后直接返回，不进后面的抓码 / 轮询逻辑。
        if platform == '\\u7f8e\\u56e2':
            _mt_ph_path = os.path.join(MARK_DIR, 'phone_%s.txt' % slot)
            _mt_sms_path = os.path.join(MARK_DIR, 'sms_code_%s.txt' % slot)
            _mt_phone = ''
            # ① 等后端把手机号写进来（前端弹窗要用户填，最多等 3 分钟）
            for _i in range(60):
                try:
                    if os.path.exists(_mt_ph_path):
                        _mt_phone = open(_mt_ph_path, encoding='utf-8').read().strip()
                except Exception:
                    _mt_phone = ''
                if len(_mt_phone) >= 11:
                    break
                time.sleep(3)
            if len(_mt_phone) < 11:
                mark('qrv_%s' % slot, 'no')
                mark('state_%s' % slot, 'phone_required')
                log.warning('meituan: 3 分钟内没拿到手机号（%s 不存在或为空）', _mt_ph_path)
                ctx.close()
                return 1
            mark('state_%s' % slot, 'phone_required')
            log.info('meituan phone mode start, phone=%s****%s', _mt_phone[:3], _mt_phone[7:])

            # ② 填手机号
            try:
                page.fill('input[placeholder*="\\u624b\\u673a\\u53f7" i]', _mt_phone, timeout=8000)
                log.info('meituan phone filled')
            except Exception as _e:
                log.warning('meituan phone fill fail: %s', str(_e)[:100])
                try:
                    page.evaluate("""(v) => {
                        const i = document.querySelector('input[type=tel]');
                        if (!i) return 'no-input';
                        const st = Object.getOwnPropertyDescriptor(
                            HTMLInputElement.prototype, 'value').set;
                        st.call(i, v);
                        i.dispatchEvent(new Event('input', {bubbles: true}));
                        return 'ok';
                    }""", _mt_phone)
                    log.info('meituan phone filled via dom')
                except Exception as _e2:
                    log.warning('meituan phone dom fill fail: %s', str(_e2)[:80])
            time.sleep(1)

            # ③ 勾选用户协议（不勾点发送会失败）
            try:
                _ck = page.evaluate("""() => {
                    const c = document.getElementById('inputChecked');
                    if (!c) return 'no-checkbox';
                    if (!c.checked) c.click();
                    return c.checked ? 'checked' : 'unchecked';
                }""")
                log.info('meituan agreement -> %s', _ck)
            except Exception as _e:
                log.warning('meituan agreement fail: %s', str(_e)[:80])
            time.sleep(1)

            # ④ 点「发送验证码」
            _mt_sent = False
            for _sel in ['#sendCodeBtnText', 'text=\\u53d1\\u9001\\u9a8c\\u8bc1\\u7801']:
                try:
                    _l = page.locator(_sel).first
                    if _l.count() > 0:
                        _l.click(timeout=5000)
                        _mt_sent = True
                        log.info('meituan send-code clicked via %s', _sel)
                        break
                except Exception as _e:
                    log.warning('meituan send-code fail[%s]: %s', _sel, str(_e)[:60])
            if not _mt_sent:
                mark('qrv_%s' % slot, 'no')
                mark('state_%s' % slot, 'error')
                log.warning('meituan: 没点到「发送验证码」按钮')
                ctx.close()
                return 1
            time.sleep(3)
            # 写 sms_req → 后端置 state=sms_required → 前端弹出填码框
            mark('sms_req_%s' % slot, _mt_phone[:3] + '****' + _mt_phone[7:])
            mark('state_%s' % slot, 'sms_required')
            log.info('meituan sms sent, waiting for code')

            # ⑤ 等用户在后台填的验证码，填进页面并点「登录 / 注册」（最多 3 轮，码错可重填）
            for _attempt in range(3):
                _mt_code = ''
                _mt_deadline = time.time() + 600
                while time.time() < _mt_deadline:
                    try:
                        if os.path.exists(_mt_sms_path):
                            _mt_code = open(_mt_sms_path, encoding='utf-8').read().strip()
                    except Exception:
                        _mt_code = ''
                    if _mt_code:
                        break
                    if read_mark('state_%s' % slot) == 'error':
                        break
                    time.sleep(2)
                if not _mt_code:
                    mark('state_%s' % slot, 'timeout')
                    log.warning('meituan: 等验证码超时')
                    ctx.close()
                    return 1

                # 填验证码
                try:
                    page.fill('input[placeholder*="\\u9a8c\\u8bc1\\u7801" i]', _mt_code, timeout=8000)
                    log.info('meituan sms code filled')
                except Exception as _e:
                    log.warning('meituan sms fill fail: %s', str(_e)[:100])
                    try:
                        page.evaluate("""(v) => {
                            const ins = [...document.querySelectorAll('input')]
                                        .filter(i => i.offsetParent !== null);
                            const t = ins.find(i => (i.getAttribute('placeholder') || '')
                                                     .includes('\\u9a8c\\u8bc1\\u7801')) || ins[0];
                            if (!t) return 'no-input';
                            const st = Object.getOwnPropertyDescriptor(
                                HTMLInputElement.prototype, 'value').set;
                            st.call(t, v);
                            t.dispatchEvent(new Event('input', {bubbles: true}));
                            return 'ok';
                        }""", _mt_code)
                        log.info('meituan sms code filled via dom')
                    except Exception as _e2:
                        log.warning('meituan sms dom fill fail: %s', str(_e2)[:80])
                time.sleep(1)

                # 点登录（美团按钮是 #iloginBtn，文案「登录 / 注册」）
                _mt_clicked = False
                for _sel in ['#iloginBtn', 'button:has-text("\\u767b\\u5f55")']:
                    try:
                        _l = page.locator(_sel).first
                        if _l.count() > 0:
                            _l.click(timeout=5000)
                            _mt_clicked = True
                            log.info('meituan login clicked via %s', _sel)
                            break
                    except Exception as _e:
                        log.warning('meituan login click fail[%s]: %s', _sel, str(_e)[:60])
                if not _mt_clicked:
                    log.warning('meituan: 没点到登录按钮')

                # 等跳转 / 登录态（最多 20 秒）
                _mt_ok = False
                for _i in range(10):
                    time.sleep(2)
                    try:
                        _u = (page.url or '').lower()
                        _b = page.evaluate(
                            "document.body ? document.body.innerText.slice(0,1500) : ''") or ''
                    except Exception:
                        _u, _b = '', ''
                    if ('\\u9a8c\\u8bc1\\u7801\\u9519\\u8bef' in _b or '\\u9a8c\\u8bc1\\u7801\\u6709\\u8bef' in _b
                            or '\\u9a8c\\u8bc1\\u7801\\u4e0d\\u6b63\\u786e' in _b
                            or '\\u8bf7\\u91cd\\u65b0\\u83b7\\u53d6' in _b
                            or '\\u624b\\u673a\\u53f7\\u8f93\\u5165\\u4e0d\\u6b63\\u786e' in _b):
                        log.warning('meituan login rejected by page: %s',
                                    _b.replace('\\n', ' | ')[:200])
                        break
                    if is_logged_in(page) or ('new/login' not in _u and _u):
                        _mt_ok = True
                        break
                if _mt_ok:
                    try:
                        ctx.storage_state(path=os.path.join(PROFILE_ROOT, slot + '.json'))
                    except Exception:
                        pass
                    mark('qrv_%s' % slot, 'no')
                    mark('state_%s' % slot, 'done')
                    mark('scanned_%s' % slot, '1')
                    try:
                        os.remove(_mt_sms_path)
                    except Exception:
                        pass
                    notify_java(platform, account_key)
                    print('PHONE_LOGIN_OK')
                    ctx.close()
                    return 0
                # 没成功：清掉旧码、让用户重填
                try:
                    os.remove(_mt_sms_path)
                except Exception:
                    pass
                mark('sms_req_%s' % slot, 'RETRY')
                mark('state_%s' % slot, 'sms_required')
                log.warning('meituan login attempt %d failed, ask user to input again', _attempt + 1)

            mark('state_%s' % slot, 'timeout')
            print('PHONE_LOGIN_TIMEOUT')
            ctx.close()
            return 1

'''

s = s.replace(ANCHOR, BLOCK + ANCHOR, 1)

if _CRLF:
    s = s.replace('\n', '\r\n')
io.open(DST, 'w', encoding='utf-8', newline='').write(s)

# ---------------------------------------------------------------- 校验
s2 = rd(DST).replace('\r\n', '\n')   # 校验统一按 LF 比对
checks = {
    '美团分支已插入': "if platform == '\\u7f8e\\u56e2':" in s2,
    '读 phone 文件': "'phone_%s.txt' % slot" in s2,
    '写 sms_req': "mark('sms_req_%s' % slot" in s2,
    '点登录按钮': "'#iloginBtn'" in s2,
    'PHONE_LOGIN_OK': 'PHONE_LOGIN_OK' in s2,
    '锚点仍存在': ANCHOR in s2,
}
print('--- 校验 ---')
for k, v in checks.items():
    print('  %-16s %s' % (k, 'OK' if v else 'FAIL'))
assert all(checks.values())
print('输出 ->', DST, '(%d 行)' % len(s2.splitlines()))

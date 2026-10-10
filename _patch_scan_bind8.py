#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""scan_bind.py 补丁 8（2026-10-10 13:15）——真实扫码暴露的两个缺陷

13:10 用户真实扫码（抖音 amv1xpspg699）证实 skip send 分支生效：
    SMS_REQUIRED(skip send, code input already on page) slot=抖音__amv1xpspg699 phone=11000002002
但同一次真实运行暴露两个缺陷：

缺陷 A：手机号抓错。日志里 phone=11000002002 —— 这不是手机号，是抖音页面上的别的数字。
  原因：兜底正则 `1\\d{10}` 太宽，第二位只要是数字就算（手机号第二位必须是 3-9）。
  后果：弹窗显示"验证码已发到 11000002002"，用户以为有问题、不敢填。
  修法：优先掩码格式 `1[3-9]\\d{2}\\*{3,6}\\d{3,4}`（如 188****8888）；
        纯数字兜底收紧为 `1[3-9]\\d{9}`；匹配不到就**不要瞎填**（返回空，前端显示通用提示）。

缺陷 B：「点此重新发送」失效。13:11:03 用户点了重发，日志是
    sms resend requested, reset → SMS_REQUIRED(skip send...)
  即 reset 后又被 skip send 分支抢先判定"页面已有输入框"→ 直接标记，**根本没去点按钮**，
  等于重发什么都没做。
  修法：resend 时置 force_send=True，本次**强制跳过 skip send 探测**，走原来的点击分支
        （点「接收短信验证码」/「获取验证码」等），真正触发抖音再发一条短信。

注：改文件不影响正在运行的进程（Python 已加载进内存），本次改动对**下一次扫码**生效。
"""
import io
import os
import shutil

P = '/opt/lenscabin-ai-publisher/scan_bind.py'
BAK = P + '.bak-20261010-1315-phone-resend'
shutil.copy2(P, BAK)
print('backup ->', BAK)

s = io.open(P, encoding='utf-8').read()
orig = s

# ---------- A1) skip send 分支里的手机号正则收紧 ----------
OLD_A = """                    _m = re.search(r'1\\d{2}\\*{3,6}\\d{3,4}', b2a) or re.search(r'1\\d{10}', b2a)
                    mark(sms_req_mark, _m.group(0) if _m else '')
                    mark('state_%s' % slot, 'sms_required')
                    sms_sent = True
                    log.info('SMS_REQUIRED(skip send, code input already on page) slot=%s phone=%s',
                             slot, _m.group(0) if _m else '-')"""
NEW_A = """                    _m = _pick_phone(b2a)
                    mark(sms_req_mark, _m or '')
                    mark('state_%s' % slot, 'sms_required')
                    sms_sent = True
                    log.info('SMS_REQUIRED(skip send, code input already on page) slot=%s phone=%s',
                             slot, _m or '-')"""
assert OLD_A in s, 'A1 锚点没找到'
s = s.replace(OLD_A, NEW_A, 1)
print('[A1] skip send 分支手机号提取已改用 _pick_phone')

# ---------- A2) 点击分支里的手机号正则收紧 ----------
OLD_A2 = """                    _m = re.search(r'1\\d{2}\\*{3,6}\\d{3,4}', b2) or re.search(r'1\\d{10}', b2)
                    mark(sms_req_mark, _m.group(0) if _m else '')"""
NEW_A2 = """                    _m = _pick_phone(b2)
                    mark(sms_req_mark, _m or '')"""
if OLD_A2 in s:
    s = s.replace(OLD_A2, NEW_A2, 1)
    print('[A2] 点击分支手机号提取已改用 _pick_phone')
else:
    print('[A2] 点击分支锚点未命中（可能已被上一处覆盖），跳过')

# ---------- A3) 插入 _pick_phone 辅助函数（放在 _CODE_INPUT_JS 定义之后）----------
OLD_A3 = """            # 探测页面上是否已经有「可见的验证码输入框」：有就说明短信已发/可直接填，
            # 不需要再点任何发送按钮（2026-10-10 用户明确：直接填写验证码即可）"""
NEW_A3 = """            def _pick_phone(text):
                \"\"\"从页面文本里挑手机号。2026-10-10 13:15：原来的 `1\\\\d{10}` 太宽，
                真实扫码时把抖音页面上的 '11000002002' 当成手机号显示在弹窗里，用户被误导。
                只认两种：掩码格式 188****8888，或合法号段 1[3-9]xxxxxxxxx；都没有就返回 None（前端显示通用提示）。\"\"\"
                import re as _re
                m = _re.search(r'1[3-9]\\\\d{2}\\\\*{3,6}\\\\d{3,4}', text or '')
                if m:
                    return m.group(0)
                m = _re.search(r'(?<![0-9])1[3-9]\\\\d{9}(?![0-9])', text or '')
                if m:
                    return m.group(0)
                return None

            # 探测页面上是否已经有「可见的验证码输入框」：有就说明短信已发/可直接填，
            # 不需要再点任何发送按钮（2026-10-10 用户明确：直接填写验证码即可）"""
assert OLD_A3 in s, 'A3 锚点没找到'
s = s.replace(OLD_A3, NEW_A3, 1)
print('[A3] _pick_phone 已插入')

# ---------- B1) resend 置 force_send ----------
OLD_B = """            # 阶段0：用户在后台点了「重新发送验证码」
            if sms_sent and os.path.exists(os.path.join(MARK_DIR, sms_retry_mark)):
                try:
                    os.remove(os.path.join(MARK_DIR, sms_retry_mark))
                    sms_sent = False
                    log.info('sms resend requested, reset')
                except Exception:
                    pass"""
NEW_B = """            # 阶段0：用户在后台点了「重新发送验证码」
            # 2026-10-10 13:15：resend 必须**强制走点击分支**。否则 reset 后
            # skip send 探测又会看到页面上的输入框、直接标记 sms_required，
            # 结果一条短信都没真发出去（真实日志已证实：reset 后紧跟 skip send）。
            force_send = False
            if sms_sent and os.path.exists(os.path.join(MARK_DIR, sms_retry_mark)):
                try:
                    os.remove(os.path.join(MARK_DIR, sms_retry_mark))
                    sms_sent = False
                    force_send = True
                    log.info('sms resend requested, reset + force_send')
                except Exception:
                    pass"""
assert OLD_B in s, 'B1 锚点没找到'
s = s.replace(OLD_B, NEW_B, 1)
print('[B1] resend 已置 force_send')

# ---------- B2) skip send 探测让位给 force_send ----------
OLD_B2 = """            if not sms_sent and _need:
                _has_input = False"""
NEW_B2 = """            if not sms_sent and _need and not force_send:
                _has_input = False"""
assert OLD_B2 in s, 'B2 锚点没找到'
s = s.replace(OLD_B2, NEW_B2, 1)
print('[B2] force_send 时跳过 skip send 探测')

# ---------- B3) 点击分支：force_send 时不必依赖文本里出现"验证码" ----------
OLD_B3 = """            if not sms_sent and _need and ('验证码' in b or '短信' in b):"""
NEW_B3 = """            if not sms_sent and _need and (force_send or ('验证码' in b or '短信' in b)):"""
assert OLD_B3 in s, 'B3 锚点没找到'
s = s.replace(OLD_B3, NEW_B3, 1)
print('[B3] 点击分支已支持 force_send')

io.open(P, 'w', encoding='utf-8').write(s)
print('written ->', P, os.path.getsize(P), 'bytes')

import py_compile
py_compile.compile(P, doraise=True)
print('SYNTAX OK')

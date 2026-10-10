#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""scan_bind.py 补丁 9（2026-10-10 13:21）——推翻补丁 7 的"跳过点击"判断

真实结论（用户 13:20 实测）：**验证码短信没有发出去**。
即：抖音风控弹窗上即使摆着验证码输入框，也**不代表短信已发**——必须点「接收短信验证码」才会发。

补丁 7 的判断（有输入框 → 不点按钮）在真实场景直接导致用户永远收不到短信、卡死在填码框。

新策略（默认点，只有页面明说"已发送"才跳过）：
  · 页面文本出现「已发送 / 已发至 / 已发往 / 短信已发 / 已下发」 → 认定短信已发出，不点，直接等填码
  · 否则（含 force_send）→ 走原来的点击分支，真去点「接收短信验证码」等按钮
  · 点击失败兜底：按钮找不到时也标记 sms_required，让用户有地方填码，不至于干等到超时无提示

UI 侧不受影响：前端依然是"填写短信验证码"的纯填码框（用户要的正是这个），
只是服务端脚本该点的按钮照点——**点按钮是抖音的要求，不代表 UI 要给用户看"发送"动作**。
"""
import io
import os
import shutil

P = '/opt/lenscabin-ai-publisher/scan_bind.py'
BAK = P + '.bak-20261010-1321-send-anyway'
shutil.copy2(P, BAK)
print('backup ->', BAK)

s = io.open(P, encoding='utf-8').read()

# ---------- 1) 替换 skip send 分支的判定条件 ----------
OLD = """            if not sms_sent and _need and not force_send:
                _has_input = False
                try:
                    _has_input = bool(page.evaluate(_CODE_INPUT_JS))
                except Exception:
                    _has_input = False
                if not _has_input:
                    for fr in page.frames:   # 抖音常把风控弹窗放进 iframe
                        try:
                            if fr.evaluate(_CODE_INPUT_JS):
                                _has_input = True
                                break
                        except Exception:
                            continue
                if _has_input:
                    try:
                        b2a = page.evaluate("document.body ? document.body.innerText.slice(0, 2500) : ''")
                    except Exception:
                        b2a = b
                    _m = _pick_phone(b2a)
                    mark(sms_req_mark, _m or '')
                    mark('state_%s' % slot, 'sms_required')
                    sms_sent = True
                    log.info('SMS_REQUIRED(skip send, code input already on page) slot=%s phone=%s',
                             slot, _m or '-')"""

NEW = """            if not sms_sent and _need and not force_send:
                # 2026-10-10 13:21 推翻补丁 7：有输入框 != 短信已发。
                # 用户实测「验证码短信没有发出去」——抖音必须点了发送按钮才发短信。
                # 只有页面**明确写了已发送**才跳过点击；其余一律走点击分支。
                import re as _re2
                _already = bool(_re2.search(r'(已发送|已发至|已发往|短信已发|已下发|验证码已发送)', b or ''))
                if _already:
                    try:
                        b2a = page.evaluate("document.body ? document.body.innerText.slice(0, 2500) : ''")
                    except Exception:
                        b2a = b
                    _m = _pick_phone(b2a)
                    mark(sms_req_mark, _m or '')
                    mark('state_%s' % slot, 'sms_required')
                    sms_sent = True
                    log.info('SMS_REQUIRED(skip send, page says already sent) slot=%s phone=%s',
                             slot, _m or '-')"""
assert OLD in s, 'skip send 分支锚点没找到'
s = s.replace(OLD, NEW, 1)
print('[1] skip send 判定改为「页面明说已发送」')

# ---------- 2) 点击失败兜底：也让用户有地方填码 ----------
OLD2 = """                else:
                    log.warning('verify dialog detected but sms button not found')"""
NEW2 = """                else:
                    log.warning('verify dialog detected but sms button not found')
                    # 兜底：按钮找不到时不至于让用户干等到超时且没有任何填码入口，
                    # 照常标记 sms_required（万一短信其实已发出，用户还能填）。
                    _m = _pick_phone(b)
                    mark(sms_req_mark, _m or '')
                    mark('state_%s' % slot, 'sms_required')
                    sms_sent = True
                    log.info('SMS_REQUIRED(fallback, send button not found) slot=%s phone=%s',
                             slot, _m or '-')"""
assert OLD2 in s, '点击失败兜底锚点没找到'
s = s.replace(OLD2, NEW2, 1)
print('[2] 点击失败兜底已加')

io.open(P, 'w', encoding='utf-8').write(s)
print('written ->', P, os.path.getsize(P), 'bytes')

import py_compile
py_compile.compile(P, doraise=True)
print('SYNTAX OK')

#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""scan_bind.py 补丁 7（2026-10-10 12:05）

用户反馈：「你这个怎么写的是发送短信去验证，直接填写验证码就可以了呀」

事实：抖音风控时短信**已经发到手机**，页面直接摆着一个验证码输入框，
      根本不需要再点「接收短信验证码」——点了反而可能重复发码、把页面点歪。

改法：阶段1 之前先探测页面上是否已有可见的验证码输入框。
      · 有输入框  → 直接标记 sms_required 等用户填码，**一步都不点**
      · 没输入框  → 才退回到原来的「逐个试按钮」逻辑（兼容少数需要先点才发码的版本）

同时把日志文案从 'sms sent via' 明确区分成 'skip send' 与 'clicked send'，
便于事后判断到底走的是哪条路。
"""
import io
import os
import shutil
import time

P = '/opt/lenscabin-ai-publisher/scan_bind.py'
BAK = P + '.bak-20261010-1205-nosend'
shutil.copy2(P, BAK)
print('backup ->', BAK)

s = io.open(P, encoding='utf-8').read()

# ---------- 1) 在 import re 之后插入输入框探测 JS ----------
OLD_IMPORT = """            import re  # scan_bind.py 顶部未导入 re，这里局部导入，避免动到模块头
            waiting_sms = False"""
NEW_IMPORT = """            import re  # scan_bind.py 顶部未导入 re，这里局部导入，避免动到模块头
            waiting_sms = False
            # 探测页面上是否已经有「可见的验证码输入框」：有就说明短信已发/可直接填，
            # 不需要再点任何发送按钮（2026-10-10 用户明确：直接填写验证码即可）
            _CODE_INPUT_JS = (
                "() => {"
                " const ins=[...document.querySelectorAll('input')].filter(i=>i.offsetParent!==null);"
                " return ins.some(i => ((i.getAttribute('placeholder')||'').indexOf('验证码') >= 0"
                "                     || (i.getAttribute('name')||'').indexOf('code') >= 0"
                "                     || i.maxLength === 6));"
                " }")"""
assert OLD_IMPORT in s, 'import re 锚点没找到'
s = s.replace(OLD_IMPORT, NEW_IMPORT, 1)
print('[1] 探测脚本已插入')

# ---------- 2) 阶段1 之前加「已有输入框就跳过发送」 ----------
OLD_P1 = """            # 阶段1：点「接收短信验证码」（文案/图标在不同版本抖音上不唯一，逐个试）
            _need = ('身份验证' in b or '安全验证' in b or '请完成验证' in b or '验证身份' in b)
            if not sms_sent and _need and ('验证码' in b or '短信' in b):"""
NEW_P1 = """            # 阶段1：点「接收短信验证码」（文案/图标在不同版本抖音上不唯一，逐个试）
            _need = ('身份验证' in b or '安全验证' in b or '请完成验证' in b or '验证身份' in b)
            # 2026-10-10 12:05：抖音风控时短信通常已经发到手机、页面直接摆着输入框，
            # 再点「接收短信验证码」是多余动作（可能重复发码 / 把页面点歪）。
            # 只有确认页面上没有输入框时才退回到点按钮。
            if not sms_sent and _need:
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
                    _m = re.search(r'1\\d{2}\\*{3,6}\\d{3,4}', b2a) or re.search(r'1\\d{10}', b2a)
                    mark(sms_req_mark, _m.group(0) if _m else '')
                    mark('state_%s' % slot, 'sms_required')
                    sms_sent = True
                    log.info('SMS_REQUIRED(skip send, code input already on page) slot=%s phone=%s',
                             slot, _m.group(0) if _m else '-')
            if not sms_sent and _need and ('验证码' in b or '短信' in b):"""
assert OLD_P1 in s, '阶段1 锚点没找到'
s = s.replace(OLD_P1, NEW_P1, 1)
print('[2] 跳过发送逻辑已插入')

# ---------- 3) 日志区分 ----------
s = s.replace("log.info('sms sent via %s', sel)",
              "log.info('sms clicked send via %s', sel)", 1)
s = s.replace("log.info('sms sent via frame')",
              "log.info('sms clicked send via frame')", 1)
print('[3] 日志文案已区分')

io.open(P, 'w', encoding='utf-8').write(s)
print('written ->', P, os.path.getsize(P), 'bytes')

# 语法自检
import py_compile
py_compile.compile(P, doraise=True)
print('SYNTAX OK')

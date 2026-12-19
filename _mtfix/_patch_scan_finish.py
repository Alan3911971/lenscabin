# -*- coding: utf-8 -*-
"""
补丁2：美团绑定的两个真问题
1) 用户在 noVNC 画面里【自己填码登录成功】后，脚本感知不到 —— 它一直在等
   sms_code_<slot>.txt，直到 600s 超时 ctx.close()，于是"登录上了但没绑定"。
   → 在进入流程时 + 等手机号期间，主动 is_logged_in() 检测，命中即走完成分支
     （保存 storage_state + 写 done/scanned + notify_java 落库）。
2) 软键盘浮层在页面跳转（SPA 路由 / 整页刷新）后消失 → 挂 page.on('load') 自动重装，
   并在每次 _kb_sync 前兜底重装。
"""
import io
import os
import py_compile
import shutil
import time

SRC = '/opt/lenscabin-ai-publisher/scan_bind.py'
s = io.open(SRC, encoding='utf-8').read()

if '_mt_finish' in s:
    print('ALREADY_PATCHED')
    raise SystemExit(0)

# ---------- 1) branch-start 之后：on('load') 重装 + 已登录直接完成 ----------
A1 = "            _mt_risk('branch-start')\n"
if s.count(A1) != 1:
    print('ANCHOR1=%d' % s.count(A1))
    raise SystemExit(1)

BLOCK = '''
            # 软键盘随页面跳转保持存在（SPA 路由 / 整页刷新会移除浮层）
            def _kb_rehook(_p):
                try:
                    _kb_install(_p)
                except Exception:
                    pass
            try:
                page.on('load', _kb_rehook)
            except Exception:
                pass

            def _mt_finish(_page):
                """收尾：保存登录态 + 标记 done + 通知 Java 落库（lc_platform_account）"""
                try:
                    _page.context.storage_state(
                        path=os.path.join(PROFILE_ROOT, slot + '.json'))
                except Exception as _e:
                    log.warning('meituan storage_state fail: %s', str(_e)[:80])
                mark('qrv_%s' % slot, 'no')
                mark('state_%s' % slot, 'done')
                mark('scanned_%s' % slot, '1')
                for _f in ('sms_code_%s.txt' % slot, 'kb_%s.txt' % slot,
                           'phone_%s.txt' % slot, 'type_%s.txt' % slot):
                    try:
                        os.remove(os.path.join(MARK_DIR, _f))
                    except Exception:
                        pass
                _ok = notify_java(platform, account_key)
                print('PHONE_LOGIN_OK notify=%s' % _ok)
                try:
                    _page.context.close()
                except Exception:
                    pass
                return 0

            # 已是登录态（用户手动登录过 / cookie 仍在）→ 直接完成，别干等验证码
            try:
                if is_logged_in(page):
                    log.info('meituan: already logged in -> finish binding')
                    return _mt_finish(page)
            except Exception as _e:
                log.warning('meituan login precheck fail: %s', str(_e)[:80])
'''
s = s.replace(A1, A1 + BLOCK)

# ---------- 2) 等手机号期间也检测（用户可能在此时手动登录） ----------
A2 = ("                if len(_mt_phone) >= 11:\n"
      "                    break\n"
      "                time.sleep(3)\n")
if s.count(A2) != 1:
    print('ANCHOR2=%d' % s.count(A2))
    raise SystemExit(1)
s = s.replace(A2, ("                if len(_mt_phone) >= 11:\n"
                   "                    break\n"
                   "                try:\n"
                   "                    if is_logged_in(page):\n"
                   "                        log.info('meituan: logged in while waiting phone -> finish')\n"
                   "                        return _mt_finish(page)\n"
                   "                except Exception:\n"
                   "                    pass\n"
                   "                time.sleep(3)\n"))

# ---------- 3) _kb_sync 前兜底重装浮层 ----------
A3 = ("            def _kb_sync(_page, _slot):\n"
      '                """读 kb_<slot>.txt 渲染词条；读 type_<slot>.txt 立刻注入光标处"""\n')
if s.count(A3) == 1:
    s = s.replace(A3, A3 + "                _kb_install(_page)\n")

BAK = SRC + '.bak-finish-' + time.strftime('%Y%m%d-%H%M%S')
shutil.copy2(SRC, BAK)
io.open(SRC, 'w', encoding='utf-8').write(s)
py_compile.compile(SRC, doraise=True)
print('PATCHED')
print('backup =', BAK)
print('size %d -> %d' % (os.path.getsize(BAK), os.path.getsize(SRC)))
print('py_compile OK')

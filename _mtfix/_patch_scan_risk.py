# -*- coding: utf-8 -*-
"""LC-MEITUAN-BIND-1011 补丁2：美团风控页「身份核实」的中文注入

背景：远程 Linux 没有任何中文输入法（ibus/fcitx/uim 全无），noVNC 只转发原始按键，
用户在远程窗口里根本打不出中文。而美团风控页「身份核实」要求填中文实名。
正解：不走键盘 —— 从文件读文本，用 DOM value setter 直接写进输入框（可写任意 Unicode）。

用法：把要填的中文写进 /tmp/scan_bind/risk_name_<slot>.txt，
脚本检测到页面出现「身份核实 / 实名」时自动填入并点「确定」。
文件不删除（幂等）：页面没出现风控页时什么都不做。
"""
import io, os, sys, time, shutil, py_compile

P = '/opt/lenscabin-ai-publisher/scan_bind.py'

ANCHOR = (
    "        if platform == '\\u7f8e\\u56e2':\n"
    "            _mt_ph_path = os.path.join(MARK_DIR, 'phone_%s.txt' % slot)\n"
)

FUNC = (
    "        if platform == '\\u7f8e\\u56e2':\n"
    "            # 2026-10-11 补丁2：风控页「身份核实」要填中文实名，但远程桌面没有中文输入法、\n"
    "            # noVNC 只转发原始按键，用户打不出中文。这里从 risk_name_<slot>.txt 读文本，\n"
    "            # 用 DOM value setter 直接注入（可写任意 Unicode），完全绕开 X 键盘。\n"
    "            # 页面没出现风控页时什么都不做；文件不删除，保证幂等、可重复触发。\n"
    "            def _mt_risk(_tag):\n"
    "                _p = os.path.join(MARK_DIR, 'risk_name_%s.txt' % slot)\n"
    "                if not os.path.exists(_p):\n"
    "                    return False\n"
    "                try:\n"
    "                    _v = open(_p, encoding='utf-8').read().strip()\n"
    "                except Exception:\n"
    "                    return False\n"
    "                if not _v:\n"
    "                    return False\n"
    "                try:\n"
    "                    _b = page.evaluate(\n"
    "                        \"document.body ? document.body.innerText.slice(0,900) : ''\") or ''\n"
    "                except Exception:\n"
    "                    return False\n"
    "                if ('\\u8eab\\u4efd\\u6838\\u5b9e' not in _b) and ('\\u5b9e\\u540d' not in _b):\n"
    "                    return False\n"
    "                log.info('meituan risk-verify page @%s, injecting name len=%d', _tag, len(_v))\n"
    "                try:\n"
    "                    _r = page.evaluate(\"\"\"(v) => {\n"
    "                        const ins = [...document.querySelectorAll('input')]\n"
    "                            .filter(i => i.offsetParent !== null && !i.disabled && i.type !== 'checkbox');\n"
    "                        const t = ins[0];\n"
    "                        if (!t) return 'no-input';\n"
    "                        t.focus();\n"
    "                        const st = Object.getOwnPropertyDescriptor(\n"
    "                            HTMLInputElement.prototype, 'value').set;\n"
    "                        st.call(t, v);\n"
    "                        t.dispatchEvent(new Event('input', {bubbles: true}));\n"
    "                        t.dispatchEvent(new Event('change', {bubbles: true}));\n"
    "                        return 'ok:' + t.value;\n"
    "                    }\"\"\", _v)\n"
    "                    log.info('meituan risk name injected -> %s', str(_r)[:60])\n"
    "                except Exception as _e:\n"
    "                    log.warning('meituan risk inject fail: %s', str(_e)[:100])\n"
    "                time.sleep(1)\n"
    "                for _s in ['button:has-text(\"\\u786e\\u5b9a\")',\n"
    "                           'button:has-text(\"\\u63d0\\u4ea4\")',\n"
    "                           'a:has-text(\"\\u786e\\u5b9a\")']:\n"
    "                    try:\n"
    "                        _l = page.locator(_s).first\n"
    "                        if _l.count() > 0:\n"
    "                            _l.click(timeout=5000)\n"
    "                            log.info('meituan risk confirm clicked via %s', _s)\n"
    "                            break\n"
    "                    except Exception:\n"
    "                        pass\n"
    "                time.sleep(2)\n"
    "                return True\n"
    "            _mt_risk('branch-start')\n"
    "            _mt_ph_path = os.path.join(MARK_DIR, 'phone_%s.txt' % slot)\n"
)

# 第二次触发点：拿到手机号、准备填号之前（风控页可能在填号后才弹）
ANCHOR2 = (
    "            mark('state_%s' % slot, 'phone_required')\n"
    "            log.info('meituan phone mode start, phone=%s****%s', _mt_phone[:3], _mt_phone[7:])\n"
)
CALL2 = (
    "            mark('state_%s' % slot, 'phone_required')\n"
    "            log.info('meituan phone mode start, phone=%s****%s', _mt_phone[:3], _mt_phone[7:])\n"
    "            _mt_risk('pre-phone')\n"
)

# 第三次触发点：点完登录之后（登录后仍可能再要一次核实）
ANCHOR3 = (
    "                if not _mt_clicked:\n"
    "                    log.warning('meituan: \u6ca1\u70b9\u5230\u767b\u5f55\u6309\u94ae')\n"
)
CALL3 = (
    "                if not _mt_clicked:\n"
    "                    log.warning('meituan: \u6ca1\u70b9\u5230\u767b\u5f55\u6309\u94ae')\n"
    "                _mt_risk('post-login')\n"
)

src = io.open(P, encoding='utf-8').read()

if '_mt_risk' in src:
    print('ALREADY_PATCHED 已打过风险注入补丁')
    sys.exit(0)

for name, a in (('ANCHOR', ANCHOR), ('ANCHOR2', ANCHOR2), ('ANCHOR3', ANCHOR3)):
    if src.count(a) != 1:
        print('%s_FAIL 命中 %d 次（应为 1），中止' % (name, src.count(a)))
        sys.exit(2)

bak = P + '.bak-risk-%s' % time.strftime('%Y%m%d-%H%M%S')
shutil.copy2(P, bak)
print('备份 -> %s' % bak)

dst = src.replace(ANCHOR, FUNC, 1)
dst = dst.replace(ANCHOR2, CALL2, 1)
dst = dst.replace(ANCHOR3, CALL3, 1)
io.open(P, 'w', encoding='utf-8', newline='').write(dst)

try:
    py_compile.compile(P, cfile='/tmp/_scan_risk.pyc', doraise=True)
    print('PY_COMPILE_OK')
except Exception as e:
    print('PY_COMPILE_FAIL %s' % e)
    shutil.copy2(bak, P)
    print('已回滚')
    sys.exit(3)

after = io.open(P, encoding='utf-8').read()
print('len %d -> %d' % (len(src), len(after)))
print('_mt_risk 出现 %d 次' % after.count('_mt_risk'))
print('risk_name 出现 %d 次' % after.count('risk_name'))
print('PATCH_OK')

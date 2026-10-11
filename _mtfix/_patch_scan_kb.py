# -*- coding: utf-8 -*-
"""
给 scan_bind.py 注入「页面内中文软键盘」：
  远程 Linux 没有任何中文输入法（ibus/fcitx/uim 全无），noVNC 只转发原始按键，
  所以中文永远打不进去。绕开 X 键盘，直接在被控页面里注入一个浮层软键盘，
  点击词条 -> document.execCommand('insertText') 写进当前聚焦输入框，
  可写任意 Unicode（中文/日文/emoji 都行），并派发 input/change 事件兼容 React 受控组件。

数据来源（脚本侧轮询，MARK_DIR=/tmp/scan_bind）：
  kb_<slot>.txt    每行一个短语 -> 渲染成软键盘上的可点词条
  type_<slot>.txt  单行文本 -> 读到立刻注入当前光标处，然后删除文件
"""
import io
import os
import py_compile
import shutil
import time

SRC = '/opt/lenscabin-ai-publisher/scan_bind.py'
s = io.open(SRC, encoding='utf-8').read()

if '__lc_kb' in s:
    print('ALREADY_PATCHED')
    raise SystemExit(0)

HELPER = '''
            # ---- 页面内中文软键盘（2026-10-11 加）：远程无输入法，绕开 X 键盘直接注入 ----
            def _kb_install(_page):
                try:
                    return _page.evaluate("""() => {
                        if (document.getElementById('__lc_kb')) return 'exists';
                        const box = document.createElement('div');
                        box.id = '__lc_kb';
                        box.style.cssText = 'position:fixed;top:12px;right:12px;' +
                            'z-index:2147483647;width:236px;background:rgba(24,26,32,.95);' +
                            'color:#fff;border:1px solid #4a4f5c;border-radius:10px;' +
                            'font:13px/1.6 -apple-system,"Microsoft YaHei",sans-serif;' +
                            'box-shadow:0 6px 24px rgba(0,0,0,.5);padding:10px;user-select:none';
                        box.innerHTML =
                          '<div style="display:flex;justify-content:space-between;' +
                          'align-items:center;margin-bottom:8px">' +
                          '<b>\\u4e2d\\u6587\\u8f93\\u5165\\u9762\\u677f</b>' +
                          '<span id="__lc_kb_tog" style="cursor:pointer;color:#8ab4ff">' +
                          '\\u6536\\u8d77</span></div>' +
                          '<div id="__lc_kb_body">' +
                          '<div id="__lc_kb_list" style="max-height:240px;overflow:auto"></div>' +
                          '<div id="__lc_kb_tip" style="margin-top:6px;color:#9aa;font-size:12px">' +
                          '\\u5148\\u70b9\\u9875\\u9762\\u8f93\\u5165\\u6846\\uff0c\\u518d\\u70b9\\u4e0a\\u9762\\u7684\\u8bcd' +
                          '</div></div>';
                        document.body.appendChild(box);
                        document.getElementById('__lc_kb_tog').onclick = () => {
                            const b = document.getElementById('__lc_kb_body');
                            const t = document.getElementById('__lc_kb_tog');
                            const hid = b.style.display === 'none';
                            b.style.display = hid ? '' : 'none';
                            t.textContent = hid ? '\\u6536\\u8d77' : '\\u5c55\\u5f00';
                        };
                        window.__lcKbInsert = (text) => {
                            let el = document.activeElement;
                            if (!el || (el.tagName !== 'INPUT' && el.tagName !== 'TEXTAREA')) {
                                el = document.querySelector(
                                    'input[placeholder*="\\u59d3\\u540d"], input[placeholder*="\\u5b9e\\u540d"],' +
                                    'input[type=text]');
                                if (el) el.focus();
                            }
                            if (!el) return 'no-focus';
                            el.focus();
                            try { document.execCommand('insertText', false, text); } catch (e) {}
                            el.dispatchEvent(new Event('input', {bubbles: true}));
                            el.dispatchEvent(new Event('change', {bubbles: true}));
                            return 'ok';
                        };
                        return 'installed';
                    }""")
                except Exception as _e:
                    log.warning('kb install fail: %s', str(_e)[:80])
                    return 'fail'

            def _kb_sync(_page, _slot):
                """读 kb_<slot>.txt 渲染词条；读 type_<slot>.txt 立刻注入光标处"""
                try:
                    _kb = os.path.join(MARK_DIR, 'kb_%s.txt' % _slot)
                    if os.path.exists(_kb):
                        _lines = [l.strip() for l in
                                  io.open(_kb, encoding='utf-8').read().splitlines() if l.strip()]
                        if _lines:
                            _page.evaluate("""(lines) => {
                                const box = document.getElementById('__lc_kb_list');
                                if (!box) return 'no-box';
                                const sig = lines.join('\\u0001');
                                if (box.dataset.sig === sig) return 'same';
                                box.dataset.sig = sig;
                                box.innerHTML = '';
                                lines.forEach(t => {
                                    const b = document.createElement('div');
                                    b.textContent = t;
                                    b.style.cssText = 'cursor:pointer;padding:6px 8px;' +
                                      'margin-bottom:6px;background:#2f3440;border-radius:6px;' +
                                      'border:1px solid #4a4f5c;word-break:break-all';
                                    b.onclick = () => {
                                        const r = window.__lcKbInsert(t);
                                        const tip = document.getElementById('__lc_kb_tip');
                                        if (tip) tip.textContent =
                                            '\\u5df2\\u5199\\u5165\\uff1a' + t + ' [' + r + ']';
                                    };
                                    box.appendChild(b);
                                });
                                return 'ok:' + lines.length;
                            }""", _lines)
                except Exception as _e:
                    log.warning('kb sync fail: %s', str(_e)[:80])
                try:
                    _tp = os.path.join(MARK_DIR, 'type_%s.txt' % _slot)
                    if os.path.exists(_tp):
                        _txt = io.open(_tp, encoding='utf-8').read().strip()
                        if _txt:
                            _r = _page.evaluate("(t) => window.__lcKbInsert(t)", _txt)
                            log.info('kb auto-type: %s -> %s', _txt[:20], _r)
                        os.remove(_tp)
                except Exception as _e:
                    log.warning('kb type fail: %s', str(_e)[:80])
'''

# ---------- 插入点 1：helper 定义 + 首次安装（pre-phone 之后） ----------
A1 = "            _mt_risk('pre-phone')\n"
if s.count(A1) != 1:
    print('ANCHOR1_COUNT=%d' % s.count(A1))
    raise SystemExit(1)
s = s.replace(A1, A1 + HELPER + "\n            _kb_install(page)\n")

# ---------- 插入点 2：等验证码循环里持续同步 ----------
A2 = ("                    if read_mark('state_%s' % slot) == 'error':\n"
      "                        break\n"
      "                    time.sleep(2)\n")
if s.count(A2) != 1:
    print('ANCHOR2_COUNT=%d' % s.count(A2))
    raise SystemExit(1)
s = s.replace(A2, ("                    if read_mark('state_%s' % slot) == 'error':\n"
                   "                        break\n"
                   "                    _kb_sync(page, slot)\n"
                   "                    time.sleep(2)\n"))

# ---------- 插入点 3：登录后（风控页）也同步一次 ----------
A3 = "                _mt_risk('post-login')\n"
if s.count(A3) == 1:
    s = s.replace(A3, A3 + "                _kb_install(page)\n                _kb_sync(page, slot)\n")

# ---------- MARK_DIR 兜底：确保 io 已 import ----------
if '\nimport io\n' not in s and 'import io' not in s:
    s = s.replace('\nimport os\n', '\nimport io\nimport os\n', 1)

BAK = SRC + '.bak-kb-' + time.strftime('%Y%m%d-%H%M%S')
shutil.copy2(SRC, BAK)
io.open(SRC, 'w', encoding='utf-8').write(s)
py_compile.compile(SRC, doraise=True)
print('PATCHED')
print('backup =', BAK)
print('size %d -> %d' % (os.path.getsize(BAK), os.path.getsize(SRC)))
print('py_compile OK')

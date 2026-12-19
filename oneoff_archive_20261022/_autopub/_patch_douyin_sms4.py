# -*- coding: utf-8 -*-
"""补丁4：验证弹窗操作全部改为「遍历所有 frame + JS 文本兜底」（幂等）。2026-10-12

踩坑：抖音的「接收短信验证码」弹窗很可能在子 frame 里，
page.evaluate('document.body.innerText') 抓不到、page.locator('text=...') 也定位不到
-> 补丁1/3 的点按钮与填码全部落空。
"""
import io, sys

P = '/opt/lenscabin-ai-publisher/agents/douyin_account.py'
s = io.open(P, encoding='utf-8').read()

if 'def _all_frames_text(' in s:
    print('已存在 frame 辅助函数，跳过（幂等）')
    sys.exit(0)

NEWFUNCS = '''def _frames(page):
    """所有 frame（含主 frame）。验证弹窗可能在跨域 iframe 里，必须逐个找。"""
    try:
        return list(page.frames)
    except Exception:
        return [page]


def _all_frames_text(page):
    """汇总所有 frame 的可见文本（2026-10-12）。"""
    out = []
    for fr in _frames(page):
        try:
            t = fr.evaluate("document.body ? document.body.innerText.slice(0, 3000) : ''")
            if t:
                out.append(t)
        except Exception:
            continue
    return '\\n'.join(out)


def _fill_code_in_page(page, code):
    """把验证码写进任意 frame 里的验证码输入框。"""
    for fr in _frames(page):
        try:
            ok = fr.evaluate("""(val) => {
                const ins = [...document.querySelectorAll('input')].filter(i => i.offsetParent !== null);
                const t = ins.find(i => (i.getAttribute('placeholder')||'').includes('验证码')) || ins[0];
                if (!t) return false;
                const s = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set;
                s.call(t, val);
                t.dispatchEvent(new Event('input', {bubbles: true}));
                t.dispatchEvent(new Event('change', {bubbles: true}));
                return true;
            }""", code)
            if ok:
                return True
        except Exception:
            continue
    return False


def _click_any(page, selectors):
    """在任意 frame 里点击第一个匹配到的元素。"""
    for fr in _frames(page):
        for sel in selectors:
            try:
                loc = fr.locator(sel).first
                if loc.count() > 0:
                    loc.click(timeout=4000)
                    return sel
            except Exception:
                continue
    return None


def _click_sms_button(page):
    """点击验证弹窗里的「获取验证码」（2026-10-12）。

    踩坑1：弹窗标题「接收短信验证码」是纯文本、不可点（原代码点它必然失败）。
    踩坑2：弹窗可能在子 frame 里，必须遍历所有 frame，再加 JS 文本兜底。
    """
    selectors = [
        'text=获取验证码',
        'button:has-text("获取验证码")',
        'text=重新获取',
        'text=接收短信验证码',
    ]
    for fr in _frames(page):
        for sel in selectors:
            try:
                loc = fr.locator(sel).first
                if loc.count() > 0:
                    loc.click(timeout=4000)
                    return sel
            except Exception:
                continue
    js = """() => {
        const cand = ['获取验证码', '重新获取'];
        const all = [...document.querySelectorAll('*')];
        for (const want of cand) {
            const el = all.find(e => e.children.length === 0 && (e.textContent || '').trim() === want);
            if (el) { el.click(); return want; }
        }
        return null;
    }"""
    for fr in _frames(page):
        try:
            r = fr.evaluate(js)
            if r:
                return 'js:' + r
        except Exception:
            continue
    return None


'''

start = s.index('def _click_sms_button(page):')
end = s.index('def _sms_file():')
s = s[:start] + NEWFUNCS + s[end:]

# ---- 检测弹窗文本：改为汇总所有 frame ----
OLD = """                b = page.evaluate("document.body ? document.body.innerText.slice(0, 2000) : ''")"""
NEW = """                b = _all_frames_text(page)"""
if s.count(OLD) != 1:
    print('!! 检测文本锚点 %d' % s.count(OLD)); sys.exit(2)
s = s.replace(OLD, NEW)

# ---- 填入验证码：两处 evaluate 块 -> _fill_code_in_page ----
BLOCK = '''page.evaluate("""(val) => {
                            const ins = [...document.querySelectorAll('input')].filter(i => i.offsetParent !== null);
                            const t = ins.find(i => (i.getAttribute('placeholder')||'').includes('验证码')) || ins[0];
                            if (!t) return;
                            const s = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set;
                            s.call(t, val);
                            t.dispatchEvent(new Event('input', {bubbles: true}));
                            t.dispatchEvent(new Event('change', {bubbles: true}));
                        }""", code)'''
n = s.count(BLOCK)
if n < 1:
    print('!! 填入块未找到'); sys.exit(2)
s = s.replace(BLOCK, '_fill_code_in_page(page, code)')
print('填入块替换 %d 处' % n)

# ---- 点「验证」按钮：两处循环 -> _click_any ----
LOOP_A = """                        for sel in ['text=确认', 'text=完成', 'button:has-text("验证")', 'text=提交']:
                            try:
                                loc = page.locator(sel).first
                                if loc.count() > 0:
                                    loc.click(timeout=4000)
                                    break
                            except Exception:
                                continue"""
if s.count(LOOP_A) == 1:
    s = s.replace(LOOP_A, "                        _click_any(page, ['text=验证', 'text=确认', 'text=完成', 'button:has-text(\"验证\")', 'text=提交'])")
    print('验证按钮循环 A 已替换')

LOOP_B = """                        for sel in ['text=验证', 'text=确认', 'text=完成',
                                    'button:has-text("验证")', 'text=提交']:
                            try:
                                loc = page.locator(sel).first
                                if loc.count() > 0:
                                    loc.click(timeout=4000)
                                    break
                            except Exception:
                                continue"""
if s.count(LOOP_B) == 1:
    s = s.replace(LOOP_B, "                        _click_any(page, ['text=验证', 'text=确认', 'text=完成', 'button:has-text(\"验证\")', 'text=提交'])")
    print('验证按钮循环 B 已替换')

io.open(P, 'w', encoding='utf-8').write(s)
print('补丁4 已应用')

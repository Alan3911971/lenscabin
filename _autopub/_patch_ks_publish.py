# -*- coding: utf-8 -*-
"""快手主号修复（幂等）2026-10-12：
① 上传前关掉「还有上次未发布的视频，是否继续编辑？」弹窗；
② 发布按钮实测是 div.publish-button（文本「发布作品」），原代码只找 button 标签 -> 找不到；
③ JS 兜底同步支持「发布作品」；
④ 点完后如有「确定」确认框则点掉。
"""
import io, sys

P = '/opt/lenscabin-ai-publisher/agents/kuaishou_account.py'
s = io.open(P, encoding='utf-8').read()

# ---- A. 关续编弹窗 ----
OLD_A = """        page.goto(UPLOAD_URL, wait_until='networkidle', timeout=60000)
        time.sleep(5)

        # 上传视频"""
NEW_A = """        page.goto(UPLOAD_URL, wait_until='networkidle', timeout=60000)
        time.sleep(5)

        # 2026-10-12：主号常见「还有上次未发布的视频，是否继续编辑？」弹窗，
        # 不关掉会一直挡着后续操作 -> 点「放弃」。
        for _sel in ['button:has-text("放弃")', 'text=放弃']:
            try:
                _loc = page.locator(_sel).first
                if _loc.count() > 0 and _loc.is_visible():
                    _loc.click(timeout=4000)
                    log.info('[快手] 已关闭「继续编辑」弹窗')
                    time.sleep(2)
                    break
            except Exception:
                continue

        # 上传视频"""
if '已关闭「继续编辑」弹窗' in s:
    print('A: 已存在，跳过')
elif s.count(OLD_A) == 1:
    s = s.replace(OLD_A, NEW_A)
    print('A: 已加「继续编辑」弹窗处理')
else:
    print('!! A 锚点 %d' % s.count(OLD_A)); sys.exit(2)

# ---- B. 发布按钮选择器 ----
OLD_B = """        for sel in [
            'button:has-text("发布"):not(:has-text("视频")):not(:has-text("图文"))',
            'button.publish-btn:has-text("发布")',
            'div.publish-btn:has-text("发布")',
        ]:"""
NEW_B = """        for sel in [
            # 2026-10-12 实测：快手发布按钮已改为 div.publish-button（文本「发布作品」）
            'div.publish-button',
            'div[class*="publish-button"]',
            'text=发布作品',
            'button:has-text("发布"):not(:has-text("视频")):not(:has-text("图文"))',
            'button.publish-btn:has-text("发布")',
            'div.publish-btn:has-text("发布")',
        ]:"""
if 'div.publish-button' in s:
    print('B: 已存在，跳过')
elif s.count(OLD_B) == 1:
    s = s.replace(OLD_B, NEW_B)
    print('B: 已扩展发布按钮选择器')
else:
    print('!! B 锚点 %d' % s.count(OLD_B)); sys.exit(2)

# ---- C. JS 兜底支持「发布作品」----
OLD_C = "                        return txt === '发布' && el.offsetParent !== null && el.getBoundingClientRect().width > 0;"
NEW_C = "                        return (txt === '发布' || txt === '发布作品') && el.offsetParent !== null && el.getBoundingClientRect().width > 0;"
if "txt === '发布作品'" in s:
    print('C: 已存在，跳过')
elif s.count(OLD_C) == 1:
    s = s.replace(OLD_C, NEW_C)
    print('C: JS 兜底已支持「发布作品」')
else:
    print('!! C 锚点 %d' % s.count(OLD_C))

# ---- D. 点完后处理确认框 ----
OLD_D = """        if not clicked:
            raise RuntimeError("未找到发布按钮")"""
NEW_D = """        if not clicked:
            raise RuntimeError("未找到发布按钮")

        # 点「发布作品」后可能弹二次确认框（2026-10-12）
        time.sleep(2)
        for sel in ['button:has-text("确定")', 'button:has-text("确认")', 'text=确定']:
            try:
                loc = page.locator(sel).first
                if loc.count() > 0 and loc.is_visible():
                    loc.click(timeout=5000)
                    log.info('[快手] 已点二次确认 (%s)' % sel)
                    time.sleep(2)
                    break
            except Exception:
                continue"""
if '已点二次确认' in s:
    print('D: 已存在，跳过')
elif s.count(OLD_D) == 1:
    s = s.replace(OLD_D, NEW_D)
    print('D: 已加二次确认处理')
else:
    print('!! D 锚点 %d' % s.count(OLD_D))

io.open(P, 'w', encoding='utf-8').write(s)
print('DONE')

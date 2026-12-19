# -*- coding: utf-8 -*-
"""补丁：① B站上传框改回第 1 个（隐藏的那个才是真控件）；② 头条换新入口（老路径 502）。
幂等。2026-10-12
"""
import io, sys

BILI = '/opt/lenscabin-ai-publisher/agents/bilibili_account.py'
TT = '/opt/lenscabin-ai-publisher/agents/toutiao_account.py'

# ---------- A. B站 ----------
s = io.open(BILI, encoding='utf-8').read()
if '真正生效的是第 1 个 file input' in s:
    print('B站: 已修复过，跳过')
else:
    OLD = """            # 2026-10-12：投稿页有两个 accept*="mp4" 的 file input，第 1 个是隐藏的，
            # .first 会选中隐藏元素 -> set_input_files 等可见性超时。优先用可见的那个。
            finputs = page.locator('input[type=file][accept*="mp4"]')
            finput = None
            for i in range(finputs.count()):
                try:
                    if finputs.nth(i).is_visible():
                        finput = finputs.nth(i)
                        break
                except Exception:
                    continue
            if finput is None:
                finput = finputs.first
            try:
                finput.set_input_files(self.video_path, timeout=60000)
            except Exception as _e:
                log.warning(f"[B站] 可见 file input 注入失败({str(_e)[:60]})，回退第一个")
                finputs.first.set_input_files(self.video_path, timeout=60000)
            log.info(f"[B站] 视频已注入上传: {os.path.basename(self.video_path)}")"""
    NEW = """            # 2026-10-12 实测：真正生效的是第 1 个 file input（style="display:none" 隐藏）：
            #   注入它 -> 页面立刻出现「上传完成 / 添加视频 / 基本设置」；
            #   注入可见的第 2 个 -> 页面毫无反应（停在上传区）。
            #   display:none 不影响 set_input_files，只需等元素挂载。
            finput = page.locator('input[type=file][accept*="mp4"]').first
            finput.wait_for(state='attached', timeout=60000)
            finput.set_input_files(self.video_path, timeout=120000)
            log.info(f"[B站] 视频已注入上传: {os.path.basename(self.video_path)}")"""
    if s.count(OLD) != 1:
        print('!! B站锚点 %d' % s.count(OLD)); sys.exit(2)
    io.open(BILI, 'w', encoding='utf-8').write(s.replace(OLD, NEW))
    print('B站: 已改回 nth(0) + 等待挂载')

s = io.open(TT, encoding='utf-8').read()

# ---------- B. 头条 URL ----------
OLD_URL = "UPLOAD_URL = 'https://mp.toutiao.com/upload_media'"
NEW_URL = ("# 2026-10-12：老路径 /upload_media 已废弃（稳定返回 502 Bad Gateway），\n"
           "# 新入口取自头条号首页「创作 → 视频」链接（实测 HTTP 200 + 有 file input）\n"
           "UPLOAD_URL = 'https://mp.toutiao.com/profile_v4/xigua/upload-video'")
if 'profile_v4/xigua/upload-video' in s:
    print('头条: URL 已换过，跳过')
else:
    if s.count(OLD_URL) != 1:
        print('!! 头条URL锚点 %d' % s.count(OLD_URL)); sys.exit(2)
    s = s.replace(OLD_URL, NEW_URL)
    print('头条: URL 已换新入口')

# ---------- C. 头条上传等待 ----------
OLD_LOOP = """            loc = page.locator(sel).first
            if loc.count() > 0:
                file_input = loc
                log.info(f"[头条号] 找到上传输入框: {sel}")
                break"""
NEW_LOOP = """            loc = page.locator(sel).first
            try:
                loc.wait_for(state='attached', timeout=15000)
            except Exception:
                continue
            if loc.count() > 0:
                file_input = loc
                log.info(f"[头条号] 找到上传输入框: {sel}")
                break"""
if s.count(OLD_LOOP) == 1:
    s = s.replace(OLD_LOOP, NEW_LOOP)
    print('头条: 上传框查找已加等待')
elif 'loc.wait_for(state=\'attached\', timeout=15000)' in s:
    print('头条: 上传等待已存在，跳过')
else:
    print('!! 头条上传循环锚点异常 %d' % s.count(OLD_LOOP))

io.open(TT, 'w', encoding='utf-8').write(s)
print('DONE')

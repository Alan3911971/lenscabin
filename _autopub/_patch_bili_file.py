# -*- coding: utf-8 -*-
"""B站上传框修复（幂等）。2026-10-12

实测投稿页 DOM：input[type=file][accept*="mp4"] 有 2 个，
  n=0 -> vis=false（隐藏，被 CSS 藏起来）
  n=1 -> vis=true（可见）
原代码 .first 选中隐藏那个 -> set_input_files 一直等可见性 -> Timeout。
改为：优先取可见的，失败再回退第一个。
"""
import io, sys

P = '/opt/lenscabin-ai-publisher/agents/bilibili_account.py'
s = io.open(P, encoding='utf-8').read()

if '可见 file input' in s:
    print('已修复过，跳过（幂等）')
    sys.exit(0)

OLD = """            finput = page.locator('input[type=file][accept*="mp4"]').first
            finput.set_input_files(self.video_path)
            log.info(f"[B站] 视频已注入上传: {os.path.basename(self.video_path)}")"""

NEW = """            # 2026-10-12：投稿页有两个 accept*="mp4" 的 file input，第 1 个是隐藏的，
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

if s.count(OLD) != 1:
    print('!! 锚点数量 %d' % s.count(OLD)); sys.exit(2)

io.open(P, 'w', encoding='utf-8').write(s.replace(OLD, NEW))
print('B站上传框补丁已应用')

# -*- coding: utf-8 -*-
import io

p = '/opt/lenscabin-ai-publisher/agents/video_account.py'
s = io.open(p, encoding='utf-8').read()
old = """            if 'login' in page.url or page.locator('text=登录视频号助手').count() > 0:
                ok = self._wait_for_scan(page)
                if not ok:
                    return"""
new = """            if 'login' in page.url or page.locator('text=登录视频号助手').count() > 0:
                update_status(self.task_id, 'SKIPPED', '浏览器未登录视频号，已自动跳过（请先在浏览器登录视频号助手）')
                log.info(f'[视频号] 任务 {self.task_id} 未登录已跳过')
                return"""
assert old in s, 'pattern not found'
io.open(p, 'w', encoding='utf-8', newline='\n').write(s.replace(old, new))
print('PATCHED')

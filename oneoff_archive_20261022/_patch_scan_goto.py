# -*- coding: utf-8 -*-
"""扫码脚本导航容错补丁（2026-10-11）

问题：主流程 `page.goto(page_url, timeout=45000)` 默认等 'load' 事件。企鹅号/百家号这类
页面资源多（大量三方 SDK / 视频），45s 都到不了 load → 抛 TimeoutError → 整个扫码流程
FATAL 退出（体检实测 企鹅号 ERROR / 百家号 node EPIPE 崩溃）。

修法：domcontentloaded 优先（页面主体可用即可），commit 兜底，任何情况都不让导航异常
中断后续抓码（原逻辑抓码前本来就有渲染等待，不影响出码质量）。

用法: python3 _patch_scan_goto.py apply | dry
"""
import shutil
import sys
import time

SRC = '/opt/lenscabin-ai-publisher/scan_bind.py'

OLD = "        page.goto(page_url, timeout=45000)\n"
NEW = """        # 2026-10-11：企鹅号/百家号等页面资源多，等 'load' 会 45s 超时并 FATAL 掉整个
        # 扫码流程（体检实测 ERROR）。改为 domcontentloaded 优先、commit 兜底，
        # 任何导航异常都不再中断后续抓码（抓码前本来还有渲染等待）。
        try:
            page.goto(page_url, timeout=45000, wait_until='domcontentloaded')
        except Exception as _ge:
            log.warning('goto domcontentloaded fail: %s', str(_ge)[:80])
            try:
                page.goto(page_url, timeout=30000, wait_until='commit')
            except Exception as _ge2:
                log.warning('goto commit fail: %s', str(_ge2)[:80])
"""


def main():
    dry = len(sys.argv) > 1 and sys.argv[1] == 'dry'
    txt = open(SRC, encoding='utf-8').read()
    c = txt.count(OLD)
    assert c == 1, '期望匹配 1 处，实际 %d 处' % c
    txt = txt.replace(OLD, NEW)
    if dry:
        print('DRY：1 处替换，未写盘')
        return
    bak = SRC + '.bak-goto-' + time.strftime('%Y%m%d-%H%M%S')
    shutil.copy2(SRC, bak)
    open(SRC, 'w', encoding='utf-8').write(txt)
    print('已写入（备份 %s）' % bak)


if __name__ == '__main__':
    main()

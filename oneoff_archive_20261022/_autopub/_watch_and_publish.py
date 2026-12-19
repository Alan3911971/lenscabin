# -*- coding: utf-8 -*-
"""
绑定看门狗（2026-10-12）
========================
用户在前台扫码绑定平台账号，本脚本盯着 profiles/*.json（scan_bind 成功后写的 storage_state），
一旦某平台/某账号的登录态被刷新，就自动把该账号的失败台账重置并重跑发布 —— 全程不用人再下令。

监控信号：
  profiles/<平台>.json            → 平台主号绑定成功
  profiles/<平台>__<account>.json  → 该子账号绑定成功（只重跑这一个账号，不牵连没绑的）

用法：
  python3 -u _watch_and_publish.py [监控分钟数，默认 180]
"""
import os
import sys
import time
import glob
import subprocess
from datetime import datetime

BASE_DIR = '/opt/lenscabin-ai-publisher'
PROFILE_ROOT = os.path.join(BASE_DIR, 'profiles')

ZH2KEY = {
    '抖音': 'douyin',
    '快手': 'kuaishou',
    '小红书': 'xiaohongshu',
    '哔哩哔哩': 'bilibili',
    '头条号': 'toutiao',
    '视频号': 'channels',
}


def log(msg):
    print('[%s] %s' % (datetime.now().strftime('%H:%M:%S'), msg), flush=True)


def scan_busy(zh=None):
    """前台是否正在扫码绑定某个平台（scan_bind.py 还活着）。

    ⚠️ 关键：scan_bind 与发布 Agent 用的是同一份 user-data-dir，
    两边同时开 Chromium 会报「Opening in existing browser session」直接失败。
    所以「同一个平台」正在扫码时必须等它结束再发。

    传 zh 时只关心该平台（绑梨视频/百家号不该挡住抖音发布 —— 那些平台本来也没有发布 Agent）。
    """
    try:
        r = subprocess.run(['bash', '-c', "ps -ef | grep 'scan_bi[n]d.py' | grep -o 'scan_bind.py.*'"],
                           capture_output=True, text=True, timeout=15)
        for ln in (r.stdout or '').strip().split('\n'):
            parts = ln.split()
            if len(parts) >= 2:
                if zh is None or parts[1] == zh:
                    return True
    except Exception:
        return False
    return False


# 平台中文名 → user-data-dir 目录前缀（与 agents/browser_utils.PLATFORM_USERDATA 一致）
USERDATA_PREFIX = {
    '抖音': 'douyin_userdata',
    '快手': 'kuaishou_userdata',
    '小红书': 'xiaohongshu_userdata',
    '哔哩哔哩': 'bilibili_userdata',
    '头条号': 'toutiao_userdata',
    '视频号': 'channels_userdata',
}


def kill_stale_chrome(zh=None, acc=None):
    """清理该平台/该账号自己残留的 chromium。

    ⚠️ 2026-10-12 踩坑：一开始用 `pkill -f 'chrome-linux64/chrom[e]'` 无差别清理，
    把用户正在前台扫码的窗口一起杀了（日志里 `Page.screenshot: browser has been closed`），
    表现就是「点了绑定打不开 / 页面自己没了」。现在改成**只按 user-data-dir 精确匹配本账号**，
    绝不碰别的平台、也不碰用户正在扫码的那个 slot（调用前已用 scan_busy 等过同平台扫码结束）。
    """
    if not zh:
        return
    prefix = USERDATA_PREFIX.get(zh)
    if not prefix:
        return
    slot_dir = prefix if not acc or acc == 'default' else '%s__%s' % (prefix, acc)
    pat = 'user-data-dir=[^ ]*%s' % slot_dir
    try:
        subprocess.run(['bash', '-c', "pkill -f '%s'" % pat],
                       capture_output=True, text=True, timeout=20)
    except Exception:
        pass


def snapshot():
    out = {}
    for p in glob.glob(os.path.join(PROFILE_ROOT, '*.json')):
        try:
            out[os.path.basename(p)] = os.path.getmtime(p)
        except OSError:
            pass
    return out


def catchup(task_id):
    """启动即补发：把「登录态比失败时间还新」的账号先发一遍。

    重启看门狗时基线会重置，之前已经绑好的账号不会再次触发变化事件，
    所以启动时主动扫一遍：json 的 mtime 晚于台账 updated_at = 绑定是在失败之后完成的 → 重跑。
    """
    sys.path.insert(0, BASE_DIR)
    from db import DB_CONFIG
    import pymysql
    todo = []
    with pymysql.connect(**DB_CONFIG) as c:
        with c.cursor() as cur:
            cur.execute("SELECT id, platform, account_id, status, updated_at FROM lc_ai_publish_task "
                        "WHERE task_id=%s AND status IN ('FAILED','SKIPPED','UPLOADING')", (task_id,))
            rows = list(cur.fetchall())
    for r in rows:
        zh = r['platform']
        key = ZH2KEY.get(zh)
        if not key:
            continue
        acc = (r.get('account_id') or 'default')
        slot = zh if acc == 'default' else '%s__%s' % (zh, acc)
        p = os.path.join(PROFILE_ROOT, slot + '.json')
        if not os.path.exists(p):
            continue
        try:
            fresh = os.path.getmtime(p) > (r['updated_at'] or 0).timestamp()
        except Exception:
            fresh = True
        if fresh:
            todo.append((key, acc, zh, slot))
    log('启动补发扫描：%d 个失败/僵尸台账，其中 %d 个登录态比失败时间新' % (len(rows), len(todo)))
    return todo


def main():
    minutes = int(sys.argv[1]) if len(sys.argv) > 1 else 180
    task_id = sys.argv[2] if len(sys.argv) > 2 else 'CP4917CC9F'
    deadline = time.time() + minutes * 60
    base = snapshot()
    log('看门狗启动：监控 %d 个登录态文件，%d 分钟' % (len(base), minutes))
    log('目标平台：%s' % '、'.join(ZH2KEY))
    log('现在可以去前台扫码绑定，绑好一个我自动发一个')

    # 启动即补发：先处理「登录态已刷新但还失败着」的账号
    for key, acc, zh, slot in catchup(task_id):
        waited = 0
        while scan_busy(zh) and waited < 720:
            if waited == 0:
                log('[%s] 等扫码结束…' % slot)
            time.sleep(10)
            waited += 10
        time.sleep(5)
        kill_stale_chrome(zh, acc)
        time.sleep(3)
        log('补发（启动扫描）→ %s/%s' % (zh, acc))
        cmd = ['python3', '-u', os.path.join(BASE_DIR, '_run_platform.py'), key]
        if acc and acc != 'default':
            cmd.append(acc)
        cmd.append(task_id)
        try:
            r = subprocess.run(cmd, cwd=BASE_DIR, capture_output=True, text=True,
                               timeout=35 * 60, env={**os.environ, 'DISPLAY': ':99'})
            tail = (r.stdout or '').strip().split('\n')[-1] if (r.stdout or '').strip() else '(无输出)'
            log('  结果 rc=%s | %s' % (r.returncode, tail[:160]))
        except Exception as e:
            log('  补发异常: %s' % str(e)[:150])

    while time.time() < deadline:
        now = snapshot()
        # 新增或更新的文件
        for fn, mt in now.items():
            old = base.get(fn)
            if old is not None and mt <= old:
                continue
            slot = fn[:-5]
            zh, _, acc = slot.partition('__')
            key = ZH2KEY.get(zh)
            if not key:
                base[fn] = mt
                continue
            if old is None:
                log('发现新登录态: %s' % slot)
            else:
                log('登录态已刷新: %s' % slot)
            base[fn] = mt
            # 等前台扫码结束（同一 profile 不能两开），最多等 12 分钟
            waited = 0
            while scan_busy(zh) and waited < 720:
                if waited == 0:
                    log('检测到扫码绑定进行中，等它结束再发（避免抢同一个浏览器 profile）')
                time.sleep(10)
                waited += 10
            time.sleep(8)  # 给浏览器彻底退出留时间
            kill_stale_chrome(zh, acc)
            time.sleep(3)
            cmd = ['python3', '-u', os.path.join(BASE_DIR, '_run_platform.py'),
                   key, acc or 'default', task_id]
            log('自动补发 → %s%s' % (zh, ('/' + acc) if acc else '/主号'))
            try:
                r = subprocess.run(cmd, cwd=BASE_DIR, capture_output=True, text=True,
                                   timeout=35 * 60, env={**os.environ, 'DISPLAY': ':99'})
                tail = (r.stdout or '').strip().split('\n')[-1] if (r.stdout or '').strip() else '(无输出)'
                log('补发结束 rc=%s | %s' % (r.returncode, tail[:160]))
            except subprocess.TimeoutExpired:
                log('补发超时（35分钟），继续监控')
            except Exception as e:
                log('补发异常: %s' % str(e)[:150])
        time.sleep(6)
    log('看门狗到点退出')


if __name__ == '__main__':
    main()

# -*- coding: utf-8 -*-
"""
LensCabin 自动批量发布 Agent（无人值守）
======================================
一条命令把「最近一次生成的视频」批量发布到所有已绑定平台，全程不需要人在界面上点。

完整链路（对齐生产「生产 → 审核 → 发布」）：
  ① 定位最近一次视频  : lc_ai_content_pipeline 里 video_status='SUCCESS' 且 video_url 非空的最新一条
  ② 自动终审          : status != COMPLETED 时循环调 /approve，直到 COMPLETED（视频已生成不会重跑）
  ③ 建发布台账        : POST /{taskId}/publish，platforms = 所有已绑 ACTIVE 账号的平台
  ④ 调度执行          : 自己轮询 PENDING → 子进程 prepare（上传，停在发布前）
  ⑤ 自动确认          : AWAIT_CONFIRM → CONFIRMED（代替人工点确认）
  ⑥ 真发布            : 子进程 publish（点发布按钮）
  ⑦ 回写              : sync_pipeline 把 PUBLISHED/PARTIAL/FAILED 写回流水线
  ⑧ 出报表            : 逐平台逐账号的真实结果，成功就是成功，失败写明原因

用法：
  python3 auto_publish_agent.py                      # 全自动，发所有已绑平台
  python3 auto_publish_agent.py --task CP4917CC9F    # 指定某条流水线
  python3 auto_publish_agent.py --platforms 抖音,快手 # 只发指定平台
  python3 auto_publish_agent.py --dry-run            # 只建台账不真发（体检用）
  python3 auto_publish_agent.py --max-minutes 40     # 总超时（默认 40 分钟）

注意：只启用一个实例（内部用 claim_task 原子抢占，不会重复执行同一条台账）。
"""
import os
import sys
import json
import time
import argparse
import subprocess
import urllib.request
import urllib.parse
import http.cookiejar
from datetime import datetime

sys.path.insert(0, '/opt/lenscabin-ai-publisher')

import pymysql
from db import (DB_CONFIG, get_pending_tasks, get_confirmed_tasks, claim_task,
                update_status, sync_pipeline)

BASE = 'http://127.0.0.1:8090'
LOGIN_USER = 'sjdz'
LOGIN_PWD = 'admin321'
WORK_DIR = '/opt/lenscabin-ai-publisher'
AGENT_SCRIPT = os.path.join(WORK_DIR, 'run_agent_task.py')
ACTIVE_STATUS = ('PENDING', 'UPLOADING', 'UPLOADED', 'AWAIT_CONFIRM', 'CONFIRMED', 'PUBLISHING')

# 真正实现了发布 Agent 的平台（agents/__init__.py AGENT_REGISTRY），其余平台只能人工素材包发布
SUPPORTED_PLATFORMS = ('抖音', '快手', '小红书', '视频号', '哔哩哔哩', '头条号')


def log(msg):
    print('[%s] %s' % (datetime.now().strftime('%H:%M:%S'), msg), flush=True)


# ---------------------------------------------------------------- HTTP
def login():
    cj = http.cookiejar.CookieJar()
    op = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(cj))
    data = urllib.parse.urlencode({'username': LOGIN_USER, 'password': LOGIN_PWD}).encode()
    try:
        op.open(urllib.request.Request(BASE + '/merchant/login', data=data), timeout=20).read()
    except Exception:
        pass  # 302 会被 urllib 当异常或正常返回，cookie 已入罐即可
    return op


def post_json(op, path, body=None):
    data = json.dumps(body or {}).encode('utf-8')
    req = urllib.request.Request(BASE + path, data=data,
                                 headers={'Content-Type': 'application/json'}, method='POST')
    with op.open(req, timeout=60) as r:
        return json.loads(r.read().decode('utf-8'))


def get_json(op, path):
    with op.open(urllib.request.Request(BASE + path), timeout=60) as r:
        return json.loads(r.read().decode('utf-8'))


# ---------------------------------------------------------------- DB
def conn():
    return pymysql.connect(**DB_CONFIG)


def pick_latest_video_task():
    """最近一次「已生成视频」的流水线"""
    sql = ("SELECT task_id, title, status, video_url, video_status, publish_status "
           "FROM lc_ai_content_pipeline "
           "WHERE deleted=0 AND video_status='SUCCESS' AND video_url IS NOT NULL AND video_url<>'' "
           "ORDER BY id DESC LIMIT 1")
    with conn() as c:
        with c.cursor() as cur:
            cur.execute(sql)
            return cur.fetchone()


def pipeline_status(task_id):
    with conn() as c:
        with c.cursor() as cur:
            cur.execute("SELECT status, publish_status FROM lc_ai_content_pipeline WHERE task_id=%s",
                        (task_id,))
            return cur.fetchone()


def all_platform_names():
    """所有已绑 ACTIVE 账号的平台中文名（台账 platform 字段存中文名）"""
    with conn() as c:
        with c.cursor() as cur:
            cur.execute("SELECT DISTINCT platform FROM lc_platform_account "
                        "WHERE status='ACTIVE' AND (unbind_at IS NULL)")
            codes = [r['platform'] for r in cur.fetchall()]
    code2zh = {}
    try:
        op = login()
        arr = get_json(op, '/merchant/api/platform-accounts').get('list', [])
        for a in arr:
            if a.get('platform') and a.get('platformName'):
                code2zh[a['platform']] = a['platformName']
    except Exception as e:
        log('取平台中文名失败（退回英文码）: %s' % str(e)[:80])
    out = []
    for code in codes:
        name = code2zh.get(code, code)
        if name not in out:
            out.append(name)
    return out


def mark_await_confirmed(task_id):
    """代替人工点「确认发布」：AWAIT_CONFIRM → CONFIRMED"""
    with conn() as c:
        with c.cursor() as cur:
            n = cur.execute("UPDATE lc_ai_publish_task SET status='CONFIRMED', updated_at=NOW() "
                            "WHERE task_id=%s AND status='AWAIT_CONFIRM'", (task_id,))
        c.commit()
    return n


def run_subprocess(task_id, action):
    try:
        r = subprocess.run(['python3', '-u', AGENT_SCRIPT, str(task_id), action],
                           cwd=WORK_DIR, capture_output=True, text=True, timeout=600,
                           env={**os.environ, 'DISPLAY': ':99'})
        return r.returncode
    except subprocess.TimeoutExpired:
        update_status(task_id, 'FAILED', '执行超时（10分钟）')
        return -1
    except Exception as e:
        log('子进程启动失败 %s: %s' % (task_id, str(e)[:120]))
        return -2


def ledger_stats(task_id):
    with conn() as c:
        with c.cursor() as cur:
            cur.execute("SELECT status, COUNT(*) n FROM lc_ai_publish_task "
                        "WHERE task_id=%s GROUP BY status", (task_id,))
            return {r['status']: r['n'] for r in cur.fetchall()}


def ledger_rows(task_id):
    with conn() as c:
        with c.cursor() as cur:
            cur.execute("SELECT id, platform, account_name, account_id, status, result "
                        "FROM lc_ai_publish_task WHERE task_id=%s ORDER BY id", (task_id,))
            return list(cur.fetchall())


# ---------------------------------------------------------------- main
def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--task', default=None, help='指定流水线 taskId，默认取最近一次有视频的')
    ap.add_argument('--platforms', default=None, help='逗号分隔的平台中文名，默认所有已绑平台')
    ap.add_argument('--dry-run', action='store_true', help='只建台账不真发')
    ap.add_argument('--retry', action='store_true',
                    help='不新建台账，把本流水线「有发布Agent的平台」的失败台账重置为 PENDING 后重跑')
    ap.add_argument('--account', default=None,
                    help='只重跑该 account_id 的台账（配合 --retry，扫码绑定了单个账号时用）')
    ap.add_argument('--max-minutes', type=int, default=40, help='总超时分钟')
    args = ap.parse_args()

    op = login()

    # ① 定位最近一次视频
    if args.task:
        row = None
        with conn() as c:
            with c.cursor() as cur:
                cur.execute("SELECT task_id,title,status,video_url,video_status,publish_status "
                            "FROM lc_ai_content_pipeline WHERE task_id=%s", (args.task,))
                row = cur.fetchone()
    else:
        row = pick_latest_video_task()
    if not row:
        log('没找到已生成视频的流水线')
        return 2
    task_id = row['task_id']
    log('目标流水线: %s  标题=%s' % (task_id, (row['title'] or '')[:40]))
    log('视频: %s' % row['video_url'])
    log('当前状态: status=%s publish_status=%s' % (row['status'], row['publish_status']))

    # ② 自动终审到 COMPLETED
    st = pipeline_status(task_id)
    tries = 0
    while st and st['status'] != 'COMPLETED' and tries < 4:
        tries += 1
        log('第 %d 次自动审核通过…' % tries)
        try:
            r = post_json(op, '/merchant/api/ai/pipeline/%s/approve' % task_id,
                          {'reviewNote': '自动批量发布 Agent 终审通过'})
            if not r.get('success'):
                log('审核失败: %s' % r.get('message'))
                break
        except Exception as e:
            log('审核异常: %s' % str(e)[:150])
            break
        time.sleep(3)
        st = pipeline_status(task_id)
    # 重试模式：流水线通常已是 PUBLISHED（上一轮发过部分平台），此时审核接口会 500，
    # 不能再要求回到 COMPLETED —— 只要是可发布状态就继续补发失败的台账。
    if args.retry:
        if not st or st['status'] not in ('COMPLETED', 'PUBLISHED'):
            log('重试模式：流水线状态 %s 不可补发' % (st['status'] if st else '?'))
            return 3
        log('重试模式：status=%s，跳过终审，直接补发' % st['status'])
    elif not st or st['status'] != 'COMPLETED':
        log('无法进入 COMPLETED（当前 %s），不能发布' % (st['status'] if st else '?'))
        return 3
    else:
        log('终审完成: status=COMPLETED')

    # ③ 目标平台
    if args.platforms:
        targets = [p.strip() for p in args.platforms.split(',') if p.strip()]
    else:
        targets = all_platform_names()
    log('目标平台(%d): %s' % (len(targets), '、'.join(targets)))

    # dry-run 只体检不建台账（publish 每调一次就新建一批台账，避免重复行）
    if args.dry_run:
        log('dry-run：已终审 + 平台清单确认，不建台账、不真发')
        return 0

    if args.retry:
        # 只重置「有发布 Agent 的平台」的失败台账（其余平台没有 Agent，重跑也是失败）
        # 若显式给了 --platforms，则只重跑这些平台（用于「先发在线的，掉线的后处理」）
        supported = tuple(p.strip() for p in args.platforms.split(',')) if args.platforms \
            else SUPPORTED_PLATFORMS
        ph = ','.join(['%s'] * len(supported))
        # 指定了账号就只重跑该账号（刚扫码绑定的那个），避免把没绑的账号也拉进来空耗 10 分钟超时
        acc_sql = ''
        params = (task_id,) + tuple(supported)
        if args.account:
            acc_sql = " AND account_id=%s"
            params = params + (args.account,)
        with conn() as c:
            with c.cursor() as cur:
                n = cur.execute(
                    "UPDATE lc_ai_publish_task SET status='PENDING', result=CONCAT('[重跑] ', IFNULL(result,'')), "
                    # UPLOADING 也算可重置：上一轮若因「profile 被占用 / 子进程被杀」卡在 UPLOADING，
                    # 会变成永不再被调度的僵尸状态（get_pending_tasks 只认 PENDING）
                    "updated_at=NOW() WHERE task_id=%s AND status IN ('FAILED','SKIPPED','UPLOADING') "
                    "AND platform IN ("
                    + ph + ")" + acc_sql, params)
            c.commit()
        log('重跑模式：重置 %d 条失败台账（平台：%s）' % (n, '、'.join(supported)))
        if n == 0:
            log('没有可重跑的台账')
            return 0
    else:
        # ④ 建台账
        r = post_json(op, '/merchant/api/ai/pipeline/%s/publish' % task_id, {'platforms': targets})
        if not r.get('success'):
            log('建台账失败: %s' % r.get('message'))
            return 4
    log('台账状态: %s' % json.dumps(ledger_stats(task_id), ensure_ascii=False))

    # ⑤⑥ 调度执行 + 自动确认 + 真发布
    deadline = time.time() + args.max_minutes * 60
    idle = 0
    while time.time() < deadline:
        pending = get_pending_tasks()
        pending = [t for t in pending if t['task_id'] == task_id]
        for t in pending:
            if claim_task(t['id']):
                log('上传 %s → %s/%s' % (t['id'], t['platform'], t.get('account_name') or '主号'))
                run_subprocess(t['id'], 'prepare')
                idle = 0
        n = mark_await_confirmed(task_id)
        if n:
            log('自动确认 %d 条（代替人工点确认）' % n)
            idle = 0
        confirmed = [t for t in get_confirmed_tasks() if t['task_id'] == task_id]
        for t in confirmed:
            if claim_task(t['id'], claim_field='confirmed'):
                log('发布 %s → %s/%s' % (t['id'], t['platform'], t.get('account_name') or '主号'))
                run_subprocess(t['id'], 'publish')
                idle = 0
        stats = ledger_stats(task_id)
        active = sum(stats.get(k, 0) for k in ACTIVE_STATUS)
        if active == 0:
            idle += 1
            if idle >= 2:
                break
        time.sleep(8)

    # ⑦ 回写流水线
    try:
        log('回写流水线: %s' % sync_pipeline(task_id))
    except Exception as e:
        log('回写异常: %s' % str(e)[:120])

    # ⑧ 报表
    rows = ledger_rows(task_id)
    ok = [x for x in rows if x['status'] == 'PUBLISHED']
    bad = [x for x in rows if x['status'] == 'FAILED']
    other = [x for x in rows if x['status'] not in ('PUBLISHED', 'FAILED')]
    log('=' * 60)
    log('发布完成：成功 %d / 失败 %d / 其它 %d  共 %d' % (len(ok), len(bad), len(other), len(rows)))
    for x in rows:
        res = (x.get('result') or '').replace('\n', ' ')[:90]
        log('  [%s] %s / %s  %s' % (x['status'], x['platform'], x['account_name'] or '主号', res))
    with conn() as c:
        with c.cursor() as cur:
            cur.execute("SELECT publish_status, status FROM lc_ai_content_pipeline WHERE task_id=%s",
                        (task_id,))
            log('流水线最终: %s' % cur.fetchone())
    return 0


if __name__ == '__main__':
    sys.exit(main())

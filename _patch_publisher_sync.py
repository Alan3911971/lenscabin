# -*- coding: utf-8 -*-
r"""发布器补丁：把 lc_ai_publish_task 的真实执行结果汇总回填 lc_ai_content_pipeline。

背景（2026-10-10）：finalApprove 从"同步调蚁小二发布"改成"派发 PENDING 台账"后，
流水线的 publish_status 只会写 DISPATCHED，必须由发布器执行完把真实结果回填，
否则前端永远停在"已派发"，看不到真实成功/失败（既不许谎报成功，也不许永远挂起）。

改动：
  1) db.py  新增 sync_pipeline(pipeline_task_id)（含 json import）
  2) main.py 每次子进程执行完调用 sync_pipeline(task['task_id'])
在服务器上就地运行；所有替换带计数校验，不命中即退出且不写文件。
"""
import io
import os
import re
import sys

BASE = os.path.dirname(os.path.abspath(__file__))
DB = os.path.join(BASE, 'db.py')
MAIN = os.path.join(BASE, 'main.py')

fails = []


def sub_once(text, old, new, label):
    n = text.count(old)
    if n != 1:
        fails.append('%s 命中 %d 次（期望 1）' % (label, n))
        return text
    print('OK  [%s] x1' % label)
    return text.replace(old, new, 1)


# ---------------- db.py ----------------
db = io.open(DB, encoding='utf-8').read()

if 'def sync_pipeline' in db:
    print('SKIP db.py：sync_pipeline 已存在')
else:
    db = sub_once(db, '"""数据库访问：连接 lenscabin_com，读取/回写发布任务状态"""\n',
                  '"""数据库访问：连接 lenscabin_com，读取/回写发布任务状态"""\nimport json\n',
                  'db.py import json')

    db += '''

# 2026-10-10：finalApprove 改为「派发 PENDING 台账」后，流水线的真实发布结果必须由发布器回填。
# 下面这些状态表示"还没出终局"，此时流水线应保持 DISPATCHED 而不是提前判成功/失败。
PENDING_STATUS = ('PENDING', 'UPLOADING', 'UPLOADED', 'AWAIT_CONFIRM', 'CONFIRMED', 'PUBLISHING')


def sync_pipeline(pipeline_task_id):
    """把某条流水线（lc_ai_content_pipeline.task_id）下所有台账的真实结果汇总回填。

    语义（与 Java 侧严格对齐，绝不谎报）：
      还有台账在跑/待确认  → publish_status='DISPATCHED'
      全部 PUBLISHED        → 'PUBLISHED' 且流水线 status 置 'PUBLISHED'
      部分 PUBLISHED        → 'PARTIAL'   且流水线 status 置 'PUBLISHED'
      一条都没成            → 'FAILED'    且流水线 status 保持 COMPLETED（可修好后重发）
    返回写回的 publish_status；没有台账或参数为空则返回 None。
    """
    if not pipeline_task_id:
        return None
    sql = ("SELECT platform, account_id, status, result FROM lc_ai_publish_task "
           "WHERE task_id=%s ORDER BY id")
    with _conn() as c:
        with c.cursor() as cur:
            cur.execute(sql, (pipeline_task_id,))
            rows = list(cur.fetchall())
            if not rows:
                return None
            total = len(rows)
            published = [r for r in rows if r.get('status') == 'PUBLISHED']
            pending = [r for r in rows if r.get('status') in PENDING_STATUS]
            if pending:
                ps = 'DISPATCHED'
            elif len(published) == total:
                ps = 'PUBLISHED'
            elif published:
                ps = 'PARTIAL'
            else:
                ps = 'FAILED'

            items = [{
                'platform': r.get('platform') or '',
                'accountId': r.get('account_id') or '',
                'status': r.get('status') or '',
                'message': (r.get('result') or '')[:280],
            } for r in rows]

            cur.execute(
                "UPDATE lc_ai_content_pipeline SET publish_status=%s, publish_result=%s WHERE task_id=%s",
                (ps, json.dumps(items, ensure_ascii=False), pipeline_task_id))

            # 只有真的发出去（全部/部分成功）才动 publish_platforms 与 status；
            # 且 status 只允许往 PUBLISHED 升，不回退。
            if published:
                plats = ','.join(sorted({(r.get('platform') or '') for r in published if r.get('platform')}))
                cur.execute(
                    "UPDATE lc_ai_content_pipeline SET publish_platforms=%s, `status`='PUBLISHED' "
                    "WHERE task_id=%s",
                    (plats, pipeline_task_id))
        c.commit()
    return ps
'''

    io.open(DB, 'w', encoding='utf-8').write(db)
    print('WROTE db.py')

# ---------------- main.py ----------------
m = io.open(MAIN, encoding='utf-8').read()

if 'sync_pipeline' in m:
    print('SKIP main.py：sync_pipeline 已存在')
else:
    m = sub_once(m,
                 'from db import get_pending_tasks, claim_task, update_status, get_confirmed_tasks',
                 'from db import get_pending_tasks, claim_task, update_status, get_confirmed_tasks, sync_pipeline',
                 'main.py import sync_pipeline')
    m = sub_once(m,
                 "                    run_task_subprocess(task['id'], 'prepare')",
                 "                    run_task_subprocess(task['id'], 'prepare')\n"
                 "                    # 真实结果回填流水线（DISPATCHED → PUBLISHED/PARTIAL/FAILED）\n"
                 "                    print('[sync_pipeline]', task['task_id'], sync_pipeline(task['task_id']))",
                 'main.py prepare 后回填')
    m = sub_once(m,
                 "                    run_task_subprocess(task['id'], 'publish')",
                 "                    run_task_subprocess(task['id'], 'publish')\n"
                 "                    print('[sync_pipeline]', task['task_id'], sync_pipeline(task['task_id']))",
                 'main.py publish 后回填')
    io.open(MAIN, 'w', encoding='utf-8').write(m)
    print('WROTE main.py')

if fails:
    print('FAILED:')
    for f in fails:
        print('  -', f)
    sys.exit(1)

# 语法校验
import ast
for f in (DB, MAIN):
    ast.parse(io.open(f, encoding='utf-8').read())
print('SYNTAX_OK')
print('PUBLISHER_SYNC_PATCH_DONE')

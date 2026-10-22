# -*- coding: utf-8 -*-
"""数据库访问：连接 lenscabin_com，读取/回写发布任务状态"""
from datetime import datetime

import pymysql

DB_CONFIG = dict(
    host='127.0.0.1',
    port=3306,
    user='lenscabin_com',
    password='${DB_PASSWORD:CHANGE_ME_SEE_SERVER}',
    database='lenscabin_com',
    charset='utf8mb4',
    cursorclass=pymysql.cursors.DictCursor
)

ACTIVE_STATUS = ('PENDING', 'UPLOADING', 'UPLOADED', 'AWAIT_CONFIRM', 'CONFIRMED')


def _conn():
    return pymysql.connect(**DB_CONFIG)


def get_pending_tasks():
    sql = "SELECT id, task_id, store_id, platform, video_url, title, description, status FROM lc_ai_publish_task WHERE status='PENDING' ORDER BY id LIMIT 5"
    with _conn() as c:
        with c.cursor() as cur:
            cur.execute(sql)
            return list(cur.fetchall())


def get_task(task_id):
    """按主键查单条任务（Agent 独立自测用）"""
    sql = "SELECT id, task_id, store_id, platform, video_url, title, description, status FROM lc_ai_publish_task WHERE id=%s"
    with _conn() as c:
        with c.cursor() as cur:
            cur.execute(sql, (task_id,))
            return cur.fetchone()


def get_confirmed_tasks():
    sql = "SELECT id, task_id, store_id, platform, video_url, title, description, status FROM lc_ai_publish_task WHERE status='CONFIRMED' ORDER BY id LIMIT 5"
    with _conn() as c:
        with c.cursor() as cur:
            cur.execute(sql)
            return list(cur.fetchall())


def claim_task(task_id, claim_field='claimed'):
    """原子抢占任务，避免多实例重复执行"""
    ts = datetime.now().strftime('%Y-%m-%d %H:%M:%S')
    sql = f"UPDATE lc_ai_publish_task SET status='UPLOADING', updated_at=%s WHERE id=%s AND status='PENDING'"
    if claim_field == 'confirmed':
        sql = f"UPDATE lc_ai_publish_task SET status='PUBLISHING', updated_at=%s WHERE id=%s AND status='CONFIRMED'"
    with _conn() as c:
        with c.cursor() as cur:
            n = cur.execute(sql, (ts, task_id))
        c.commit()
        return n > 0


def update_status(task_id, status, result=None):
    ts = datetime.now().strftime('%Y-%m-%d %H:%M:%S')
    if result is None:
        sql = "UPDATE lc_ai_publish_task SET status=%s, updated_at=%s WHERE id=%s"
        args = (status, ts, task_id)
    else:
        sql = "UPDATE lc_ai_publish_task SET status=%s, result=%s, updated_at=%s WHERE id=%s"
        args = (status, result, ts, task_id)
    with _conn() as c:
        with c.cursor() as cur:
            cur.execute(sql, args)
        c.commit()


def get_video_abs_url(video_url):
    """相对路径视频 → 绝对 URL"""
    if video_url.startswith('http'):
        return video_url
    return 'https://sj.lenscabin.com' + video_url
